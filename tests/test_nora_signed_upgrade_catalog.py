"""Public signed predecessor scope for a new stable APK."""
from pathlib import Path
import tempfile
import unittest

from scripts import nora_signed_upgrade_catalog as catalog
from scripts import nora_paused_release as gate


class SignedUpgradeCatalogTest(unittest.TestCase):
    def test_next_stable_requires_exact_previous_stable_and_beta(self):
        lanes = catalog.predecessor_lanes("0.3.5")
        self.assertEqual([(x.version, x.version_code) for x in lanes], [
            ("0.3.4", 4000254), ("0.3.4", 4000254),
            ("0.3.5-beta.1", 4000255), ("0.3.5-beta.1", 4000255),
        ])
        self.assertEqual([x.filename for x in lanes], [
            "NoraProxy-0.3.4.apk", "NoraLite-0.3.4-x86_64.apk",
            "NoraProxy-0.3.5-beta.1.apk", "NoraLite-0.3.5-beta.1-x86_64.apk",
        ])
        self.assertTrue(all(x.candidate_name("0.3.5").endswith(".apk") for x in lanes))

    def test_theme_release_requires_latest_public_stable_and_beta(self):
        lanes = catalog.predecessor_lanes("0.3.6")
        self.assertEqual([(x.version, x.version_code) for x in lanes], [
            ("0.3.5", 4000256), ("0.3.5", 4000256),
            ("0.3.5-beta.1", 4000255), ("0.3.5-beta.1", 4000255),
        ])
        self.assertEqual(lanes[0].sha256, "d91f80c913728ade4394c740266cc03c178dc2484d289c68385f6edb1ae775df")
        self.assertEqual(lanes[1].sha256, "5b648cadd955139d1babc3b054de20974b1776c1a8fc9aa93d1e2056321cc0cd")
        with self.assertRaises(ValueError):
            catalog.predecessor_lanes("0.4.3")

    def test_visit_release_upgrades_full_and_lite_on_both_public_tracks(self):
        lanes = catalog.predecessor_lanes("0.3.9")
        self.assertEqual([(x.version, x.version_code, x.full) for x in lanes], [
            ("0.3.8", 4000259, True), ("0.3.8", 4000259, False),
            ("0.3.5-beta.1", 4000255, True), ("0.3.5-beta.1", 4000255, False),
        ])
        self.assertEqual(lanes[0].sha256, "f3a91e71b7539d367f39870d69ecf357022fd45bc27f6dda77b0544c5f1985c2")
        self.assertEqual(lanes[1].sha256, "5f41bda9b3ba56353cd20b56e8eab0aab2590fb97bfd51fc27a00f373cf9fe57")
        self.assertEqual(lanes[2:], catalog.predecessor_lanes("0.3.8")[2:])

    def test_promoted_home_release_keeps_signed_stable_and_beta_upgrade_paths(self):
        lanes = catalog.predecessor_lanes("0.3.7")
        self.assertEqual([(x.version, x.version_code) for x in lanes], [
            ("0.3.6", 4000257), ("0.3.6", 4000257),
            ("0.3.5-beta.1", 4000255), ("0.3.5-beta.1", 4000255),
        ])
        self.assertEqual(lanes[0].sha256, "342a3a569e6950a5e2b76649ec2c0d69aaafb3cf193b97b77b795a9d5e899e90")
        self.assertEqual(lanes[1].sha256, "2d5b146745d5d46905ff5f3c04df3e352bdfebb0c1521cdba1d42cfb0e8ba1d2")

    def test_legacy_replay_keeps_old_baseline_and_rejects_noncanonical_target(self):
        self.assertEqual({x.version for x in catalog.predecessor_lanes("0.3.4")}, {"0.3.3"})
        for value in ("0.3.3", "0.3.5-beta.1", "0.03.5", "v0.3.5"):
            with self.assertRaises(ValueError):
                catalog.predecessor_lanes(value)

    def test_publication_proof_binds_predecessors_not_just_output_assets(self):
        with tempfile.TemporaryDirectory() as work:
            folder = Path(work)
            for name in gate.apk_names("0.3.5"):
                (folder / name).write_bytes(name.encode())
            document = gate.create_proof("a" * 40, "1234", "0.3.5", folder)
            self.assertEqual(len(document["signed_predecessors"]), 4)
            self.assertEqual(document["signed_predecessors"][-1]["version_code"], 4000255)
            changed = {**document, "signed_predecessors": document["signed_predecessors"][:-2]}
            with self.assertRaises(ValueError):
                gate.verify_proof(changed, "a" * 40, "1234", "0.3.5", folder)

    def test_beta_requires_exact_stable_and_old_beta_lanes(self):
        lanes = catalog.predecessor_lanes("0.4.0-beta.1")
        self.assertEqual([(x.version, x.version_code, x.full) for x in lanes], [
            ("0.3.9", 4000260, True), ("0.3.9", 4000260, False),
            ("0.3.5-beta.1", 4000255, True), ("0.3.5-beta.1", 4000255, False),
        ])
        self.assertEqual(lanes[0].sha256, "7d1ba6aaf2af140f2b1d2538ac2727a1d2d149b9ae1b132557ed6182a099cc16")
        self.assertEqual(lanes[1].sha256, "40ebdd868d75a143dc789eeb834a564b3e1839c4549faccd222070854ec18f6c")
        with self.assertRaises(ValueError):
            catalog.predecessor_lanes("0.4.0-beta.2")

    def test_040_promotes_exact_published_beta_and_stable(self):
        lanes = catalog.predecessor_lanes("0.4.0")
        self.assertEqual(lanes[:2], catalog.predecessor_lanes("0.4.0-beta.1")[:2])
        self.assertEqual([(x.version, x.version_code, x.full, x.sha256) for x in lanes[2:]], [
            ("0.4.0-beta.1", 4000261, True, "4988e784227020e20dd1185127a4a72058f700148eafbca8250acc65fd617304"),
            ("0.4.0-beta.1", 4000261, False, "32290a81fb230a28e735397d053b8c4caff5e1d5898775f681a31f03d1656eea"),
        ])
        with tempfile.TemporaryDirectory() as work:
            folder = Path(work)
            for name in gate.apk_names("0.4.0"):
                (folder / name).write_bytes(name.encode())
            document = gate.create_proof("a" * 40, "1234", "0.4.0", folder)
            self.assertEqual(document["signed_predecessors"], [x.proof_identity() for x in lanes])
            gate.verify_proof(document, "a" * 40, "1234", "0.4.0", folder)
            document["signed_predecessors"] = document["signed_predecessors"][:2]
            with self.assertRaises(ValueError):
                gate.verify_proof(document, "a" * 40, "1234", "0.4.0", folder)

    def test_042_beta1_uses_exact_published_stable_and_beta(self):
        lanes = catalog.predecessor_lanes("0.4.2-beta.1")
        self.assertEqual([(x.version, x.version_code, x.full, x.sha256) for x in lanes[:2]], [
            ("0.4.1", 4000266, True, "e716932a0db198dc9a2f280360bcc926fafc7ecfbb8b165a9c6d1b46e8dc4439"),
            ("0.4.1", 4000266, False, "068a926a55d63f499e07c73900e3935c91d9a77682302154e766c938ea2c1ed4"),
        ])
        self.assertEqual(lanes[2:], catalog.predecessor_lanes("0.4.1")[2:])
        with tempfile.TemporaryDirectory() as work:
            folder = Path(work)
            for name in gate.apk_names("0.4.2-beta.1"):
                (folder / name).write_bytes(name.encode())
            document = gate.create_proof("a" * 40, "1234", "0.4.2-beta.1", folder)
            gate.verify_proof(document, "a" * 40, "1234", "0.4.2-beta.1", folder)
            document["signed_predecessors"][0] = catalog.predecessor_lanes("0.4.1")[0].proof_identity()
            with self.assertRaises(ValueError):
                gate.verify_proof(document, "a" * 40, "1234", "0.4.2-beta.1", folder)

    def test_042_stable_promotes_exact_verified_public_beta(self):
        lanes = catalog.predecessor_lanes("0.4.2")
        self.assertEqual(lanes[:2], catalog.predecessor_lanes("0.4.2-beta.1")[:2])
        self.assertEqual([(x.version, x.version_code, x.full, x.sha256) for x in lanes[2:]], [
            ("0.4.2-beta.1", 4000267, True, "fa03b9c0ac820fcc1bd0067d7e3115078cfea6e6c927ea0fd6ea2432471e4da6"),
            ("0.4.2-beta.1", 4000267, False, "ed89e66c6020c96a648bfcfb555d1367ed0e4c884e0aeff74dfe04498238b76c"),
        ])
        with tempfile.TemporaryDirectory() as work:
            folder = Path(work)
            for name in gate.apk_names("0.4.2"):
                (folder / name).write_bytes(name.encode())
            document = gate.create_proof("a" * 40, "1234", "0.4.2", folder)
            self.assertEqual(document["signed_predecessors"], [x.proof_identity() for x in lanes])
            gate.verify_proof(document, "a" * 40, "1234", "0.4.2", folder)
            document["signed_predecessors"][2] = catalog.predecessor_lanes("0.4.2-beta.1")[2].proof_identity()
            with self.assertRaises(ValueError):
                gate.verify_proof(document, "a" * 40, "1234", "0.4.2", folder)

    def test_043_beta_requires_exact_public_stable_and_beta_042(self):
        lanes = catalog.predecessor_lanes("0.4.3-beta.1")
        self.assertEqual([(x.version, x.version_code, x.full, x.sha256) for x in lanes], [
            ("0.4.2", 4000268, True, "bef6ba9df5c10503c711155e45df12866ff3686c0a8d0df1eb6bf3133e3b4d94"),
            ("0.4.2", 4000268, False, "8a099b6e4425dd87ad63e04f4ceb9c4f319ab0825b0420ccf5677480ee3f50b4"),
            ("0.4.2-beta.1", 4000267, True, "fa03b9c0ac820fcc1bd0067d7e3115078cfea6e6c927ea0fd6ea2432471e4da6"),
            ("0.4.2-beta.1", 4000267, False, "ed89e66c6020c96a648bfcfb555d1367ed0e4c884e0aeff74dfe04498238b76c"),
        ])

    def test_041_stable_promotes_exact_verified_public_beta3(self):
        lanes = catalog.predecessor_lanes("0.4.1")
        self.assertEqual(lanes[:2], catalog.predecessor_lanes("0.4.1-beta.3")[:2])
        self.assertEqual([(x.version, x.version_code, x.full, x.sha256) for x in lanes[2:]], [
            ("0.4.1-beta.3", 4000265, True, "05f97da92e52a3e62cd90735427adb41587b396565a731be51707e4b62ba96a8"),
            ("0.4.1-beta.3", 4000265, False, "ee266b3fe3b3c76546a6f425dc1ad86c3c5ba161529e59791595cd41b882795b"),
        ])
        with tempfile.TemporaryDirectory() as work:
            folder = Path(work)
            for name in gate.apk_names("0.4.1"):
                (folder / name).write_bytes(name.encode())
            document = gate.create_proof("a" * 40, "1234", "0.4.1", folder)
            gate.verify_proof(document, "a" * 40, "1234", "0.4.1", folder)
            document["signed_predecessors"][2] = catalog.predecessor_lanes("0.4.1-beta.3")[2].proof_identity()
            with self.assertRaises(ValueError):
                gate.verify_proof(document, "a" * 40, "1234", "0.4.1", folder)

    def test_beta3_uses_the_actual_public_beta2_signed_predecessors(self):
        lanes = catalog.predecessor_lanes("0.4.1-beta.3")
        self.assertEqual(lanes[:2], catalog.predecessor_lanes("0.4.1-beta.2")[:2])
        self.assertEqual([(x.version, x.version_code, x.full, x.sha256) for x in lanes[2:]], [
            ("0.4.1-beta.2", 4000264, True, "2fccd55c02ac0007fdf9a6d00812b38ee2217e7c276265d814e0523c981786af"),
            ("0.4.1-beta.2", 4000264, False, "0ac43e3153342ae2f579143e453f25f74f334c4cde3c6f21ad10601e7b9eb6db"),
        ])
        with tempfile.TemporaryDirectory() as work:
            folder = Path(work)
            for name in gate.apk_names("0.4.1-beta.3"):
                (folder / name).write_bytes(name.encode())
            document = gate.create_proof("a" * 40, "1234", "0.4.1-beta.3", folder)
            gate.verify_proof(document, "a" * 40, "1234", "0.4.1-beta.3", folder)
            document["signed_predecessors"][2] = catalog.predecessor_lanes("0.4.1-beta.2")[2].proof_identity()
            with self.assertRaises(ValueError):
                gate.verify_proof(document, "a" * 40, "1234", "0.4.1-beta.3", folder)

    def test_041_beta_requires_current_public_stable_and_beta_lanes(self):
        lanes = catalog.predecessor_lanes("0.4.1-beta.1")
        self.assertEqual([(x.version, x.version_code, x.full, x.sha256) for x in lanes], [
            ("0.4.0", 4000262, True, "51cd5f155bdec3cf673d6a382934ca5f0df14279474a67298889f06fd118500b"),
            ("0.4.0", 4000262, False, "1bd874f1e49107190572b33697ab77ed581e05c64d04e0c8553c7daf5df7f228"),
            ("0.4.0-beta.1", 4000261, True, "4988e784227020e20dd1185127a4a72058f700148eafbca8250acc65fd617304"),
            ("0.4.0-beta.1", 4000261, False, "32290a81fb230a28e735397d053b8c4caff5e1d5898775f681a31f03d1656eea"),
        ])
        with self.assertRaises(ValueError):
            catalog.predecessor_lanes("0.4.3")

    def test_041_beta2_reuses_exact_current_published_stable_and_beta1(self):
        lanes = catalog.predecessor_lanes("0.4.1-beta.2")
        self.assertEqual(lanes[:2], catalog.predecessor_lanes("0.4.1-beta.1")[:2])
        self.assertEqual([(x.version, x.version_code, x.full, x.sha256) for x in lanes[2:]], [
            ("0.4.1-beta.1", 4000263, True, "cb4df73e7b04780b8c0c7337f6e1d938fefdcd5c865691cee280847b8f85d834"),
            ("0.4.1-beta.1", 4000263, False, "58a2bc5ce102c5389ef60ec385351ce21fb0df9590aea8b481dbbf4c2fc2354b"),
        ])
        with tempfile.TemporaryDirectory() as work:
            folder = Path(work)
            for name in gate.apk_names("0.4.1-beta.2"):
                (folder / name).write_bytes(name.encode())
            document = gate.create_proof("a" * 40, "1234", "0.4.1-beta.2", folder)
            self.assertEqual(document["signed_predecessors"], [x.proof_identity() for x in lanes])
            gate.verify_proof(document, "a" * 40, "1234", "0.4.1-beta.2", folder)

    def test_beta_same_run_proof_requires_every_exact_signed_artifact(self):
        version = "0.4.0-beta.1"
        with tempfile.TemporaryDirectory() as work:
            folder = Path(work)
            for name in gate.apk_names(version):
                (folder / name).write_bytes(name.encode())
            document = gate.create_proof("a" * 40, "1234", version, folder)
            self.assertEqual(document["tag"], "v" + version)
            self.assertEqual(len(document["signed_predecessors"]), 4)
            gate.verify_proof(document, "a" * 40, "1234", version, folder)
            with self.assertRaises(ValueError):
                gate.verify_proof(document, "a" * 40, "1234", "0.4.0", folder)
