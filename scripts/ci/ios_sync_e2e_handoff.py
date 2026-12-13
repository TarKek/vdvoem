#!/usr/bin/env python3
"""Small, dependency-free helpers for the iOS sync E2E handoff.

The runner deliberately keeps this file boring: database reports contain only
assertion names and UUIDs, and the backend waiter never prints an API response
or an endpoint URL.  This makes it possible to retain the online checkpoint
between GitHub Actions steps without retaining credentials in an artifact.
"""

import argparse
import hashlib
import json
import os
import pathlib
import plistlib
import re
import shutil
import sqlite3
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import zipfile
from contextlib import closing


ROOT = pathlib.Path(__file__).resolve().parents[2]
WORKFLOW_REPO = "TarKek/vdvoem"
WORKFLOW_PATH = ".github/workflows/backend-e2e.yml"
BASE_URL_RE = re.compile(
    r"\Ahttps://(?:[a-z0-9]+(?:-[a-z0-9]+)*\.trycloudflare\.com|[a-z0-9]+\.app\.lhr\.life)\Z"
)
MARKER_RE = re.compile(r"\A[A-Za-z0-9-]{1,48}\Z")
INVITE_RE = re.compile(r"\A[A-Z0-9]{8}\Z")
SIMULATOR_RE = re.compile(r"\A[A-Za-z0-9-]{1,80}\Z")
UUID_RE = re.compile(r"\A[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}\Z")

CHECK_NAMES = (
    "both_events_same_pair",
    "shared_diary_received",
    "shared_reminder_received",
    "private_reminder_absent",
    "surprise_wish_absent",
    "surprise_gift_absent",
    "task_tombstone_received",
)
PRIVACY_CHECKS = (
    "private_reminder_absent",
    "surprise_wish_absent",
    "surprise_gift_absent",
)
ONLINE_CHECK_MARKERS = (
    "ios_joined_using_shared_ui",
    "android_event_received_before_local_create",
    "ios_event_created_using_shared_ui",
    "ios_manual_sync_finished_with_no_pending_changes",
    "ios_pair_connection_visible_after_process_relaunch",
    "both_events_visible_after_process_relaunch",
)
ALLOWED_SCREEN_NAMES = {
    "sync-e2e-01-android-event-received",
    "sync-e2e-02-after-exchange",
    "sync-e2e-03-after-process-relaunch",
    "sync-e2e-04-offline-cold-launch",
}


class HandoffError(RuntimeError):
    """An expected, deliberately non-sensitive CI assertion failure."""


def require(condition, message):
    if not condition:
        raise HandoffError(message)


def validate_base_url(url):
    if not isinstance(url, str) or not BASE_URL_RE.fullmatch(url):
        raise HandoffError("invalid_disposable_backend_url")
    parsed = urllib.parse.urlsplit(url)
    require(
        parsed.scheme == "https"
        and parsed.hostname
        and parsed.port is None
        and not parsed.username
        and not parsed.password
        and not parsed.query
        and not parsed.fragment
        and parsed.path in ("", "/"),
        "invalid_disposable_backend_url",
    )
    require(
        parsed.hostname.lower() not in {"185.213.240.43", "185-213-240-43"},
        "production_backend_forbidden",
    )
    return url


def sha256_text(value):
    return hashlib.sha256(value.encode("utf-8")).hexdigest()


def _table_names(connection):
    return {
        row[0]
        for row in connection.execute(
            "SELECT name FROM sqlite_master WHERE type='table'"
        )
    }


def _check_schema(connection):
    for table in _table_names(connection):
        quoted = '"' + table.replace('"', '""') + '"'
        columns = connection.execute("PRAGMA table_info(" + quoted + ")").fetchall()
        names = " ".join(row[1] for row in columns)
        require(
            not re.search(
                r"token|secret|credential|vault|keychain|password",
                table + " " + names,
                re.IGNORECASE,
            ),
            "unsafe_schema",
        )


