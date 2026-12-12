#!/usr/bin/env bash
set -euo pipefail

# Fork PRs have no secrets. Keep local/CI key identity when all four secrets exist.
if [[ -z "${KEYSTORE_BASE64:-}" ]]; then
  printf 'signed=false\n' >> "$GITHUB_OUTPUT"
  echo 'Signing secret absent: debug uses its generated key; release artifact is unsigned.'
  exit 0
fi
for name in VDVOEM_STORE_PASSWORD VDVOEM_KEY_ALIAS VDVOEM_KEY_PASSWORD; do
  if [[ -z "${!name:-}" ]]; then
    echo "::error::Signing is partially configured: $name is missing."
    exit 1
  fi
done
umask 077
mkdir -p "$RUNNER_TEMP/signing"
printf '%s' "$KEYSTORE_BASE64" | base64 --decode > "$RUNNER_TEMP/signing/app.keystore"
python3 - <<'PY'
import os
from pathlib import Path

values = {
    "VDVOEM_STORE_FILE": str(Path(os.environ["RUNNER_TEMP"]) / "signing/app.keystore"),
    **{key: os.environ[key] for key in (
        "VDVOEM_STORE_PASSWORD", "VDVOEM_KEY_ALIAS", "VDVOEM_KEY_PASSWORD"
    )},
}
with open(os.environ["GITHUB_ENV"], "a", encoding="utf-8") as stream:
    for key, value in values.items():
        if "\n" in value or "\r" in value:
            raise SystemExit(f"{key} must be a single line")
        stream.write(f"{key}={value}\n")
PY
printf 'signed=true\n' >> "$GITHUB_OUTPUT"
