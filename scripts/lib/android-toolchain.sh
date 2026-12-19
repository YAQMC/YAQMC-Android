#!/usr/bin/env bash

# Shared Android toolchain discovery and Gradle wrapper invocation.

YAQMC_ANDROID_NDK_VERSION="28.2.13676358"
YAQMC_ANDROID_JAVA_VERSION="21"
YAQMC_REPOSITORY_ROOT="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)"
YAQMC_ANDROID_ROOT="$YAQMC_REPOSITORY_ROOT/apps/android"
YAQMC_GRADLE_WRAPPER_JAR="$YAQMC_ANDROID_ROOT/gradle/wrapper/gradle-wrapper.jar"

android_sdk_candidates() {
  if [[ -n "${ANDROID_SDK_ROOT:-}" ]]; then
    printf '%s\n' "$ANDROID_SDK_ROOT"
  fi
  if [[ -n "${ANDROID_HOME:-}" ]]; then
    printf '%s\n' "$ANDROID_HOME"
  fi

  case "${OSTYPE:-}" in
    darwin*)
      if [[ -n "${HOME:-}" ]]; then
        printf '%s\n' "$HOME/Library/Android/sdk"
      fi
      ;;
    msys*|cygwin*|mingw*)
      if [[ -n "${LOCALAPPDATA:-}" ]]; then
        if command -v cygpath >/dev/null 2>&1; then
          printf '%s\n' "$(cygpath -u "$LOCALAPPDATA/Android/Sdk")"
        else
          printf '%s\n' "$LOCALAPPDATA/Android/Sdk"
        fi
      fi
      ;;
    *)
      if [[ -n "${HOME:-}" ]]; then
        printf '%s\n' "$HOME/Android/Sdk"
        printf '%s\n' "${XDG_DATA_HOME:-$HOME/.local/share}/Android/Sdk"
      fi
      ;;
  esac
}

android_jdk_homes() {
  if [[ -n "${YAQMC_JAVA_HOME:-}" ]]; then
    printf '%s\n' "$YAQMC_JAVA_HOME"
  fi

  case "${OSTYPE:-}" in
    darwin*)
      printf '%s\n' "/Applications/Android Studio.app/Contents/jbr/Contents/Home"
      ;;
    msys*|cygwin*|mingw*)
      if [[ -n "${LOCALAPPDATA:-}" ]]; then
        printf '%s\n' "$LOCALAPPDATA/Programs/Android Studio/jbr"
      fi
      ;;
    *)
      printf '%s\n' "/opt/android-studio/jbr"
      ;;
  esac

  if [[ -n "${HOME:-}" && -d "$HOME/.jdks" ]]; then
    local jdk_home
    for jdk_home in "$HOME"/.jdks/jdk-21*; do
      [[ -d "$jdk_home" ]] && printf '%s\n' "$jdk_home"
    done
  fi

  if [[ -n "${JAVA_HOME:-}" ]]; then
    printf '%s\n' "$JAVA_HOME"
  fi
}

android_java_candidates() {
  local home executable
  while IFS= read -r home; do
    [[ -n "$home" ]] || continue
    executable="$home/bin/java"
    [[ -x "$executable" ]] && printf '%s\n' "$executable"
  done < <(android_jdk_homes)

  if command -v java >/dev/null 2>&1; then
    printf '%s\n' "java"
  fi
}

_resolve_executable_path() {
  local executable="$1"
  local resolved link
  if [[ "$executable" == "java" ]]; then
    resolved="$(command -v java 2>/dev/null || true)"
    [[ -n "$resolved" ]] || return 1
  else
    resolved="$executable"
  fi
  while [[ -L "$resolved" ]]; do
    link="$(readlink "$resolved")"
    case "$link" in
      /*) resolved="$link" ;;
      *) resolved="$(dirname "$resolved")/$link" ;;
    esac
  done
  if [[ "$resolved" == */* ]]; then
    printf '%s/%s\n' "$(cd -- "$(dirname -- "$resolved")" && pwd -P)" "$(basename -- "$resolved")"
  else
    printf '%s\n' "$resolved"
  fi
}

