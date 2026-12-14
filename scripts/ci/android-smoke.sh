#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
output="$PWD/build/ci/android/device"
mkdir -p "$output"

collect() {
  timeout 15s adb logcat -d -v threadtime > "$output/cleanup-logcat.txt" 2>&1 || true
  adb shell dumpsys activity activities > "$output/activities.txt" || true
  adb pull /sdcard/Android/data/app.vdvoem.kmpqa/files/ci "$output/screenshots" || true
  adb shell settings put system font_scale 1.0 || true
  adb shell cmd uimode night auto || true
  adb shell settings put system accelerometer_rotation 1 || true
}
trap collect EXIT
adb logcat -c
adb shell settings put secure show_ime_with_hard_keyboard 1
tests=(
  app.vdvoem.ci.AppSmokeTest
  app.vdvoem.ci.LegacyDatabaseTest
  app.vdvoem.ci.MigrationChainTest
  app.vdvoem.ci.PairEntryDetachTest
  app.vdvoem.ci.BackupPersistenceTest
  app.vdvoem.ci.CyclePersistenceTest
  app.vdvoem.ci.PreferencesPersistenceTest
)
bash ./gradlew :app:connectedKmpQaDebugAndroidTest -PkmpQa=true --console=plain --stacktrace --max-workers=2 \
  -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true \
  "-Pandroid.testInstrumentationRunnerArguments.class=$(IFS=,; echo "${tests[*]}")"

# A separate process launch verifies the pair written by the UI test survived process death.
adb shell am force-stop app.vdvoem.kmpqa
adb shell am start -W -n app.vdvoem.kmpqa/app.vdvoem.MainActivity
python3 scripts/ci/verify-android-saved-state.py "$output"
logcat_status=1
for attempt in 1 2 3; do
  if timeout 15s adb logcat -d -v threadtime > "$output/logcat.txt" 2> "$output/logcat-attempt-$attempt.stderr"; then
    logcat_status=0
    break
  else
    logcat_status=$?
    echo "Android smoke logcat attempt $attempt failed with exit $logcat_status."
  fi
  if [[ "$attempt" -lt 3 ]]; then sleep 1; fi
done
if [[ "$logcat_status" -ne 0 ]]; then
  echo '::error::Could not collect the required post-relaunch logcat after three attempts.'
  exit "$logcat_status"
fi
if grep -E 'FATAL EXCEPTION|ANR in app\.vdvoem\.kmpqa|Process: app\.vdvoem\.kmpqa.*has died' "$output/logcat.txt"; then
  echo '::error::Crash or ANR detected during Android smoke.'
  exit 1
fi
