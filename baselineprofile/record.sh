#!/usr/bin/env bash
# Records the baseline profile on ONE device, given by serial (API 33+, or a rooted emulator).
# The Gradle task installs on every attached device; this never touches any other.
#   baselineprofile/record.sh emulator-5554
set -euo pipefail
serial=${1:?usage: record.sh <device serial>}
cd "$(dirname "$0")/.."
[ -n "${SKIP_BUILD:-}" ] || ./gradlew :app:assembleNonMinifiedRelease :baselineprofile:assembleNonMinifiedRelease -q
for apk in app baselineprofile; do
  adb -s "$serial" install -r "$(find $apk/build/outputs/apk/nonMinifiedRelease -name '*.apk' | head -1)"
done
result=$(adb -s "$serial" shell am instrument -w \
  -e androidx.benchmark.enabledRules BaselineProfile \
  app.komanoki.baselineprofile/androidx.test.runner.AndroidJUnitRunner)
echo "$result"
grep -q '^OK' <<<"$result"
from=/sdcard/Android/media/app.komanoki.baselineprofile
to=app/src/release/generated/baselineProfiles
mkdir -p "$to"
# One recording serves as both the baseline and the startup profile.
file=$(adb -s "$serial" shell "ls -t $from/*_generate-startup-prof.txt" | head -1 | tr -d '\r')
adb -s "$serial" pull "$file" "$to/startup-prof.txt"
cp "$to/startup-prof.txt" "$to/baseline-prof.txt"