_java_major_version() {
  local executable="$1"
  local version_output
  version_output="$("$executable" -version 2>&1 || true)"
  if [[ "$version_output" =~ version[[:space:]]+\"(1\.)?([0-9]+) ]]; then
    printf '%s\n' "${BASH_REMATCH[2]}"
  fi
}

resolve_android_toolchain() {
  local candidate sdk="" ndk=""
  while IFS= read -r candidate; do
    [[ -n "$candidate" ]] || continue
    if [[ -d "$candidate" ]]; then
      sdk="$(cd -- "$candidate" && pwd)"
      break
    fi
  done < <(android_sdk_candidates)

  if [[ -z "$sdk" ]]; then
    printf '%s\n' 'Android SDK not found; set ANDROID_SDK_ROOT to the Android SDK installation' >&2
    return 1
  fi

  if [[ -n "${ANDROID_NDK_HOME:-}" ]]; then
    ndk="$ANDROID_NDK_HOME"
  elif [[ -n "${ANDROID_NDK_ROOT:-}" ]]; then
    ndk="$ANDROID_NDK_ROOT"
  else
    ndk="$sdk/ndk/$YAQMC_ANDROID_NDK_VERSION"
  fi

  if [[ ! -d "$ndk" ]]; then
    printf 'Android NDK %s not found at %s\n' "$YAQMC_ANDROID_NDK_VERSION" "$ndk" >&2
    return 1
  fi

  YAQMC_ANDROID_SDK="$sdk"
  YAQMC_ANDROID_NDK="$(cd -- "$ndk" && pwd)"
}

resolve_android_java() {
  local candidate major resolved home
  while IFS= read -r candidate; do
    [[ -n "$candidate" ]] || continue
    [[ "$candidate" == "java" ]] || [[ -x "$candidate" ]] || continue
    major="$(_java_major_version "$candidate")"
    [[ "$major" == "$YAQMC_ANDROID_JAVA_VERSION" ]] || continue
    resolved="$(_resolve_executable_path "$candidate")" || continue
    home="$(cd -- "$(dirname -- "$resolved")/.." && pwd -P)"
    YAQMC_JAVA_BIN="$resolved"
    YAQMC_JAVA_HOME="$home"
    export YAQMC_JAVA_BIN YAQMC_JAVA_HOME
    return 0
  done < <(android_java_candidates)

  printf 'JDK %s is required by the Android toolchain; set YAQMC_JAVA_HOME to a JDK %s installation\n' \
    "$YAQMC_ANDROID_JAVA_VERSION" "$YAQMC_ANDROID_JAVA_VERSION" >&2
  return 1
}

configure_android_environment() {
  resolve_android_toolchain
  resolve_android_java
  export ANDROID_HOME="$YAQMC_ANDROID_SDK"
  export ANDROID_SDK_ROOT="$YAQMC_ANDROID_SDK"
  export ANDROID_NDK_HOME="$YAQMC_ANDROID_NDK"
  export ANDROID_NDK_ROOT="$YAQMC_ANDROID_NDK"
  export JAVA_HOME="$YAQMC_JAVA_HOME"
  export PATH="$YAQMC_JAVA_HOME/bin:$PATH"
}

run_android_gradle() {
  local project_dir="$1"
  shift
  "$YAQMC_JAVA_BIN" \
    -classpath "$YAQMC_GRADLE_WRAPPER_JAR" \
    org.gradle.wrapper.GradleWrapperMain \
    --no-daemon \
    -p "$project_dir" \
    "$@"
}

run_repository_checks() {
  run_android_gradle "$YAQMC_REPOSITORY_ROOT/tools/checks" "$@"
}
