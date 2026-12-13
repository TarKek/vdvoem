"""Select only an installed iOS 26.0 runtime; never install an SDK or simulator image."""

import json
import subprocess


def main():
    result = subprocess.run(["xcrun", "simctl", "list", "runtimes", "--json"],
                            check=True, text=True, capture_output=True)
    runtimes = [runtime for runtime in json.loads(result.stdout)["runtimes"]
                if runtime.get("isAvailable")
                and runtime["identifier"].startswith("com.apple.CoreSimulator.SimRuntime.iOS-")
                and runtime["version"].split(".")[:2] == ["26", "0"]]
    if not runtimes:
        raise SystemExit("Preinstalled iOS 26.0 runtime absent. Update the pinned runner deliberately; do not auto-download.")
    runtimes.sort(key=lambda runtime: tuple(map(int, runtime["version"].split("."))))
    print(runtimes[-1]["identifier"])


if __name__ == "__main__":
    main()
