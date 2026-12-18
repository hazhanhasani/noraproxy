import unittest

from scripts.nora_physical_release_gate import UNVERIFIED_NOTE, release_notes


class PhysicalReleaseGateTests(unittest.TestCase):
    def test_passed_leaves_notes_unchanged(self):
        self.assertEqual(release_notes("passed", "false", "notes\n"), "notes\n")

    def test_explicit_approval_for_unverified_adds_visible_notice(self):
        notes = release_notes("unverified", "true", "notes\n")
        self.assertEqual(notes, UNVERIFIED_NOTE + "\n\nnotes\n")

    def test_default_does_not_approve_unverified(self):
        for ack in ("", "false", "TRUE"):
            with self.subTest(ack=ack), self.assertRaises(ValueError):
                release_notes("unverified", ack, "notes\n")

    def test_known_failure_never_uses_override(self):
        with self.assertRaises(ValueError):
            release_notes("failed", "true", "notes\n")

    def test_unknown_and_empty_values_are_rejected(self):
        for status in ("", "unknown", "PASS"):
            with self.subTest(status=status), self.assertRaises(ValueError):
                release_notes(status, "true", "notes\n")
        with self.assertRaises(ValueError):
            release_notes("passed", "false", " \n")
