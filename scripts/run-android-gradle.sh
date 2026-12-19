#!/usr/bin/env bash
set -euo pipefail

script_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=scripts/lib/android-toolchain.sh
source "$script_dir/lib/android-toolchain.sh"

if [[ $# -eq 0 ]]; then
  echo 'one or more explicit Gradle task paths are required' >&2
  exit 2
fi

for task in "$@"; do
  if [[ ! "$task" =~ ^:[a-zA-Z0-9:_-]+$ ]]; then
    echo "one or more explicit Gradle task paths are required: $task" >&2
    exit 2
  fi
done

configure_android_environment
run_android_gradle "$YAQMC_ANDROID_ROOT" "$@"
