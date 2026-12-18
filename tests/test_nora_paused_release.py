import json
from pathlib import Path
import tempfile
import unittest

from scripts import nora_paused_release as gate


class PausedReleaseTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.directory = Path(self.temp.name)
        self.version = "0.3.2"
        self.sha = "a" * 40
        self.run = "1234"
        for name in gate.apk_names(self.version):
            (self.directory / name).write_bytes(name.encode())
        self.document = gate.create_proof(self.sha, self.run, self.version, self.directory)

    def verify(self, **kw):
        return gate.verify_proof(kw.get("proof", self.document), kw.get("sha", self.sha),
                                 kw.get("run", self.run), kw.get("version", self.version), self.directory)

    def test_complete_proof_is_bound_to_commit_run_version_and_every_apk(self):
        self.verify()
        for arg in ({"sha": "b" * 40}, {"run": "1235"}, {"version": "0.3.3"}):
            with self.assertRaises(ValueError):
                self.verify(**arg)
        target = self.directory / gate.apk_names(self.version)[-1]
        target.write_bytes(b"changed")
        with self.assertRaises(ValueError):
            self.verify()

    def test_no_proof_with_extra_assets_missing_checks_or_duplicate_json_keys(self):
        for field in ("checks", "base", "apks", "schema"):
            with self.assertRaises(ValueError):
                self.verify(proof={**self.document, field: []})
        proof_file = self.directory / "duplicate-proof.json"
        proof_file.write_text('{"schema":1,"schema":1}')
        with self.assertRaises(ValueError):
            gate.read_proof(proof_file)
        (self.directory / "unexpected.apk").write_bytes(b"extra")
        with self.assertRaises(ValueError):
            self.verify()

    def test_only_paused_scope_has_waiver_and_public_notes_stay_neutral(self):
        notes = "تجربهٔ به‌روزرسانی و مسیر دریافت برنامه بهتر شد."
        self.assertEqual(notes, gate.paused_notes(True, "not_applicable_paused", False, notes))
        for args in ((True, "passed", False), (True, "failed", False),
                     (True, "unverified", True), (False, "not_applicable_paused", False),
                     (True, "not_applicable_paused", True)):
            with self.assertRaises(ValueError):
                gate.paused_notes(*args, notes)
        for forbidden in ("OpenVPN", ".OVPN", "اوپن‌وی‌پی‌ان"):
            with self.assertRaises(ValueError):
                gate.paused_notes(True, "not_applicable_paused", False, notes + forbidden)
        self.assertTrue(gate.source_paused('    OPENVPN("OpenVPN", "ovpn", available = false),\n'))
        self.assertFalse(gate.source_paused('// OPENVPN("OpenVPN", "ovpn", available = false),\n'))

if __name__ == "__main__":
    unittest.main()