def _report_from_connection(connection, marker, phase):
    require(MARKER_RE.fullmatch(marker or "") is not None, "missing_fixture_parameters")
    tables = _table_names(connection)
    required_tables = {
        "events",
        "diary_entries",
        "diary_reminders",
        "wishes",
        "gifts",
        "tasks",
    }
    require(required_tables.issubset(tables), "missing_fixture_table")

    checks = {name: {"passed": False, "ids": []} for name in CHECK_NAMES}
    event_rows = connection.execute(
        "SELECT id, pairId, title, deletedAt FROM events WHERE title IN (?, ?)",
        ("A-" + marker, "B-" + marker),
    ).fetchall()
    pair_id = event_rows[0][1] if event_rows else None
    event_ids = {row[2][0]: row[0] for row in event_rows if row[2] in ("A-" + marker, "B-" + marker)}
    event_ok = (
        len(event_rows) == 2
        and {row[2] for row in event_rows} == {"A-" + marker, "B-" + marker}
        and bool(pair_id)
        and all(row[1] == pair_id and row[3] is None for row in event_rows)
        and all(row[0] for row in event_rows)
        and len({row[0] for row in event_rows}) == 2
    )
    checks["both_events_same_pair"] = {
        "passed": event_ok,
        "ids": [row[0] for row in event_rows],
    }
    def positive(name, table, field, prefix, extra):
        rows = connection.execute(
            "SELECT id, pairId, deletedAt" +
            (", isPrivate" if table == "diary_reminders" else "") +
            " FROM " + table + " WHERE " + field + " = ?",
            (prefix + marker,),
        ).fetchall()
        checks[name] = {
            "passed": (
                len(rows) == 1
                and bool(rows[0][0])
                and bool(pair_id)
                and rows[0][1] == pair_id
                and extra(rows[0])
            ),
            "ids": [row[0] for row in rows],
        }

    def absent(name, table, field, prefix):
        ids = [
            row[0]
            for row in connection.execute(
                "SELECT id FROM " + table + " WHERE " + field + " = ?",
                (prefix + marker,),
            )
        ]
        checks[name] = {"passed": not ids, "ids": ids}

    positive(
        "shared_diary_received",
        "diary_entries",
        "title",
        "D-",
        lambda row: row[2] is None,
    )
    positive(
        "shared_reminder_received",
        "diary_reminders",
        "text",
        "R-",
        lambda row: row[2] is None and row[3] == 0,
    )
    absent("private_reminder_absent", "diary_reminders", "text", "P-")
    absent("surprise_wish_absent", "wishes", "title", "W-")
    absent("surprise_gift_absent", "gifts", "title", "G-")
    positive(
        "task_tombstone_received",
        "tasks",
        "title",
        "T-",
        lambda row: row[2] is not None,
    )
    passed = all(value["passed"] for value in checks.values())
    return {
        "schemaVersion": 1,
        "phase": phase,
        "snapshotCollected": True,
        "checks": checks,
        "pairId": pair_id,
        "eventIds": {
            "android": event_ids.get("A"),
            "ios": event_ids.get("B"),
        },
        # This is the complete identity/privacy surface compared at handoff;
        # titles, notes and other user data are intentionally not reported.
        "uuid": {
            "pairId": pair_id,
            "events": {
                "android": event_ids.get("A"),
                "ios": event_ids.get("B"),
            },
            "fixtures": {
                name: sorted(value["ids"]) for name, value in checks.items()
            },
        },
        "privacy": {
            name: {
                "passed": checks[name]["passed"],
                "ids": sorted(checks[name]["ids"]),
            }
            for name in PRIVACY_CHECKS
        },
        "passed": passed,
    }


def collect_database_report(database, marker, phase):
    """Collect a sanitized report from a SQLite database (also used by tests)."""
    report = {
        "schemaVersion": 1,
        "phase": phase,
        "snapshotCollected": False,
        "checks": {name: {"passed": False, "ids": []} for name in CHECK_NAMES},
        "passed": False,
    }
    try:
        with closing(sqlite3.connect(str(database), timeout=5)) as connection:
            _check_schema(connection)
            report = _report_from_connection(connection, marker, phase)
    except Exception as error:  # fixed error names only; never report DB data
        report["errorType"] = type(error).__name__
        if isinstance(error, (HandoffError, sqlite3.Error)):
            report["error"] = str(error)
    return report


