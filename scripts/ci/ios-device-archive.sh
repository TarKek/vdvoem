#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/../.."
source scripts/ci/check-apple-toolchain.sh

required=(
  IOS_CERTIFICATE_P12_BASE64
  IOS_CERTIFICATE_PASSWORD
  IOS_PROVISION_PROFILE_BASE64
  IOS_PROVISIONING_PROFILE_NAME
  IOS_TEAM_ID
)
for name in "${required[@]}"; do
  if [[ -z "${!name:-}" ]]; then
    echo "::error::Missing required iOS signing secret: $name"
    exit 1
  fi
done

output="$PWD/build/ci/ios/device"
archive="$output/Vdvoem.xcarchive"
keychain="$RUNNER_TEMP/vdvoem-signing.keychain-db"
profile_dir="$HOME/Library/MobileDevice/Provisioning Profiles"
mkdir -p "$output" "$profile_dir"
umask 077

python3 - "$RUNNER_TEMP/vdvoem-signing.p12" <<'PY'
import base64
import os
import sys
from pathlib import Path

Path(sys.argv[1]).write_bytes(base64.b64decode(os.environ["IOS_CERTIFICATE_P12_BASE64"]))
PY
python3 - "$RUNNER_TEMP/vdvoem.mobileprovision" <<'PY'
import base64
import os
import sys
from pathlib import Path

Path(sys.argv[1]).write_bytes(base64.b64decode(os.environ["IOS_PROVISION_PROFILE_BASE64"]))
PY

security create-keychain -p "" "$keychain"
security set-keychain-settings -lut 3600 "$keychain"
security unlock-keychain -p "" "$keychain"
security import "$RUNNER_TEMP/vdvoem-signing.p12" -P "$IOS_CERTIFICATE_PASSWORD" \
  -A -t cert -f pkcs12 -k "$keychain"
security list-keychains -d user -s "$keychain"
security default-keychain -s "$keychain"
cp "$RUNNER_TEMP/vdvoem.mobileprovision" "$profile_dir/$IOS_PROVISIONING_PROFILE_NAME.mobileprovision"

cleanup() {
  security delete-keychain "$keychain" 2>/dev/null || true
  rm -f "$RUNNER_TEMP/vdvoem-signing.p12" "$RUNNER_TEMP/vdvoem.mobileprovision"
}
trap cleanup EXIT

rm -rf "$archive" "$output/export"
xcodebuild -project iosApp/Vdvoem.xcodeproj -scheme Vdvoem \
  -configuration Release -destination generic/platform=iOS \
  -archivePath "$archive" -derivedDataPath "$output/DerivedData" \
  DEVELOPMENT_TEAM="$IOS_TEAM_ID" CODE_SIGN_STYLE=Manual \
  PROVISIONING_PROFILE_SPECIFIER="$IOS_PROVISIONING_PROFILE_NAME" \
  CODE_SIGN_IDENTITY='Apple Development' KOTLIN_FRAMEWORK_TARGET=iosArm64 \
  archive | tee "$output/archive.txt"

cat > "$output/ExportOptions.plist" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
<key>method</key><string>development</string>
<key>signingStyle</key><string>manual</string>
<key>teamID</key><string>$IOS_TEAM_ID</string>
<key>provisioningProfiles</key><dict>
<key>app.vdvoem</key><string>$IOS_PROVISIONING_PROFILE_NAME</string>
</dict>
</dict></plist>
PLIST

xcodebuild -exportArchive -archivePath "$archive" -exportPath "$output/export" \
  -exportOptionsPlist "$output/ExportOptions.plist" | tee "$output/export.txt"
find "$output/export" -maxdepth 1 -name '*.ipa' -exec cp {} "$output/vdvoem.ipa" \;
if [[ ! -s "$output/vdvoem.ipa" ]]; then
  echo '::error::xcodebuild did not produce an IPA.'
  exit 1
fi
