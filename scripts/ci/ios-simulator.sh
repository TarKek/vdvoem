#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
output="$PWD/build/ci/ios/evidence"
derived="$PWD/build/ci/ios/DerivedData"
mkdir -p "$output"
# Source it so the selected preinstalled Xcode remains active for every later
# xcrun/xcodebuild invocation in this process (the workflow also persists it
# through GITHUB_ENV for subsequent steps).
source scripts/ci/check-apple-toolchain.sh

case "$(uname -m)" in
  arm64) kotlin_target=IosSimulatorArm64; kotlin_test=iosSimulatorArm64Test; framework_target=iosSimulatorArm64 ;;
  x86_64) kotlin_target=IosX64; kotlin_test=iosX64Test; framework_target=iosX64 ;;
  *) echo 'Unsupported simulator CPU' >&2; exit 1 ;;
esac

# Xcode's embedAndSign task owns the framework link. Pre-linking outside its
# environment made the same task run twice (18 extra minutes on the Intel runner).
runtime="$(python3 scripts/ci/select-ios-runtime.py)"
simulator="$(xcrun simctl create "Vdvoem-CI-${GITHUB_RUN_ID:-local}-$$" \
  com.apple.CoreSimulator.SimDeviceType.iPhone-16 "$runtime")"
cleanup() {
  python3 scripts/ci/run-bounded.py --seconds 30 -- xcrun simctl spawn "$simulator" log show --last 30m --style compact \
    --predicate 'process == "Vdvoem"' > "$output/simulator-log.txt" 2>&1 || true
  python3 scripts/ci/run-bounded.py --seconds 20 -- xcrun simctl shutdown "$simulator" || true
  python3 scripts/ci/run-bounded.py --seconds 20 -- xcrun simctl delete "$simulator" || true
}
trap cleanup EXIT
# Compile/link before boot: a stalled Simulator must not hide a host linker failure.
# Keychain needs Xcode's generated simulator identity even without a development
# team. Ad-hoc signing keeps the real Security.framework storage available.
python3 scripts/ci/run-bounded.py --seconds 1800 -- xcodebuild -project iosApp/Vdvoem.xcodeproj -scheme Vdvoem \
  -configuration Debug -sdk iphonesimulator -destination "id=$simulator" \
  -derivedDataPath "$derived" CODE_SIGN_IDENTITY=- CODE_SIGNING_ALLOWED=YES CODE_SIGNING_REQUIRED=YES \
  ENTITLEMENTS_REQUIRED=YES CODE_SIGN_INJECT_BASE_ENTITLEMENTS=YES \
  KOTLIN_FRAMEWORK_TARGET="$framework_target" \
  build-for-testing 2>&1 | tee "$output/xcodebuild.txt"

app="$derived/Build/Products/Debug-iphonesimulator/Vdvoem.app"
python3 scripts/ci/verify-ios-simulator-signing.py "$app" "$derived" \
  2>&1 | tee "$output/simulator-signing.txt"
if [[ ! -d "$app/compose-resources" ]]; then
  echo 'Compose resources are missing from the built iOS app.' >&2
  exit 1
fi

ditto -c -k --sequesterRsrc --keepParent "$app" "$output/Vdvoem-$(uname -m)-simulator.zip"
python3 scripts/ci/run-bounded.py --seconds 60 -- xcrun simctl boot "$simulator"
if ! python3 scripts/ci/run-bounded.py --seconds 900 -- xcrun simctl bootstatus "$simulator" -b \
  2>&1 | tee "$output/simulator-boot.txt"; then
  python3 scripts/ci/run-bounded.py --seconds 30 -- xcrun simctl list devices --json \
    > "$output/simulator-devices.json" 2>&1 || true
  ps -axo pid,ppid,%cpu,%mem,etime,command > "$output/runner-processes.txt"
  echo 'Simulator did not boot within 15 minutes; UI tests have not passed.' >&2
  exit 1
fi
xcrun simctl ui "$simulator" appearance light
xcrun simctl ui "$simulator" content_size large
xcrun simctl status_bar "$simulator" override --time '9:41' --batteryState charged --batteryLevel 100

run_test() {
  local label="$1" selector="$2"
  local result=0
  # Intel-hosted CoreSimulator can take several minutes to tear down the XCTest
  # runner after a passing case. Bound each invocation, but leave enough time for
  # test-result finalization beyond the individual case timeout.
  python3 scripts/ci/run-bounded.py --seconds 900 -- xcodebuild -project iosApp/Vdvoem.xcodeproj -scheme Vdvoem \
    -configuration Debug -destination "id=$simulator" -derivedDataPath "$derived" \
    -resultBundlePath "$output/$label.xcresult" -parallel-testing-enabled NO \
    "-only-testing:$selector" CODE_SIGN_IDENTITY=- CODE_SIGNING_ALLOWED=YES CODE_SIGNING_REQUIRED=YES \
    ENTITLEMENTS_REQUIRED=YES CODE_SIGN_INJECT_BASE_ENTITLEMENTS=YES \
    test-without-building 2>&1 | tee "$output/$label.txt" || result=$?
  xcrun xcresulttool export attachments --path "$output/$label.xcresult" \
    --output-path "$output/$label-attachments" || true
  xcrun simctl io "$simulator" screenshot "$output/$label.png" || true
  return "$result"
}
run_test pair-form VdvoemUITests/AppSmokeTests/testJoinInviteFieldAfterDismissingKeyboard
run_test light VdvoemUITests/AppSmokeTests/testPairKeyboardThemesLargeTextAndRelaunch
xcrun simctl ui "$simulator" appearance dark
run_test dark VdvoemUITests/AppSmokeTests/testCurrentSystemAppearanceAndTextSize
xcrun simctl ui "$simulator" content_size accessibility-extra-extra-extra-large
run_test dark-large-text VdvoemUITests/AppSmokeTests/testCurrentSystemAppearanceAndTextSize
xcrun simctl ui "$simulator" appearance light
run_test light-large-text VdvoemUITests/AppSmokeTests/testCurrentSystemAppearanceAndTextSize

python3 scripts/ci/run-bounded.py --seconds 2400 -- bash ./gradlew "$kotlin_test" \
  --console=plain --stacktrace --max-workers=2 2>&1 | tee "$output/gradle-native.txt"

python3 - <<'PY' > "$output/scope.json"
import json
import platform

print(json.dumps({
    "scope": "local UI and persistence in the real shared app",
    "architecture": platform.machine(),
    "xcode": "26.0.1", "runtime": "26.0",
    "themes": ["light", "dark"], "large_text_requested": True,
    "pixel_diff_or_accessibility_audit": False,
    "pair_form_keyboard_and_invite_reachability": True,
    "real_android_to_ios_sync": False,
    "physical_device_push_background": False,
}, indent=2))
PY
