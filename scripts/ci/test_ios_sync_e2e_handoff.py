#!/usr/bin/env python3
"""Unit tests for the non-network portions of the iOS offline handoff."""

import copy
import pathlib
import json
import sqlite3
import sys
import tempfile
import unittest
import urllib.error
from unittest import mock


sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from ios_sync_e2e_handoff import (  # noqa: E402
    CHECK_NAMES,
    classify_backend_run,
    collect_database_report,
    compare_database_reports,
    _health_available,
    make_online_ready,
    validate_base_url,
    validate_offline_confirmation,
)


MARKER = "Handoff42"


def fixture_database(private_leak=False):
    connection = sqlite3.connect(":memory:")
    connection.executescript(
        """
        CREATE TABLE events (id TEXT, pairId TEXT, title TEXT, deletedAt INTEGER);
        CREATE TABLE diary_entries (id TEXT, pairId TEXT, title TEXT, deletedAt INTEGER);
        CREATE TABLE diary_reminders (id TEXT, pairId TEXT, text TEXT, deletedAt INTEGER, isPrivate INTEGER);
        CREATE TABLE wishes (id TEXT, pairId TEXT, title TEXT, deletedAt INTEGER);
        CREATE TABLE gifts (id TEXT, pairId TEXT, title TEXT, deletedAt INTEGER);
        CREATE TABLE tasks (id TEXT, pairId TEXT, title TEXT, deletedAt INTEGER);
        """
    )
    pair = "pair-uuid-1"
    connection.executemany(
        "INSERT INTO events VALUES (?, ?, ?, ?)",
        [("event-a-uuid", pair, "A-" + MARKER, None), ("event-b-uuid", pair, "B-" + MARKER, None)],
    )
    connection.execute("INSERT INTO diary_entries VALUES (?, ?, ?, ?)", ("diary-uuid", pair, "D-" + MARKER, None))
    connection.execute("INSERT INTO diary_reminders VALUES (?, ?, ?, ?, ?)", ("reminder-uuid", pair, "R-" + MARKER, None, 0))
    if private_leak:
        connection.execute("INSERT INTO diary_reminders VALUES (?, ?, ?, ?, ?)", ("private-uuid", pair, "P-" + MARKER, None, 1))
    connection.execute("INSERT INTO tasks VALUES (?, ?, ?, ?)", ("task-uuid", pair, "T-" + MARKER, 123))
    connection.commit()
    return connection


