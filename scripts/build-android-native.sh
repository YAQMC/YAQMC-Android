#!/usr/bin/env bash
set -euo pipefail

script_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=scripts/lib/android-toolchain.sh
source "$script_dir/lib/android-toolchain.sh"
# shellcheck source=scripts/lib/android-version.sh
source "$script_dir/lib/android-version.sh"

debug_variant=false
benchmark_variant=false
reuse_core=false
for argument in "$@"; do
  case "$argument" in
    --debug)
      debug_variant=true
      ;;
    --benchmark)
      benchmark_variant=true
      ;;
    --reuse-core)
      reuse_core=true
      ;;
    *)
      echo "Unknown argument: $argument" >&2
      exit 2
      ;;
  esac
done

if [[ "$debug_variant" == true && "$benchmark_variant" == true ]]; then
  echo 'Choose one build variant' >&2
  exit 2
fi
if [[ "$debug_variant" == true ]]; then
  variant="debug"
elif [[ "$benchmark_variant" == true ]]; then
  variant="benchmark"
else
  variant="release"
fi

configure_android_environment
load_android_version "$YAQMC_REPOSITORY_ROOT"

native_directory="$YAQMC_ANDROID_ROOT/nativeApp/build/generated/jniLibs"
if [[ "$reuse_core" == true ]]; then
  if [[ -n "${YAQMC_ANDROID_NATIVE_LIB_DIR:-}" ]]; then
    native_directory="$YAQMC_ANDROID_NATIVE_LIB_DIR"
  fi
  if [[ "$native_directory" != /* ]]; then
    native_directory="$YAQMC_REPOSITORY_ROOT/$native_directory"
  fi
  if [[ ! -f "$native_directory/arm64-v8a/libyaqmc_core.so" ]]; then
    echo 'ARM64 Rust Core is missing' >&2
    exit 1
  fi
  export YAQMC_ANDROID_NATIVE_LIB_DIR="$native_directory"
else
  unset YAQMC_ANDROID_NATIVE_LIB_DIR
fi

case "$variant" in
  release) task_variant="Release" ;;
  debug) task_variant="Debug" ;;
  benchmark) task_variant="Benchmark" ;;
esac

run_android_gradle "$YAQMC_ANDROID_ROOT" \
  ":nativeApp:assemble${task_variant}" \
  ':nativeApp:testDebugUnitTest'

build_tools="$YAQMC_ANDROID_SDK/build-tools/36.0.0"
aapt="$build_tools/aapt"
signer_jar="$build_tools/lib/apksigner.jar"
built_apk="$YAQMC_ANDROID_ROOT/nativeApp/build/outputs/apk/$variant/nativeApp-$variant.apk"

for required in "$built_apk" "$aapt" "$signer_jar"; do
  if [[ ! -f "$required" ]]; then
    printf 'Native APK verification input is missing: %s\n' "$required" >&2
    exit 1
  fi
done

capture_command() {
  local output
  if ! output="$("$@" 2>&1)"; then
    printf 'Native APK verification command failed: %s\n%s\n' "$1" "$output" >&2
    return 1
  fi
  printf '%s\n' "$output"
}

badging="$(capture_command "$aapt" dump badging "$built_apk")"
package_line="$(printf '%s\n' "$badging" | head -n 1)"
package_pattern="^package:[[:space:]]+name='([^']+)'[[:space:]]+versionCode='([0-9]+)'[[:space:]]+versionName='([^']+)'"
if [[ ! "$package_line" =~ $package_pattern ]]; then
  echo 'APK does not report a valid Android package identity' >&2
  exit 1
fi

actual_package="${BASH_REMATCH[1]}"
actual_version_code="${BASH_REMATCH[2]}"
actual_version_name="${BASH_REMATCH[3]}"

expected_package='org.yaqmc.android'
expected_version_name="$YAQMC_VERSION_NAME"
case "$variant" in
  debug)
    expected_version_name="$YAQMC_VERSION_NAME-native-debug"
    ;;
  benchmark)
    expected_package='org.yaqmc.android.benchmark'
    expected_version_name="$YAQMC_VERSION_NAME-native-benchmark"
    ;;
esac

if [[ "$actual_package" != "$expected_package" ]]; then
  printf 'Native APK package mismatch: %s\n' "$actual_package" >&2
  exit 1
fi
if [[ "$actual_version_code" != "$YAQMC_VERSION_CODE" || "$actual_version_name" != "$expected_version_name" ]]; then
  printf 'Native APK version mismatch: %s / %s\n' "$actual_version_code" "$actual_version_name" >&2
  exit 1
fi

files_output="$(capture_command "$aapt" list "$built_apk")"
if ! grep -Fxq 'lib/arm64-v8a/libyaqmc_core.so' <<<"$files_output"; then
  echo 'Native APK does not contain the ARM64 Rust Core: lib/arm64-v8a/libyaqmc_core.so' >&2
  exit 1
fi

abis="$(printf '%s\n' "$files_output" | sed -n 's#^lib/\([^/]*\)/[^/]*\.so$#\1#p' | sort -u)"
if [[ "$abis" != 'arm64-v8a' ]]; then
  printf 'Native APK must only package ARM64 libraries: %s\n' "${abis:-none}" >&2
  exit 1
fi

native_line="$(printf '%s\n' "$badging" | sed -n '/^native-code:/p' | head -n 1)"
if [[ -n "$native_line" ]]; then
  while IFS= read -r declared_abi; do
    [[ -n "$declared_abi" ]] || continue
    if [[ "$declared_abi" != 'arm64-v8a' ]]; then
      printf 'Native APK declares an unexpected ABI: %s\n' "$declared_abi" >&2
      exit 1
    fi
  done < <(printf '%s\n' "$native_line" | grep -o "'[^']*'" | tr -d "'")
fi

signature_output="$(
  capture_command "$YAQMC_JAVA_BIN" \
    -cp "$signer_jar" \
    com.android.apksigner.ApkSignerTool \
    verify --verbose --print-certs "$built_apk"
)"
certificate_sha256="$({
  printf '%s\n' "$signature_output" |
    grep -Eio 'Signer #[0-9]+ certificate SHA-256 digest:[[:space:]]*[0-9a-f]{64}' |
    head -n 1 |
    sed 's/^.*digest:[[:space:]]*//' |
    tr 'A-F' 'a-f' |
    tr -d '[:space:]'
} || true)"
if [[ ! "$certificate_sha256" =~ ^[0-9a-f]{64}$ ]]; then
  echo 'Native APK signature certificate could not be verified' >&2
  exit 1
fi

release_certificate='20a80c3943d7108c2f5be3dfa055a3ca30dabb4676cf07aec2a7345a8e81fda5'
if [[ "$variant" == 'release' && "$certificate_sha256" != "$release_certificate" ]]; then
  echo 'Release APK signer does not match the configured YAQMC release certificate' >&2
  exit 1
fi

output_directory="$YAQMC_REPOSITORY_ROOT/release-android"
mkdir -p "$output_directory"
if [[ "$variant" == 'release' ]]; then
  filename="YAQMC-Android-${YAQMC_VERSION_NAME}-arm64-v8a.apk"
else
  filename="YAQMC-Android-${YAQMC_VERSION_NAME}-${variant}.apk"
fi
destination="$output_directory/$filename"
cp -- "$built_apk" "$destination"

printf 'Native Android APK verified: %s %s (%s), signer SHA-256 %s\n' \
  "$actual_package" "$actual_version_name" "$actual_version_code" "$certificate_sha256"
printf 'Native Android APK: %s\n' "$destination"