def collect_from_simulator(simulator, marker, phase, report_path, container_path):
    require(SIMULATOR_RE.fullmatch(simulator or "") is not None, "invalid_simulator")
    result = subprocess.run(
        ["xcrun", "simctl", "get_app_container", simulator, "app.vdvoem", "data"],
        check=False,
        text=True,
        capture_output=True,
        timeout=20,
    )
    require(result.returncode == 0, "simulator_container_unavailable")
    container = pathlib.Path(result.stdout.strip())
    require(container.is_dir() and container.is_absolute(), "simulator_container_unavailable")
    db = container / "Library/Application Support/vdvoem/databases/vdvoem.db"
    require(db.is_file(), "database_unavailable")
    snapshot = pathlib.Path(report_path).with_suffix(".snapshot.db")
    try:
        with closing(sqlite3.connect("file:" + str(db) + "?mode=ro", uri=True, timeout=5)) as source:
            with closing(sqlite3.connect(str(snapshot))) as destination:
                source.backup(destination)
        report = collect_database_report(snapshot, marker, phase)
    finally:
        snapshot.unlink(missing_ok=True)
    pathlib.Path(container_path).write_text(str(container) + "\n", encoding="utf-8")
    pathlib.Path(report_path).write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    require(report.get("passed") is True, "database_fixtures_failed")


def compare_database_reports(online, offline, online_container, offline_container):
    """Compare exactly the UUID/privacy contract, without comparing user text."""
    online_uuid = online.get("uuid")
    offline_uuid = offline.get("uuid")
    online_privacy = online.get("privacy")
    offline_privacy = offline.get("privacy")
    uuid_equal = bool(online_uuid) and online_uuid == offline_uuid
    privacy_equal = bool(online_privacy) and online_privacy == offline_privacy
    same_container = bool(online_container) and online_container == offline_container
    mismatch = []
    if not online.get("passed"):
        mismatch.append("online_database_failed")
    if not offline.get("passed"):
        mismatch.append("offline_database_failed")
    if not same_container:
        mismatch.append("data_container_changed")
    if not uuid_equal:
        mismatch.append("uuid_mismatch")
    if not privacy_equal:
        mismatch.append("privacy_mismatch")
    return {
        "schemaVersion": 1,
        "phase": "database_handoff",
        "sameDataContainer": same_container,
        "uuidEqual": uuid_equal,
        "privacyEqual": privacy_equal,
        "onlinePassed": bool(online.get("passed")),
        "offlinePassed": bool(offline.get("passed")),
        "mismatches": mismatch,
        "passed": not mismatch,
    }


def validate_online_markers(log_text):
    observed = set(re.findall(r"SYNC_E2E_CHECK ([a-z_]+)", log_text or ""))
    return {
        "checks": {name: name in observed for name in ONLINE_CHECK_MARKERS},
        "passed": all(name in observed for name in ONLINE_CHECK_MARKERS),
    }


def _find_xctest_target(data):
    targets = []
    if "TestConfigurations" in data:
        for config_index, config in enumerate(data["TestConfigurations"]):
            for target_index, target in enumerate(config.get("TestTargets", [])):
                if target.get("BlueprintName") == "VdvoemUITests":
                    targets.append((f":TestConfigurations:{config_index}:TestTargets:{target_index}", target))
    else:
        target = data.get("VdvoemUITests")
        if isinstance(target, dict):
            targets.append((":VdvoemUITests", target))
    require(len(targets) == 1, "xctestrun_target_unavailable")
    return targets[0]


def _plist_node(data, prefix):
    node = data
    for component in prefix.strip(":").split(":"):
        node = node[int(component)] if isinstance(node, list) else node[component]
    return node


def _plistbuddy(configured, command):
    result = subprocess.run(
        ["/usr/libexec/PlistBuddy", "-c", command, str(configured)],
        check=False,
        capture_output=True,
    )
    return result.returncode == 0


