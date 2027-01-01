import importlib.util
import json
from pathlib import Path
import tempfile
import unittest

spec = importlib.util.spec_from_file_location("notices", Path(__file__).resolve().parents[1] / "scripts/nora_xray_notices.py")
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


class NoticesTest(unittest.TestCase):
    def test_locked_module_license_copy_without_private_path(self):
        with tempfile.TemporaryDirectory() as work:
            folder = Path(work)
            first, second = folder / "first", folder / "second"
            first.mkdir(); second.mkdir()
            (first / "LICENSE").write_text("first license")
            (first / "README.md").write_text("not copied")
            (second / "LICENSE").write_text("second license")
            graph = folder / "graph.json"
            graph.write_text(json.dumps({"Main": True}) + "\n" + json.dumps(
                {"Path": "example/a_b", "Version": "v1.0.0", "Dir": str(first)}) + "\n" + json.dumps(
                {"Path": "example/a/b", "Version": "v1.0.0", "Dir": str(second)}))
            out = folder / "out"
            module.notices(graph, out)
            catalog = json.loads((out / "module-licenses.json").read_text())
            self.assertEqual(len(catalog), 2)
            self.assertNotEqual(catalog[0]["license_files"], catalog[1]["license_files"])
            self.assertNotIn(work, json.dumps(catalog))
            self.assertEqual((out / catalog[0]["license_files"][0]).read_text(), "first license")
            self.assertEqual(len(list(out.iterdir())), 3)
            (second / "LICENSE").unlink()
            with self.assertRaisesRegex(ValueError, "License review required"):
                module.notices(graph, out)
