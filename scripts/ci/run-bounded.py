#!/usr/bin/env python3
"""Run a CI subprocess with a wall-clock deadline, including its child processes."""

import argparse
import os
import signal
import subprocess
import sys


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--seconds", required=True, type=int)
    parser.add_argument("command", nargs=argparse.REMAINDER)
    args = parser.parse_args()
    command = args.command[1:] if args.command[:1] == ["--"] else args.command
    if args.seconds <= 0 or not command:
        parser.error("a positive deadline and a command are required")
    unix = os.name == "posix"
    process = subprocess.Popen(command, start_new_session=unix)

    def stop():
        try:
            if unix:
                os.killpg(process.pid, signal.SIGTERM)
            elif process.poll() is None:
                process.terminate()
        except ProcessLookupError:
            return
        try:
            process.wait(timeout=5)
        except subprocess.TimeoutExpired:
            try:
                if unix:
                    os.killpg(process.pid, signal.SIGKILL)
                else:
                    process.kill()
            except ProcessLookupError:
                pass
            process.wait()

    def interrupted(number, _frame):
        stop()
        raise SystemExit(128 + number)

    signal.signal(signal.SIGTERM, interrupted)
    signal.signal(signal.SIGINT, interrupted)
    try:
        return process.wait(timeout=args.seconds)
    except subprocess.TimeoutExpired:
        print(f"CI command exceeded {args.seconds}s; terminating its process group.", file=sys.stderr)
        stop()
        return 124


if __name__ == "__main__":
    sys.exit(main())
