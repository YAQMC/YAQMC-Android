#!/usr/bin/env bash

android_version_code() {
  local version="$1"
  local pattern='^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)(-(alpha|beta|rc)\.(0|[1-9][0-9]*))?$'
  if [[ ! "$version" =~ $pattern ]]; then
    printf 'Android release version must be x.y.z, x.y.z-alpha.n, x.y.z-beta.n, or x.y.z-rc.n: %s\n' "$version" >&2
    return 1
  fi

  local major=$((10#${BASH_REMATCH[1]}))
  local minor=$((10#${BASH_REMATCH[2]}))
  local patch=$((10#${BASH_REMATCH[3]}))
  local channel="${BASH_REMATCH[5]}"
  local serial=0
  if [[ -n "${BASH_REMATCH[6]}" ]]; then
    serial=$((10#${BASH_REMATCH[6]}))
  fi
  if (( major > 20 || minor > 99 || patch > 99 || serial > 999 )); then
    printf 'Android release version exceeds versionCode component bounds: %s\n' "$version" >&2
    return 1
  fi

  local stage
  case "$channel" in
    alpha) stage=1 ;;
    beta) stage=2 ;;
    rc) stage=3 ;;
    "") stage=9 ;;
    *) return 1 ;;
  esac

  local code=$(( major * 100000000 + minor * 1000000 + patch * 10000 + stage * 1000 + serial ))
  if (( code > 2100000000 )); then
    printf 'Android versionCode exceeds the supported maximum: %s\n' "$code" >&2
    return 1
  fi
  printf '%s\n' "$code"
}

load_android_version() {
  local repository_root="$1"
  local version_file="$repository_root/apps/android/version.properties"
  if [[ ! -f "$version_file" ]]; then
    printf 'Android version file is missing: %s\n' "$version_file" >&2
    return 1
  fi
  local version
  version="$(sed -n 's/^[[:space:]]*version[[:space:]]*=[[:space:]]*//p' "$version_file" | tail -n 1 | tr -d '\r')"
  version="${version%"${version##*[![:space:]]}"}"
  version="${version#"${version%%[![:space:]]*}"}"
  if [[ -z "$version" ]]; then
    printf 'Android version is missing from %s\n' "$version_file" >&2
    return 1
  fi
  local code
  code="$(android_version_code "$version")" || return 1
  YAQMC_VERSION_NAME="$version"
  YAQMC_VERSION_CODE="$code"
  export YAQMC_VERSION_NAME YAQMC_VERSION_CODE
}
