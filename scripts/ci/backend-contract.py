"""Exercise the real CI server using HTTP identities. This is NOT Android/iOS app E2E."""

import argparse
import copy
import json
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
from pathlib import Path


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base-url", required=True)
    parser.add_argument("--report", type=Path, required=True)
    arguments = parser.parse_args()
    base = urllib.parse.urlparse(arguments.base_url)
    if (base.scheme != "http" or base.hostname not in ("127.0.0.1", "localhost", "::1")
            or base.username or base.password or base.path not in ("", "/")):
        parser.error("Only a loopback HTTP server without credentials or path is allowed")
    # Never honor host proxy configuration for disposable loopback traffic.
    opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))
    checks = []

    def request(method, path, payload=None, identity=None, status=200, raw=None):
        headers = {"Content-Type": "application/json"}
        if identity:
            headers.update({"Authorization": f"Bearer {identity['deviceToken']}",
                            "X-Device-Id": identity["deviceId"]})
        body = json.dumps(payload).encode("utf-8") if payload is not None else raw
        query = urllib.request.Request(arguments.base_url.rstrip("/") + path,
                                       data=body, headers=headers, method=method)
        try:
            with opener.open(query, timeout=10) as response:
                actual = response.status
                content = response.read()
        except urllib.error.HTTPError as error:
            actual = error.code
            content = error.read()
        if actual != status:
            # Tokens and server bodies are intentionally not written to logs or artifacts.
            raise AssertionError(f"{method} {path}: expected HTTP {status}, got {actual}")
        return json.loads(content) if content else None

    def check(condition, name):
        if not condition:
            raise AssertionError(name)
        checks.append(name)

    def pull(identity, since=0):
        response = request("GET", f"/v1/sync?since={since}", identity=identity)
        check(isinstance(response.get("serverTime"), int), "serverTime is an opaque integer cursor")
        check("changes" in response, "current clients receive wrapped changes")
        return response

    def push(identity, changes):
        return request("POST", "/v1/sync", {"baseTime": 0, "changes": changes}, identity)

    deadline = time.monotonic() + 60
    while True:
        try:
            health = request("GET", "/health")
            check(health["status"] == "ok", "health after real PostgreSQL initialization")
            break
        except (OSError, urllib.error.URLError):
            if time.monotonic() >= deadline:
                raise
            time.sleep(0.5)

    owner = request("POST", "/v1/pairs", {
        "nameA": "CI Anna", "nameB": "CI Victor", "sinceMillis": 0, "deviceName": "http-contract-a"
    })
    owner["deviceId"] = str(uuid.uuid4())
    partner = request("POST", "/v1/pairs/join", {
        "inviteCode": owner["inviteCode"], "deviceName": "http-contract-b"
    })
    partner["deviceId"] = str(uuid.uuid4())
    outsider = request("POST", "/v1/pairs", {
        "nameA": "Other", "nameB": "Pair", "sinceMillis": 0, "deviceName": "http-contract-other"
    })
    outsider["deviceId"] = str(uuid.uuid4())
    check(owner["pairId"] == partner["pairId"], "invitation joins the same pair")
    check(owner["deviceToken"] != partner["deviceToken"], "each HTTP identity receives a distinct token")
    request("GET", "/v1/sync?since=0", status=401)
    checks.append("unauthenticated sync is rejected")

    now = health["time"]
    event_id, secret_id = str(uuid.uuid4()), str(uuid.uuid4())
    event = {"id": event_id, "title": "CI event", "dateMillis": now,
             "annual": False, "updatedAt": now}
    secret = {"id": secret_id, "title": "CI surprise", "status": "ACTIVE", "updatedAt": now,
              "surprise": True, "ownerDeviceId": owner["deviceId"]}
    push(owner, {"events": [event], "wishes": [secret]})
    first = pull(partner)
    events = first["changes"]["events"]
    check(any(item["id"] == event_id for item in events), "partner pulls persisted shared event")
    check(all(item["id"] != secret_id for item in first["changes"]["wishes"]),
          "partner cannot pull the author's surprise")
    check(any(item["id"] == secret_id for item in pull(owner)["changes"]["wishes"]),
          "author can pull their own surprise")
    check(all(item["id"] != event_id for item in pull(outsider)["changes"]["events"]),
          "another pair cannot pull the shared event")
    check(not pull(partner, first["serverTime"])["changes"]["events"],
          "serverTime cursor does not replay unchanged events")

    newer = copy.deepcopy(event)
    newer.update({"title": "CI edited by partner", "updatedAt": now + 2})
    push(partner, {"events": [newer]})
    stale = copy.deepcopy(event)
    stale.update({"title": "stale retry", "updatedAt": now + 1})
    push(owner, {"events": [stale]})
    stored = next(item for item in pull(owner)["changes"]["events"] if item["id"] == event_id)
    check(stored["title"] == newer["title"], "stale retry cannot overwrite a newer LWW value")
    deleted = copy.deepcopy(newer)
    deleted.update({"updatedAt": now + 3, "deletedAt": now + 3})
    push(partner, {"events": [deleted]})
    stored = next(item for item in pull(owner)["changes"]["events"] if item["id"] == event_id)
    check(stored["deletedAt"] == deleted["deletedAt"], "partner receives tombstone without physical deletion")

    request("POST", "/v1/sync", identity=owner, raw=b"{broken", status=400)
    checks.append("malformed sync JSON is rejected")
    request("POST", "/v1/pairs/leave", identity=partner, status=204)
    request("GET", "/v1/sync?since=0", identity=partner, status=401)
    checks.append("leave revokes the device token")
    arguments.report.parent.mkdir(parents=True, exist_ok=True)
    arguments.report.write_text(json.dumps({
        "scope": "HTTP contract against real Ktor and disposable PostgreSQL",
        "android_ios_app_e2e": False, "production": False,
        "checks": list(dict.fromkeys(checks)),
    }, ensure_ascii=False, indent=2), encoding="utf-8")
    print(f"Real backend HTTP contract: {len(set(checks))} checks passed; this is not two-app E2E")


if __name__ == "__main__":
    main()
