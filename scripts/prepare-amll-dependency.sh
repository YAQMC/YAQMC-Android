#!/usr/bin/env bash
set -euo pipefail

AMLL_ANDROID_REPOSITORY="https://github.com/YAQMC/amll-android.git"
AMLL_ANDROID_COMMIT="1a3e2c413af96001b0e2c01684e60437ba1438c2"
temp_root="${RUNNER_TEMP:-${TMPDIR:-/tmp}}"
checkout="$(mktemp -d "$temp_root/yaqmc-amll-android.XXXXXX")"
cleanup() {
  rm -rf -- "$checkout"
}
trap cleanup EXIT

git init -q "$checkout"
git -C "$checkout" remote add origin "$AMLL_ANDROID_REPOSITORY"
git -C "$checkout" fetch --depth 1 origin "$AMLL_ANDROID_COMMIT"
git -C "$checkout" checkout --detach FETCH_HEAD

actual="$(git -C "$checkout" rev-parse HEAD)"
if [[ "$actual" != "$AMLL_ANDROID_COMMIT" ]]; then
  echo 'AMLL Android checkout did not match the pinned commit' >&2
  exit 1
fi

if [[ -f "$checkout/gradlew" ]]; then
  bash "$checkout/gradlew" --no-daemon -p "$checkout" :amll:publishReleasePublicationToMavenLocal
else
  echo 'AMLL Android Gradle wrapper is missing' >&2
  exit 1
fi
printf 'Published dev.yaqmc:amll-android from %s\n' "$AMLL_ANDROID_COMMIT"
