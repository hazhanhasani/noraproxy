import io
import json
import re
import sqlite3
import tempfile
import unittest
from datetime import datetime, timedelta, timezone
from pathlib import Path

from tools.nora_report_receiver import CODES, Receiver, PATH


class ReportReceiverTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.now = datetime(2026, 12, 3, 10, tzinfo=timezone.utc)
        self.db = Path(self.tmp.name) / "reports.sqlite"
        self.app = Receiver(self.db, lambda: self.now, batch_budget=1)
        self.report = {"schema": 1, "batch": "a" * 32, "app_version": "0.2.31",
                       "android_api": 34, "events": {"process_crash": 2}}

    def call(self, body=None, raw=None, **overrides):
        raw = raw if raw is not None else json.dumps(self.report if body is None else body).encode()
        env = dict(PATH_INFO=PATH, REQUEST_METHOD="POST", CONTENT_TYPE="application/json",
                   CONTENT_LENGTH=str(len(raw)), REMOTE_ADDR="203.0.113.123",
                   HTTP_X_FORWARDED_FOR="203.0.113.234")
        env["wsgi.input"] = io.BytesIO(raw)
        env.update(overrides)
        status = []
        self.assertEqual(self.app(env, lambda first, headers: status.append(first)), [b""])
        return int(status[0].split()[0])

    def test_android_policy_uses_the_same_closed_codes_and_path(self):
        kotlin = (Path(__file__).resolve().parents[1] / "native-vpn/NoraBugReportPolicy.kt").read_text()
        self.assertEqual(CODES, set(re.findall(r'^[ ]{4}[A-Za-z]+\("([a-z_]+)"\)', kotlin, re.M)))
        self.assertIn(f'const val PATH = "{PATH}"', kotlin)

    def test_exact_schema_deduplicates_and_only_keeps_aggregates(self):
        self.assertEqual(self.call(), 202)
        self.assertEqual(self.call(), 202)
        self.assertEqual(self.app.summary(), [("2026-12-03", "0.2.31", 34, "process_crash", 2)])
        with sqlite3.connect(self.db) as db:
            dump = "\n".join(db.iterdump())
        self.assertNotIn("203.0.113.", dump)
        self.now += timedelta(days=31)
        self.assertEqual(self.app.summary(), [])
        with sqlite3.connect(self.db) as db:
            self.assertEqual(db.execute("SELECT COUNT(*) FROM batches").fetchone()[0], 0)

    def test_rejects_sensitive_unknown_and_malformed_inputs(self):
        for bad in (
            {"config": "fixture secret"}, {"url": "https://example.invalid"}, {"device_id": "id"},
            {"schema": True}, {"android_api": True}, {"events": {"process_crash": True}},
            {"events": {"raw_log": 1}}, {"events": {"process_crash": 9}}, {"app_version": "0.2.31\n"},
        ):
            with self.subTest(bad=bad):
                self.assertEqual(self.call({**self.report, **bad}), 400)
        self.assertEqual(self.call(raw=b'{"schema": 1, "schema": 1}'), 400)
        self.assertEqual(self.call(raw=b"x" * 2049), 413)
        self.assertEqual(self.call(REQUEST_METHOD="GET"), 405)
        self.assertEqual(self.call(QUERY_STRING="x=1"), 404)
        self.assertEqual(self.app.summary(), [])

    def test_new_health_diagnostics_are_accepted_as_aggregate_counts(self):
        report = {**self.report, "batch": "c" * 32, "events": {
            "active_route_probe_failed": 1,
            "underlying_network_lost": 2,
            "auto_recovery_failed": 1,
        }}
        self.assertEqual(self.call(report), 202)
        self.assertEqual(
            {row[3]: row[4] for row in self.app.summary()},
            {"active_route_probe_failed": 1, "underlying_network_lost": 2, "auto_recovery_failed": 1}
        )

    def test_rate_limit_does_not_double_count_pending_batches(self):
        self.assertEqual(self.call(), 202)
        later = {**self.report, "batch": "b" * 32}
        self.assertEqual(self.call(later), 429)
        self.now += timedelta(minutes=1)
        self.assertEqual(self.call(later), 202)
        self.assertEqual(self.app.summary()[0][-1], 4)
