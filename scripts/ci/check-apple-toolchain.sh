#!/usr/bin/env bash
set -euo pipefail
if [[ "$(uname -s)" != Darwin ]]; then
  echo 'Apple binaries require macOS with Xcode.' >&2
  exit 1
fi
if [[ -n "${EXPECTED_ARCHITECTURE:-}" && "$(uname -m)" != "$EXPECTED_ARCHITECTURE" ]]; then
  echo "Runner architecture mismatch: expected $EXPECTED_ARCHITECTURE, got $(uname -m)." >&2
  exit 1
fi
expected_version="${EXPECTED_XCODE_VERSION:-26.0.1}"
if [[ -d "/Applications/Xcode_26.0.1.app/Contents/Developer" ]]; then
  export DEVELOPER_DIR="/Applications/Xcode_26.0.1.app/Contents/Developer"
elif [[ -d "/Applications/Xcode_26.0.app/Contents/Developer" ]]; then
  # Some runner-image manifests expose the same Xcode as the shorter alias.
  # The version check below remains mandatory; this is not a version downgrade.
  export DEVELOPER_DIR="/Applications/Xcode_26.0.app/Contents/Developer"
else
  echo 'Pinned Xcode 26.0.1 is absent at both supported preinstalled paths. No automatic download.' >&2
  exit 1
fi
if [[ -n "${GITHUB_ENV:-}" ]]; then
  printf 'DEVELOPER_DIR=%s\n' "$DEVELOPER_DIR" >> "$GITHUB_ENV"
fi
xcodebuild -version
version="$(xcodebuild -version | awk 'NR == 1 { print $2 }')"
if [[ "$version" != "$expected_version" ]]; then
  echo "Xcode $version differs from the pinned toolchain $expected_version." >&2
  exit 1
fi
sdk_version="$(xcrun --sdk iphonesimulator --show-sdk-version)"
if [[ "$sdk_version" != 26.0* ]]; then
  echo "iOS Simulator SDK $sdk_version is not the pinned 26.0 SDK." >&2
  exit 1
fi
printf 'iOS Simulator SDK: %s\n' "$sdk_version"
printf 'CPU: %s\n' "$(uname -m)"
