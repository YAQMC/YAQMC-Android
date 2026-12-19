#!/usr/bin/env bash
set -euo pipefail

script_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=scripts/lib/android-toolchain.sh
source "$script_dir/lib/android-toolchain.sh"

prepare_only=false
executable_path=''
for argument in "$@"; do
  case "$argument" in
    --prepare-only)
      prepare_only=true
      ;;
    -*)
      echo "Unknown argument: $argument" >&2
      exit 2
      ;;
    *)
      if [[ -n "$executable_path" ]]; then
        echo 'Usage: bash scripts/open-android-studio.sh <Studio executable> [--prepare-only]' >&2
        exit 2
      fi
      executable_path="$argument"
      ;;
  esac
done

if [[ -z "$executable_path" || ! -f "$executable_path" ]]; then
  echo 'Usage: bash scripts/open-android-studio.sh <Studio executable> [--prepare-only]' >&2
  exit 2
fi
executable="$(cd -- "$(dirname -- "$executable_path")" && printf '%s/%s\n' "$(pwd -P)" "$(basename -- "$executable_path")")"

configure_android_environment

escape_property_value() {
  printf '%s' "$1" | sed 's#\\#/#g; s/:/\\:/g'
}

set_local_property() {
  local file="$1"
  local key="$2"
  local value="$3"
  local temporary
  mkdir -p "$(dirname -- "$file")"
  temporary="$(mktemp "$file.XXXXXX")"
  if [[ -f "$file" ]]; then
    awk -v key="$key" '
      {
        trimmed = $0
        sub(/^[[:space:]]+/, "", trimmed)
        if (index(trimmed, key "=") == 1) next
        lines[++count] = $0
      }
      END {
        while (count > 0 && lines[count] == "") count--
        for (i = 1; i <= count; i++) print lines[i]
      }
    ' "$file" > "$temporary"
  fi
  printf '%s=%s\n' "$key" "$(escape_property_value "$value")" >> "$temporary"
  mv -- "$temporary" "$file"
}

local_properties="$YAQMC_ANDROID_ROOT/local.properties"
set_local_property "$local_properties" 'sdk.dir' "$YAQMC_ANDROID_SDK"

if [[ -n "${YAQMC_RUSTLS_VERIFIER_MAVEN_DIR:-}" ]]; then
  rustls_verifier_maven="$YAQMC_RUSTLS_VERIFIER_MAVEN_DIR"
else
  rustls_verifier_maven="$(
    run_repository_checks --console=plain --quiet resolveRustlsVerifierMaven | tail -n 1
  )"
fi
set_local_property "$local_properties" 'yaqmc.rustlsVerifierMavenDir' "$rustls_verifier_maven"
set_local_property "$YAQMC_ANDROID_ROOT/.gradle/config.properties" 'java.home' "$YAQMC_JAVA_HOME"

if [[ -n "${CARGO_HOME:-}" ]]; then
  set_local_property "$local_properties" 'yaqmc.cargoHome' "$CARGO_HOME"
fi
if [[ -n "${RUSTUP_HOME:-}" ]]; then
  set_local_property "$local_properties" 'yaqmc.rustupHome' "$RUSTUP_HOME"
fi

gradle_settings="$YAQMC_ANDROID_ROOT/.idea/gradle.xml"
if [[ ! -f "$gradle_settings" ]]; then
  mkdir -p "$(dirname -- "$gradle_settings")"
  cat > "$gradle_settings" <<'XML'
<project version="4">
  <component name="GradleSettings">
    <option name="linkedExternalProjectsSettings">
      <GradleProjectSettings>
        <option name="externalProjectPath" value="$PROJECT_DIR$" />
        <option name="gradleJvm" value="#GRADLE_LOCAL_JAVA_HOME" />
      </GradleProjectSettings>
    </option>
  </component>
</project>
XML
fi

printf 'Android project: %s\n' "$YAQMC_ANDROID_ROOT"
printf 'Gradle JDK: %s\n' "$YAQMC_JAVA_HOME"
printf 'SDK: %s\n' "$YAQMC_ANDROID_SDK"

if [[ "$prepare_only" == false ]]; then
  if [[ ! -x "$executable" ]]; then
    printf 'Android Studio executable is not executable: %s\n' "$executable" >&2
    exit 1
  fi
  (
    cd -- "$YAQMC_REPOSITORY_ROOT"
    unset YAQMC_ANDROID_NATIVE_LIB_DIR YAQMC_VERSION_NAME YAQMC_VERSION_CODE YAQMC_BUILD_COMMIT
    nohup "$executable" "$YAQMC_ANDROID_ROOT" >/dev/null 2>&1 </dev/null &
  )
fi
