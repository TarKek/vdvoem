#!/usr/bin/env python3
"""Extract only localhost.run JSON registrations, rejecting unsafe or rotated hosts."""

import argparse
import json
import re
import sys
from pathlib import Path


HOST = re.compile(r"[a-z0-9]+\.app\.lhr\.life")
REGISTRATION = "run.localhost.tunnel.registered"


class RegistrationError(ValueError):
    """A registration cannot be used for this disposable endpoint."""


def registered_endpoint(log: str, expected_url: str | None = None) -> str | None:
    """Read JSON lines; an incomplete final event is picked up by the next poll."""
    endpoint = None
    for line in log.splitlines():
        try:
            event = json.loads(line)
        except json.JSONDecodeError:
            continue
        if not isinstance(event, dict) or event.get("type") != REGISTRATION:
            continue
        data = event.get("data")
        address = data.get("address") if isinstance(data, dict) else None
        if not isinstance(address, str) or not HOST.fullmatch(address):
            raise RegistrationError("registration contains an invalid address")
        candidate = f"https://{address}"
        if (endpoint is not None and candidate != endpoint) or (
            expected_url is not None and candidate != expected_url
        ):
            raise RegistrationError("tunnel address rotated")
        endpoint = candidate
    if expected_url is not None and endpoint is None:
        raise RegistrationError("initial registration is missing")
    return endpoint


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("log", type=Path)
    parser.add_argument("--expected-url")
    args = parser.parse_args()
    try:
        log = args.log.read_text(encoding="utf-8", errors="replace")
        endpoint = registered_endpoint(log, args.expected_url)
    except OSError:
        print("Backend E2E: localhost.run registration log is unavailable.", file=sys.stderr)
        return 1
    except RegistrationError as error:
        # Error messages are fixed; raw SSH events can include the runner's source IP.
        print(f"Backend E2E: localhost.run {error}.", file=sys.stderr)
        return 1
    if endpoint is not None:
        print(endpoint)
    return 0


if __name__ == "__main__":
    sys.exit(main())