def configure_xctestrun(products, destination, mode, backend, invite, marker):
    products = pathlib.Path(products)
    candidates = [
        path
        for path in products.glob("Vdvoem*.xctestrun")
        if not path.name.startswith("VdvoemSyncE2E-")
    ]
    require(len(candidates) == 1, "xctestrun_source_unavailable")
    destination = pathlib.Path(destination)
    configured = products / (
        "VdvoemSyncE2E-" + mode + "-" + str(os.getpid()) + ".xctestrun"
    )
    shutil.copyfile(candidates[0], configured)
    with configured.open("rb") as handle:
        data = plistlib.load(handle)
    prefix, target = _find_xctest_target(data)
    env_path = prefix + ":EnvironmentVariables"
    if "EnvironmentVariables" not in target:
        require(_plistbuddy(configured, "Add " + env_path + " dict"), "xctestrun_configuration_failed")
    values = {"SYNC_E2E_ENABLED": "1", "SYNC_E2E_MARKER": marker}
    if mode == "online":
        values.update(
            {
                "SYNC_E2E_BACKEND_URL": backend,
                "SYNC_E2E_INVITE_CODE": invite,
            }
        )
    else:
        validate_base_url(backend)
        values.update(
            {
                "SYNC_E2E_BACKEND_URL": backend,
                "SYNC_E2E_OFFLINE_CONFIRMED": "1",
            }
        )
    existing = target.get("EnvironmentVariables", {})
    for key, value in values.items():
        path = env_path + ":" + key
        command = "Set " if key in existing else "Add "
        command += path + " string " + value
        require(_plistbuddy(configured, command), "xctestrun_configuration_failed")
    if mode == "offline":
        # The offline XCTest needs the same URL to assert persisted configuration,
        # but must not receive the invite or any newly-created credentials.
        for key in ("SYNC_E2E_INVITE_CODE",):
            _plistbuddy(configured, "Delete " + env_path + ":" + key)
    with configured.open("rb") as handle:
        verified = plistlib.load(handle)
    _, verified_target = _find_xctest_target(verified)
    environment = verified_target.get("EnvironmentVariables", {})
    for key, value in values.items():
        require(environment.get(key) == value, "xctestrun_configuration_failed")
    if mode == "offline":
        require(
            environment.get("SYNC_E2E_BACKEND_URL") == backend
            and "SYNC_E2E_INVITE_CODE" not in environment,
            "offline_xctestrun_contains_credentials",
        )
    destination.write_text(str(configured) + "\n", encoding="utf-8")


