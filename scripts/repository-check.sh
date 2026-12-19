#!/usr/bin/env bash
set -euo pipefail

script_dir="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=scripts/lib/android-toolchain.sh
source "$script_dir/lib/android-toolchain.sh"

if [[ $# -eq 0 ]]; then
  echo "usage: $0 <gradle-task> [gradle-options...]" >&2
  exit 2
fi

resolve_android_java
run_repository_checks --console=plain --quiet "$@"
