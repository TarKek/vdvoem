#!/usr/bin/env python3
"""Focused tests for the disposable localhost.run endpoint contract."""

import json
import subprocess
import sys
import tempfile
import unittest
from pathlib import Path

from localhost_run_endpoint import REGISTRATION, RegistrationError, registered_endpoint


def registration(address="39f214126ddc04.app.lhr.life", **extra):
    return json.dumps({"type": REGISTRATION, "data": {"address": address, **extra}}) + "\n"


class LocalhostRunEndpointTests(unittest.TestCase):
    def run_parser(self, log, *arguments):
        directory = Path(__file__).resolve().parent
        with tempfile.TemporaryDirectory(prefix="localhost-run-test-", dir=directory) as scratch:
            log_path = Path(scratch) / "tunnel.log"
            log_path.write_text(log, encoding="utf-8")
            return subprocess.run(
                [sys.executable, "-B", str(directory / "localhost_run_endpoint.py"), str(log_path),
                 *arguments],
                capture_output=True,
                text=True,
                timeout=10,
                check=False,
            )

    def test_registration_produces_https_url(self):
        log = registration(client_address="192.0.2.123", ignored="https://evil.example")
        self.assertEqual(registered_endpoint(log), "https://39f214126ddc04.app.lhr.life")

    def test_generated_host_allowlist_rejects_malicious_addresses(self):
        for address in (
            "https://39f214126ddc04.app.lhr.life",
            "39f214126ddc04.app.lhr.life.evil.example",
            "39f214126ddc04.app.lhr.life@evil.example",
            "39f214126ddc04.app.lhr.life:443",
            "39f214126ddc04.app.lhr.life/path",
            "39f214126ddc04.app.lhr.life?query",
            "39f214126ddc04.app.lhr.life#fragment",
            "39f214126ddc04.app.lhr.life\n",
            "39F214126DDC04.app.lhr.life",
            "39f214126ddc04.app.lhr.life.",
            "my-custom-domain.app.lhr.life",
            "app.lhr.life",
            "39f214126ddc04.localhost.run",
            "127.0.0.1",
            "localhost",
            "",
            None,
            123,
            {"address": "39f214126ddc04.app.lhr.life"},
        ):
            with self.subTest(address=address), self.assertRaises(RegistrationError):
                registered_endpoint(registration(address))

    def test_notices_and_non_registration_urls_are_ignored(self):
        log = "https://notice.app.lhr.life\n" + json.dumps({
            "type": "run.localhost.notice",
            "data": {"address": "notice.app.lhr.life", "message": registration()},
        }) + '\n["https://notice.app.lhr.life"]\nnull\n'
        self.assertIsNone(registered_endpoint(log))
        self.assertEqual(
            registered_endpoint(log + registration()), "https://39f214126ddc04.app.lhr.life"
        )

    def test_registration_requires_data_address(self):
        for event in (
            {"type": REGISTRATION, "address": "39f214126ddc04.app.lhr.life"},
            {"type": REGISTRATION, "data": {}},
            {"type": REGISTRATION, "data": "39f214126ddc04.app.lhr.life"},
        ):
            with self.subTest(event=event), self.assertRaises(RegistrationError):
                registered_endpoint(json.dumps(event))

    def test_partial_json_waits_for_the_next_poll(self):
        log = registration()
        self.assertIsNone(registered_endpoint(log[:-3]))
        self.assertEqual(registered_endpoint(log), "https://39f214126ddc04.app.lhr.life")

    def test_repeated_registration_with_the_same_address_is_allowed(self):
        self.assertEqual(
            registered_endpoint(registration() * 2, "https://39f214126ddc04.app.lhr.life"),
            "https://39f214126ddc04.app.lhr.life",
        )

    def test_rotation_before_readiness_fails(self):
        with self.assertRaisesRegex(RegistrationError, "address rotated"):
            registered_endpoint(registration() + registration("newdomain.app.lhr.life"))

    def test_rotation_during_lifetime_fails_against_initial_url(self):
        with self.assertRaisesRegex(RegistrationError, "address rotated"):
            registered_endpoint(
                registration("newdomain.app.lhr.life"), "https://39f214126ddc04.app.lhr.life"
            )

    def test_missing_initial_registration_fails_during_lifetime(self):
        with self.assertRaisesRegex(RegistrationError, "registration is missing"):
            registered_endpoint("notice\n", "https://39f214126ddc04.app.lhr.life")

    def test_rejection_does_not_expose_raw_event(self):
        with self.assertRaises(RegistrationError) as caught:
            registered_endpoint(registration("192.0.2.123", client_address="192.0.2.123"))
        self.assertNotIn("192.0.2.123", str(caught.exception))

    def test_command_line_outputs_only_the_https_endpoint(self):
        result = self.run_parser(registration(client_address="192.0.2.123"))
        self.assertEqual(result.returncode, 0)
        self.assertEqual(result.stdout, "https://39f214126ddc04.app.lhr.life\n")
        self.assertEqual(result.stderr, "")

    def test_command_line_waits_without_an_endpoint_for_a_notice(self):
        result = self.run_parser(json.dumps({
            "type": "run.localhost.notice", "data": {"address": "notice.app.lhr.life"}
        }))
        self.assertEqual(result.returncode, 0)
        self.assertEqual(result.stdout, "")
        self.assertEqual(result.stderr, "")

    def test_command_line_rotation_fails_without_raw_diagnostics(self):
        result = self.run_parser(
            registration("newdomain.app.lhr.life", client_address="192.0.2.123"),
            "--expected-url", "https://39f214126ddc04.app.lhr.life",
        )
        self.assertEqual(result.returncode, 1)
        self.assertEqual(result.stdout, "")
        self.assertEqual(result.stderr, "Backend E2E: localhost.run tunnel address rotated.\n")


if __name__ == "__main__":
    unittest.main()