def copy_allowed_screens(private, output):
    """Export attachments from both result bundles, but publish only four names."""
    private = pathlib.Path(private)
    output = pathlib.Path(output)
    copied = set()
    for result_name in ("exchange.xcresult", "offline.xcresult"):
        result = private / result_name
        if not result.is_dir():
            continue
        attachments = private / (result_name + ".attachments")
        subprocess.run(
            [
                "xcrun",
                "xcresulttool",
                "export",
                "attachments",
                "--path",
                str(result),
                "--output-path",
                str(attachments),
            ],
            check=False,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
            timeout=60,
        )
        manifest = attachments / "manifest.json"
        if not manifest.is_file():
            continue
        try:
            node = json.loads(manifest.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            continue

        def walk(value):
            if isinstance(value, list):
                for item in value:
                    walk(item)
            elif isinstance(value, dict):
                name = str(value.get("suggestedHumanReadableName", value.get("name", "")))
                screen = next((item for item in ALLOWED_SCREEN_NAMES if item in name), None)
                filename = value.get("exportedFileName", "")
                if screen and filename:
                    source = (attachments / filename).resolve()
                    root = attachments.resolve()
                    if (
                        str(source).startswith(str(root) + os.sep)
                        and source.suffix.lower() in (".png", ".jpg", ".jpeg")
                        and source.is_file()
                        and screen not in copied
                    ):
                        destination = output / (screen + source.suffix.lower())
                        shutil.copyfile(source, destination)
                        copied.add(screen)
                for child in value.values():
                    if isinstance(child, (dict, list)):
                        walk(child)

        walk(node)
    return sorted(copied)


def _api_json(url, token):
    request = urllib.request.Request(
        url,
        headers={
            "Accept": "application/vnd.github+json",
            "Authorization": "Bearer " + token,
            "X-GitHub-Api-Version": "2022-11-28",
            "User-Agent": "vdvoem-ios-sync-e2e",
        },
    )
    try:
        with urllib.request.urlopen(request, timeout=20) as response:
            return json.loads(response.read().decode("utf-8"))
    except (OSError, ValueError, urllib.error.HTTPError):
        raise HandoffError("backend_api_unavailable")


def classify_backend_run(run, expected_attempt):
    """Return a terminal decision; unknown/missing states are never offline evidence."""
    if not isinstance(run, dict):
        return "unknown"
    if str(run.get("run_attempt", "")) != str(expected_attempt):
        return "unknown"
    if run.get("status") != "completed":
        return "waiting"
    if run.get("conclusion") == "cancelled":
        return "cancelled"
    if run.get("conclusion") in {"success", "failure", "timed_out", "action_required", "skipped"}:
        return "expired_or_failed"
    return "unknown"


def _workflow_run(api_root, run_id, attempt, token):
    runs_url = api_root + "/repos/" + WORKFLOW_REPO + "/actions/workflows/backend-e2e.yml/runs?event=workflow_dispatch&per_page=100&page="
    matches = []
    for page in range(1, 101):
        runs = _api_json(runs_url + str(page), token)
        page_runs = runs.get("workflow_runs", [])
        matches.extend(run for run in page_runs if str(run.get("id")) == str(run_id))
        if len(matches) > 1 or len(page_runs) < 100:
            break
    require(len(matches) == 1, "backend_run_not_in_expected_workflow")
    run = _api_json(api_root + "/repos/" + WORKFLOW_REPO + "/actions/runs/" + str(run_id), token)
    require(str(run.get("run_attempt", "")) == str(attempt), "backend_run_attempt_mismatch")
    require(str(run.get("id", "")) == str(run_id), "backend_run_id_mismatch")
    require(run.get("event") == "workflow_dispatch", "backend_run_event_mismatch")
    require(
        re.fullmatch(
            re.escape(WORKFLOW_PATH) + r"(?:@refs/(?:heads|tags)/[A-Za-z0-9._/-]+)?",
            str(run.get("path", "")),
        ) is not None,
        "backend_run_workflow_mismatch",
    )
    require(run.get("head_repository", {}).get("full_name") == WORKFLOW_REPO,
            "backend_run_repository_mismatch")
    return run


def _verify_endpoint_artifact(api_root, run_id, attempt, expected_url, token):
    run = _workflow_run(api_root, run_id, attempt, token)
    artifacts = _api_json(
        api_root + "/repos/" + WORKFLOW_REPO + "/actions/runs/" + str(run_id) + "/artifacts?per_page=100",
        token,
    )
    expected_name = "backend-e2e-endpoint-" + str(run_id) + "-" + str(attempt)
    matches = [artifact for artifact in artifacts.get("artifacts", []) if artifact.get("name") == expected_name]
    require(len(matches) == 1 and not matches[0].get("expired"), "backend_endpoint_artifact_missing")
    require(str(matches[0].get("workflow_run", {}).get("id", "")) == str(run_id),
            "backend_endpoint_artifact_run_mismatch")
    require(matches[0].get("workflow_run", {}).get("head_sha") == run.get("head_sha"),
            "backend_endpoint_artifact_commit_mismatch")
    artifact_url = matches[0].get("archive_download_url")
    require(isinstance(artifact_url, str), "backend_endpoint_artifact_missing")
    request = urllib.request.Request(
        artifact_url,
        headers={
            "Accept": "application/vnd.github+json",
            "Authorization": "Bearer " + token,
            "User-Agent": "vdvoem-ios-sync-e2e",
        },
    )
    try:
        with urllib.request.urlopen(request, timeout=30) as response:
            payload = response.read()
    except (OSError, urllib.error.HTTPError):
        raise HandoffError("backend_endpoint_artifact_unavailable")
    try:
        with zipfile.ZipFile(__import__("io").BytesIO(payload)) as archive:
            names = archive.namelist()
            require(names == ["endpoint.json"] or set(names) == {"endpoint.json"}, "backend_endpoint_artifact_invalid")
            endpoint = json.loads(archive.read("endpoint.json").decode("utf-8"))
    except (OSError, ValueError, zipfile.BadZipFile, KeyError):
        raise HandoffError("backend_endpoint_artifact_invalid")
    require(endpoint.get("baseUrl") == expected_url, "backend_endpoint_mismatch")
    require(str(endpoint.get("runId")) == str(run_id), "backend_endpoint_run_mismatch")
    require(str(endpoint.get("runAttempt")) == str(attempt), "backend_endpoint_attempt_mismatch")
    require(endpoint.get("commit") == run.get("head_sha"), "backend_endpoint_commit_mismatch")
    return {
        "verified": True,
        "backendCommit": run.get("head_sha"),
        "backendUrlSha256": sha256_text(expected_url),
    }


def _health_available(url):
    request = urllib.request.Request(url + "/health", headers={"User-Agent": "vdvoem-ios-sync-e2e"})
    try:
        with urllib.request.urlopen(request, timeout=8) as response:
            return 200 <= response.status < 300
    except urllib.error.HTTPError:
        # Any HTTP response proves transport is still reachable, even if its
        # status is an error. Only connection/transport failures count offline.
        return True
    except OSError:
        return False


def wait_for_backend_stop(
    backend_url,
    run_id,
    attempt,
    token,
    output,
    api_root="https://api.github.com",
    deadline_seconds=1800,
    health_deadline_seconds=180,
):
    validate_base_url(backend_url)
    require(re.fullmatch(r"[1-9][0-9]*", str(run_id or "")) is not None, "backend_run_id_required")
    require(re.fullmatch(r"[1-9][0-9]*", str(attempt or "")) is not None, "backend_run_attempt_required")
    require(token, "backend_api_token_required")
    deadline = time.monotonic() + int(deadline_seconds)
    while True:
        run = _workflow_run(api_root, run_id, attempt, token)
        decision = classify_backend_run(run, attempt)
        if decision == "cancelled":
            break
        if decision in {"expired_or_failed", "unknown"}:
            raise HandoffError("backend_stop_not_confirmed")
        if time.monotonic() >= deadline:
            raise HandoffError("backend_stop_wait_timeout")
        time.sleep(10)
    endpoint = _verify_endpoint_artifact(api_root, run_id, attempt, backend_url, token)
    health_deadline = time.monotonic() + int(health_deadline_seconds)
    consecutive = 0
    while time.monotonic() < health_deadline:
        if _health_available(backend_url):
            consecutive = 0
        else:
            consecutive += 1
            if consecutive >= 3:
                report = {
                    "schemaVersion": 1,
                    "phase": "backend_stopped",
                    "backendRunId": str(run_id),
                    "backendRunAttempt": str(attempt),
                    "conclusion": "cancelled",
                    "backendUrlSha256": endpoint["backendUrlSha256"],
                    "endpointArtifactVerified": endpoint["verified"],
                    "healthUnavailableConsecutive": consecutive,
                    "offlineConfirmed": True,
                    "passed": True,
                }
                pathlib.Path(output).write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
                return report
        time.sleep(3)
    raise HandoffError("backend_health_still_available")


def make_online_ready(report_path, markers_path, output_path, ios_run_id, ios_attempt, ios_commit, marker, backend_run_id, backend_attempt, backend_url):
    require(MARKER_RE.fullmatch(marker or "") is not None, "invalid_marker")
    validate_base_url(backend_url)
    report = json.loads(pathlib.Path(report_path).read_text(encoding="utf-8"))
    require(report.get("passed") is True and report.get("phase") == "online", "online_database_failed")
    markers = json.loads(pathlib.Path(markers_path).read_text(encoding="utf-8"))
    require(markers.get("passed") is True, "online_xctest_markers_missing")
    require(set(markers.get("checks", {})) == set(ONLINE_CHECK_MARKERS)
            and all(markers["checks"].values()), "online_xctest_markers_incomplete")
    require(re.fullmatch(r"[1-9][0-9]*", str(ios_run_id or "")) is not None, "ios_run_id_required")
    require(re.fullmatch(r"[1-9][0-9]*", str(ios_attempt or "")) is not None, "ios_run_attempt_required")
    require(re.fullmatch(r"[0-9a-f]{40}", str(ios_commit or "")) is not None, "ios_commit_invalid")
    require(re.fullmatch(r"[1-9][0-9]*", str(backend_run_id or "")) is not None, "backend_run_id_required")
    require(re.fullmatch(r"[1-9][0-9]*", str(backend_attempt or "")) is not None, "backend_run_attempt_required")
    event_ids = report.get("eventIds", {})
    require(event_ids.get("android") and event_ids.get("ios") and report.get("pairId"), "online_ids_missing")
    require(UUID_RE.fullmatch(str(event_ids["android"])) is not None, "invalid_android_event_id")
    require(UUID_RE.fullmatch(str(event_ids["ios"])) is not None, "invalid_ios_event_id")
    require(event_ids["android"] != event_ids["ios"], "duplicate_event_id")
    ready = {
        "schemaVersion": 1,
        "phase": "online_ready",
        "iosRunId": str(ios_run_id),
        "iosRunAttempt": str(ios_attempt),
        "iosCommit": str(ios_commit),
        "marker": marker,
        "backendRunId": str(backend_run_id) if backend_run_id else None,
        "backendRunAttempt": str(backend_attempt) if backend_attempt else None,
        "backendUrlSha256": sha256_text(backend_url),
        "pairId": report["pairId"],
        "androidEventId": event_ids["android"],
        "iosEventId": event_ids["ios"],
        "databaseOnline": {"passed": True},
        "onlineXctest": "passed",
        "onlineMarkers": markers["checks"],
        "passed": True,
    }
    require(
        ready["databaseOnline"] == {"passed": True}
        and ready["onlineXctest"] == "passed",
        "online_checkpoint_incomplete",
    )
    pathlib.Path(output_path).write_text(json.dumps(ready, indent=2) + "\n", encoding="utf-8")


def validate_offline_confirmation(path, run_id, attempt, backend_url):
    validate_base_url(backend_url)
    report = json.loads(pathlib.Path(path).read_text(encoding="utf-8"))
    require(report.get("schemaVersion") == 1 and report.get("phase") == "backend_stopped", "offline_confirmation_invalid")
    require(report.get("offlineConfirmed") is True and report.get("passed") is True, "backend_stop_not_confirmed")
    require(report.get("conclusion") == "cancelled" and report.get("endpointArtifactVerified") is True,
            "backend_stop_provenance_missing")
    require(str(report.get("backendRunId")) == str(run_id)
            and str(report.get("backendRunAttempt")) == str(attempt), "backend_stop_identity_mismatch")
    require(int(report.get("healthUnavailableConsecutive", 0)) >= 3, "backend_health_failures_insufficient")
    require(report.get("backendUrlSha256") == sha256_text(backend_url), "backend_stop_url_mismatch")
    return report


def _load_json(path, default=None):
    try:
        return json.loads(pathlib.Path(path).read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return default


def main(argv=None):
    parser = argparse.ArgumentParser()
    sub = parser.add_subparsers(dest="command", required=True)
    collect = sub.add_parser("collect")
    collect.add_argument("--simulator", required=True)
    collect.add_argument("--marker", required=True)
    collect.add_argument("--phase", required=True, choices=("online", "offline"))
    collect.add_argument("--report", required=True)
    collect.add_argument("--container-file", required=True)
    compare = sub.add_parser("compare")
    compare.add_argument("--online-report", required=True)
    compare.add_argument("--offline-report", required=True)
    compare.add_argument("--online-container", required=True)
    compare.add_argument("--offline-container", required=True)
    compare.add_argument("--output", required=True)
    markers = sub.add_parser("markers")
    markers.add_argument("--log", required=True)
    markers.add_argument("--output", required=True)
    configure = sub.add_parser("configure-xctestrun")
    configure.add_argument("--products", required=True)
    configure.add_argument("--destination", required=True)
    configure.add_argument("--mode", required=True, choices=("online", "offline"))
    configure.add_argument("--backend", default="")
    configure.add_argument("--invite", default="")
    configure.add_argument("--marker", required=True)
    screens = sub.add_parser("screenshots")
    screens.add_argument("--private", required=True)
    screens.add_argument("--output", required=True)
    ready = sub.add_parser("online-ready")
    ready.add_argument("--report", required=True)
    ready.add_argument("--markers", required=True)
    ready.add_argument("--output", required=True)
    ready.add_argument("--ios-run-id", required=True)
    ready.add_argument("--ios-attempt", required=True)
    ready.add_argument("--ios-commit", required=True)
    ready.add_argument("--marker", required=True)
    ready.add_argument("--backend-run-id", default="")
    ready.add_argument("--backend-attempt", default="")
    ready.add_argument("--backend-url", required=True)
    wait = sub.add_parser("wait-backend")
    wait.add_argument("--backend-url", required=True)
    wait.add_argument("--run-id", required=True)
    wait.add_argument("--attempt", required=True)
    wait.add_argument("--output", required=True)
    wait.add_argument("--deadline-seconds", type=int, default=1800)
    wait.add_argument("--health-deadline-seconds", type=int, default=180)
    confirm = sub.add_parser("confirm-offline")
    confirm.add_argument("--report", required=True)
    confirm.add_argument("--run-id", required=True)
    confirm.add_argument("--attempt", required=True)
    confirm.add_argument("--backend-url", required=True)
    args = parser.parse_args(argv)
    try:
        if args.command == "collect":
            collect_from_simulator(args.simulator, args.marker, args.phase, args.report, args.container_file)
        elif args.command == "compare":
            online = _load_json(args.online_report, {})
            offline = _load_json(args.offline_report, {})
            online_container = pathlib.Path(args.online_container).read_text(encoding="utf-8").strip()
            offline_container = pathlib.Path(args.offline_container).read_text(encoding="utf-8").strip()
            result = compare_database_reports(online, offline, online_container, offline_container)
            pathlib.Path(args.output).write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
            require(result["passed"], "database_handoff_failed")
        elif args.command == "markers":
            result = validate_online_markers(pathlib.Path(args.log).read_text(encoding="utf-8", errors="replace"))
            pathlib.Path(args.output).write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
            require(result["passed"], "online_xctest_markers_missing")
        elif args.command == "configure-xctestrun":
            if args.mode == "online":
                validate_base_url(args.backend)
                require(INVITE_RE.fullmatch(args.invite or "") is not None, "invalid_invite")
            configure_xctestrun(args.products, args.destination, args.mode, args.backend, args.invite, args.marker)
        elif args.command == "screenshots":
            print(json.dumps(copy_allowed_screens(args.private, args.output)))
        elif args.command == "online-ready":
            make_online_ready(
                args.report,
                args.markers,
                args.output,
                args.ios_run_id,
                args.ios_attempt,
                args.ios_commit,
                args.marker,
                args.backend_run_id,
                args.backend_attempt,
                args.backend_url,
            )
        elif args.command == "wait-backend":
            wait_for_backend_stop(
                os.environ.get("SYNC_E2E_BACKEND_URL", args.backend_url),
                args.run_id,
                args.attempt,
                os.environ.get("GH_TOKEN", ""),
                args.output,
                deadline_seconds=args.deadline_seconds,
                health_deadline_seconds=args.health_deadline_seconds,
            )
        elif args.command == "confirm-offline":
            validate_offline_confirmation(args.report, args.run_id, args.attempt, args.backend_url)
    except (HandoffError, OSError, sqlite3.Error, subprocess.SubprocessError) as error:
        print(str(error), file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
