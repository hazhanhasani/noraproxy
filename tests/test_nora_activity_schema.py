from pathlib import Path
import sqlite3
import unittest

SCHEMA = Path(__file__).resolve().parents[1] / "docs" / "bug-reports-worker" / "activity.sql"


class DailyActivitySchemaTest(unittest.TestCase):
    def setUp(self):
        self.db = sqlite3.connect(":memory:")
        self.addCleanup(self.db.close)
        self.db.executescript(SCHEMA.read_text(encoding="utf-8"))

    def insert(self, day, receipt, minute=10):
        self.db.execute("INSERT INTO activity_ingest VALUES (?, ?, ?)", (day, receipt, minute))

    def test_duplicates_are_free_and_days_are_distinct(self):
        self.insert(10, "a" * 64)
        self.insert(10, "a" * 64)
        self.insert(11, "a" * 64)
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM activity_receipts").fetchone()[0], 2)
        self.assertEqual(self.db.execute("SELECT used FROM activity_quota").fetchone()[0], 2)

    def test_abuse_cap_and_existing_receipt(self):
        for i in range(241):
            self.insert(10, f"{i:064x}")
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM activity_receipts").fetchone()[0], 240)
        self.insert(10, f"{240:064x}", 11)
        self.assertEqual(self.db.execute("SELECT COUNT(*) FROM activity_receipts").fetchone()[0], 241)
