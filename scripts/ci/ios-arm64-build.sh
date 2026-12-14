#!/usr/bin/env bash
set -euo pipefail
configuration="${1:-Debug}"
case "$configuration" in
  Debug) deadline=2400 ;;
  Release) deadline=4200 ;;
  *) echo 'Expected Debug or Release' >&2; exit 2 ;;
esac
cd "${2:-$(dirname "$0")/../..}"
output="$PWD/build/ci/ios-arm64/evidence"
derived="$PWD/build/ci/ios-arm64/DerivedData"
mkdir -p "$output"

stage=toolchain
toolchain=NOT_RUN
build=NOT_RUN
verification=NOT_RUN
report_scope() {
  local status=$? result=FAIL
  trap - EXIT
  if [[ "$status" -eq 0 ]]; then
    result=PASS
  else
    case "$stage" in
      toolchain) toolchain=FAIL ;;
      xcodebuild) build=FAIL ;;
      bundle_verification) verification=FAIL ;;
    esac
  fi
  # Only fixed scope and check statuses belong here: no environment or signing data.
  cat > "$output/scope.txt" <<EOF
Результат: $result (exit=$status; этап=$stage).
Toolchain: $toolchain. Xcode build: $build. Проверка bundle: $verification.
Цель: $configuration, generic/platform=iOS, iphoneos SDK 26.0, arm64, KOTLIN_FRAMEWORK_TARGET=iosArm64.
Среда: macos-15-intel (x86_64), Xcode 26.0.1; лимит xcodebuild — $deadline секунд.
Успешный результат подтверждает компиляцию/линковку общего Kotlin framework,
Xcode host и WidgetKit extension для iOS arm64, наличие ресурсов Compose в .app.
Подпись отключена (CODE_SIGNING_ALLOWED=NO); подписанный IPA не создаётся.
Подпись, provisioning, установка и запуск на физическом iPhone не проверены.
Runtime, UI, сохранение данных, push, фоновые задачи и App Groups не проверены.
Симулятор и тесты не запускаются; этот отчёт не подтверждает их прохождение.
Упаковка IPA для самостоятельной подписи проверяется отдельно.
EOF
  cat "$output/scope.txt"
  if [[ -n "${GITHUB_STEP_SUMMARY:-}" ]]; then
    cat "$output/scope.txt" >> "$GITHUB_STEP_SUMMARY" || true
  fi
  exit "$status"
}
trap report_scope EXIT

# Source in this shell so the pinned DEVELOPER_DIR reaches Xcode and Gradle.
export EXPECTED_XCODE_VERSION=26.0.1 EXPECTED_ARCHITECTURE=x86_64
source scripts/ci/check-apple-toolchain.sh > "$output/toolchain.txt" 2>&1
cat "$output/toolchain.txt"
device_sdk="$(xcrun --sdk iphoneos --show-sdk-version 2>> "$output/toolchain.txt")"
printf 'iPhoneOS SDK: %s\n' "$device_sdk" | tee -a "$output/toolchain.txt"
if [[ "$device_sdk" != 26.0* ]]; then
  echo 'iPhoneOS SDK differs from the pinned 26.0 SDK.' >&2
  exit 1
fi
toolchain=PASS

stage=xcodebuild
# The project's embedAndSignAppleFrameworkForXcode phase links iosArm64 and
# copies Compose resources. Do not pre-link or skip that phase.
python3 scripts/ci/run-bounded.py --seconds "$deadline" -- xcodebuild \
  -project iosApp/Vdvoem.xcodeproj -scheme Vdvoem \
  -configuration "$configuration" -sdk iphoneos -destination generic/platform=iOS \
  -derivedDataPath "$derived" \
  CODE_SIGNING_ALLOWED=NO CODE_SIGNING_REQUIRED=NO CODE_SIGN_IDENTITY= \
  ARCHS=arm64 ONLY_ACTIVE_ARCH=YES KOTLIN_FRAMEWORK_TARGET=iosArm64 \
  build 2>&1 | tee "$output/xcodebuild.txt"
build=PASS

verify_binary() {
  local binary="$1" architectures platform
  architectures="$(xcrun lipo -archs "$binary")"
  printf '%s: architectures=%s\n' "${binary##*/}" "$architectures"
  file "$binary"
  if [[ "$architectures" != arm64 ]]; then
    echo 'Expected an arm64-only executable.' >&2
    exit 1
  fi
  # arm64 can also be a simulator binary; inspect the actual Mach-O platform.
  platform="$(xcrun vtool -show-build "$binary")"
  printf '%s\n' "$platform"
  if ! grep -Eq '^[[:space:]]*platform[[:space:]]+IOS[[:space:]]*$' <<< "$platform"; then
    echo 'Expected the iOS device Mach-O platform.' >&2
    exit 1
  fi
}

verify_bundle() {
  local bundle="$1" executable binary
  executable="$(/usr/libexec/PlistBuddy -c 'Print :CFBundleExecutable' "$bundle/Info.plist")"
  if [[ "$(/usr/libexec/PlistBuddy -c 'Print :DTPlatformName' "$bundle/Info.plist")" != iphoneos ]]; then
    echo 'Expected an iPhoneOS bundle.' >&2
    exit 1
  fi
  verify_binary "$bundle/$executable"
  # Xcode Debug builds may put the linked host code in a separate dylib.
  for binary in "$bundle"/*.dylib; do
    [[ -f "$binary" ]] || continue
    verify_binary "$binary"
  done
}

stage=bundle_verification
app="$derived/Build/Products/$configuration-iphoneos/Vdvoem.app"
{
  verify_bundle "$app"
  # Vdvoem has a required target dependency and Embed App Extensions phase.
  verify_bundle "$app/PlugIns/VdvoemWidgets.appex"
  if [[ ! -d "$app/compose-resources" ]] || \
      [[ -z "$(find "$app/compose-resources" -type f -print -quit)" ]]; then
    echo 'Compose resources are missing or empty in the built iOS app.' >&2
    exit 1
  fi
  echo 'PASS: iOS arm64 app, embedded WidgetKit extension and non-empty Compose resources.'
} 2>&1 | tee "$output/bundle-verification.txt"
verification=PASS
stage=complete
