"""Inspect real emulator accessibility after force-stop; no server calls or fake app state."""

import subprocess
import sys
import time
from pathlib import Path


def main():
    output = Path(sys.argv[1])
    deadline = time.monotonic() + 30
    last_xml = ""
    while time.monotonic() < deadline:
        subprocess.run(["adb", "shell", "uiautomator", "dump", "/sdcard/ci-relaunch.xml"],
                       check=False, capture_output=True, timeout=15)
        result = subprocess.run(["adb", "exec-out", "cat", "/sdcard/ci-relaunch.xml"],
                                check=False, capture_output=True, timeout=10)
        last_xml = result.stdout.decode("utf-8", errors="replace")
        if "CI Anna" in last_xml and "CI Victor" in last_xml:
            (output / "relaunch.xml").write_text(last_xml, encoding="utf-8")
            with (output / "relaunch.png").open("wb") as stream:
                subprocess.run(["adb", "exec-out", "screencap", "-p"], stdout=stream, check=True)
            print("Pair names survived force-stop and relaunch")
            return
        time.sleep(0.5)
    (output / "relaunch.xml").write_text(last_xml, encoding="utf-8")
    raise SystemExit("Pair names were not visible after force-stop; inspect relaunch.xml")


if __name__ == "__main__":
    main()