class HandoffTests(unittest.TestCase):
    def report(self, private_leak=False):
        connection = fixture_database(private_leak)
        # Windows cannot reopen a NamedTemporaryFile while its handle is open.
        # A temporary directory gives SQLite the same isolated disposable file
        # without changing the report or fixture semantics.
        with tempfile.TemporaryDirectory() as directory:
            database_path = pathlib.Path(directory) / "fixture.db"
            backup = sqlite3.connect(str(database_path))
            connection.backup(backup)
            backup.close()
            result = collect_database_report(str(database_path), MARKER, "online")
        connection.close()
        return result

    def test_positive_fixture_passes_and_exposes_only_identity_surface(self):
        result = self.report()
        self.assertTrue(result["passed"])
        self.assertEqual(result["uuid"]["events"], {"android": "event-a-uuid", "ios": "event-b-uuid"})
        self.assertNotIn("Handoff42", str(result["uuid"]))
        self.assertEqual(set(result["checks"]), set(CHECK_NAMES))

    def test_private_fixture_is_a_failure(self):
        result = self.report(private_leak=True)
        self.assertFalse(result["passed"])
        self.assertFalse(result["privacy"]["private_reminder_absent"]["passed"])

    def test_uuid_mismatch_is_not_accepted(self):
        online = self.report()
        offline = copy.deepcopy(online)
        offline["phase"] = "offline"
        offline["uuid"]["events"]["ios"] = "different-uuid"
        result = compare_database_reports(online, offline, "/data/container", "/data/container")
        self.assertFalse(result["passed"])
        self.assertFalse(result["uuidEqual"])

    def test_container_mismatch_is_not_accepted(self):
        result = compare_database_reports(self.report(), self.report(), "/data/one", "/data/two")
        self.assertFalse(result["passed"])
        self.assertFalse(result["sameDataContainer"])

    def test_unknown_and_expired_backend_states_are_not_offline_evidence(self):
        for run in (None, {}, {"status": "completed", "conclusion": "success", "run_attempt": 1},
                    {"status": "completed", "conclusion": "failure", "run_attempt": 1}):
            self.assertNotEqual(classify_backend_run(run, 1), "cancelled")
        self.assertEqual(
            classify_backend_run({"status": "completed", "conclusion": "cancelled", "run_attempt": 1}, 1),
            "cancelled",
        )

    def test_backend_url_allowlist(self):
        validate_base_url("https://abc-123.trycloudflare.com")
        validate_base_url("https://39f214126ddc04.app.lhr.life")
        for url in ("https://evil.example", "https://abc.trycloudflare.com/path", "https://abc.trycloudflare.com:443"):
            with self.assertRaises(Exception):
                validate_base_url(url)

    def test_online_ready_schema_contains_database_and_xctest_gates(self):
        with tempfile.TemporaryDirectory() as directory:
            root = pathlib.Path(directory)
            report_path = root / "database.json"
            marker_path = root / "markers.json"
            output_path = root / "online-ready.json"
            report_path.write_text(
                json.dumps({
                    "passed": True,
                    "phase": "online",
                    "pairId": "pair-uuid",
                    "eventIds": {
                        "android": "aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa",
                        "ios": "bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb",
                    },
                }), encoding="utf-8")
            marker_path.write_text(
                json.dumps({
                    "passed": True,
                    "checks": {name: True for name in (
                        "ios_joined_using_shared_ui",
                        "android_event_received_before_local_create",
                        "ios_event_created_using_shared_ui",
                        "ios_manual_sync_finished_with_no_pending_changes",
                        "ios_pair_connection_visible_after_process_relaunch",
                        "both_events_visible_after_process_relaunch",
                    )},
                }), encoding="utf-8")
            make_online_ready(
                report_path, marker_path, output_path, "123", "2", "a" * 40,
                MARKER, "456", "3", "https://abc.trycloudflare.com")
            ready = json.loads(output_path.read_text(encoding="utf-8"))
            self.assertEqual(ready["databaseOnline"], {"passed": True})
            self.assertEqual(ready["onlineXctest"], "passed")
            self.assertTrue(all(ready["onlineMarkers"].values()))

    def test_online_ready_rejects_missing_marker_evidence(self):
        with tempfile.TemporaryDirectory() as directory:
            root = pathlib.Path(directory)
            report = root / "database.json"
            markers = root / "markers.json"
            report.write_text('{"passed":true,"pairId":"pair","eventIds":{"android":"aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa","ios":"bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb"}}')
            markers.write_text('{"passed":false,"checks":{}}')
            with self.assertRaises(Exception):
                make_online_ready(report, markers, root / "ready.json", "1", "1", "a" * 40,
                                  MARKER, "2", "1", "https://abc.trycloudflare.com")

    def test_offline_confirmation_requires_cancelled_run_and_endpoint_provenance(self):
        import hashlib
        import json

        with tempfile.TemporaryDirectory() as directory:
            path = pathlib.Path(directory) / "stopped.json"
            report = {
                "schemaVersion": 1, "phase": "backend_stopped", "backendRunId": "456",
                "backendRunAttempt": "3", "conclusion": "cancelled", "offlineConfirmed": True,
                "endpointArtifactVerified": True,
                "healthUnavailableConsecutive": 3,
                "backendUrlSha256": hashlib.sha256(b"https://abc.trycloudflare.com").hexdigest(),
                "passed": True,
            }
            path.write_text(json.dumps(report), encoding="utf-8")
            validate_offline_confirmation(path, "456", "3", "https://abc.trycloudflare.com")
            report["endpointArtifactVerified"] = False
            path.write_text(json.dumps(report), encoding="utf-8")
            with self.assertRaises(Exception):
                validate_offline_confirmation(path, "456", "3", "https://abc.trycloudflare.com")

    def test_http_error_is_still_transport_reachable(self):
        with mock.patch("ios_sync_e2e_handoff.urllib.request.urlopen",
                        side_effect=urllib.error.HTTPError(
                            "https://abc.trycloudflare.com/health", 503, "unavailable", {}, None)):
            self.assertTrue(_health_available("https://abc.trycloudflare.com"))


if __name__ == "__main__":
    unittest.main()
