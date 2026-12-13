"""Name signed and unsigned APKs explicitly; never label an unsigned APK as installable."""

import json
import os
import shutil
from pathlib import Path


def main():
    root = Path(__file__).resolve().parents[2]
    outputs = root / "app/build/outputs/apk"
    metadata = json.loads((outputs / "debug/output-metadata.json").read_text(encoding="utf-8"))
    version = metadata["elements"][0]["versionName"]
    if not version or any(character not in "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ.-_+" for character in version):
        raise SystemExit("Unexpected APK version name")
    signed = os.environ.get("SIGNED_BUILD") == "true"
    destination = root / "build/ci/android/artifacts"
    destination.mkdir(parents=True, exist_ok=True)
    for variant in ("debug", "release"):
        apks = list((outputs / variant).glob("*.apk"))
        if len(apks) != 1:
            raise SystemExit(f"Expected one {variant} APK, found {len(apks)}")
        suffix = "-unsigned" if variant == "release" and not signed else ""
        shutil.copy2(apks[0], destination / f"vdvoem-{version}-{variant}{suffix}.apk")


if __name__ == "__main__":
    main()
