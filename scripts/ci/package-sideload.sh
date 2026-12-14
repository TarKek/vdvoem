#!/usr/bin/env bash
set -euo pipefail
app="${1:?Expected path to Vdvoem.app}"
tag="${2:?Expected release tag}"
[[ "$tag" =~ ^v[0-9]+\.[0-9]+\.[0-9]+$ ]]
version="${tag#v}"
ipa="$PWD/vdvoem-$version-sideload.ipa"
stage="$(mktemp -d)"
trap 'rm -rf "$stage"' EXIT
bundle="$stage/Payload/Vdvoem.app"
mkdir -p "$stage/Payload"
ditto --norsrc --noextattr "$app" "$bundle"

# A personal team can sign just the host without the widget's App Group.
rm -rf "$bundle/PlugIns/VdvoemWidgets.appex"
if [[ -d "$bundle/PlugIns" ]]; then rmdir "$bundle/PlugIns"; fi
[[ ! -e "$bundle/embedded.mobileprovision" && ! -e "$bundle/_CodeSignature" ]]
plist() { /usr/libexec/PlistBuddy -c "Print :$1" "$bundle/Info.plist"; }
[[ "$(plist CFBundleIdentifier)" == app.vdvoem ]]
[[ "$(plist CFBundleShortVersionString)" == "$version" ]]
[[ "$(plist DTPlatformName)" == iphoneos ]]
[[ -x "$bundle/$(plist CFBundleExecutable)" ]]
(cd "$stage" && zip -qry -y app.ipa Payload)
unzip -tq "$stage/app.ipa"
mv "$stage/app.ipa" "$ipa"
shasum -a 256 "$ipa"
