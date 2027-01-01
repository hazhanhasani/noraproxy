import importlib.util
import json
import os
import subprocess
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

    def test_graph_is_json_only_and_lock_failure_remains_visible(self):
        script = Path(__file__).resolve().parents[1] / "scripts/build_nora_xray_exit.sh"
        # Run the real shell graph collection block, substituting only its external tools.
        source = script.read_text().split("# Resolve the precise module source/notice obligations from the locked graph.\n", 1)[1]
        source = source.split('python3 "$root/scripts/nora_xray_notices.py"', 1)[0]
        with tempfile.TemporaryDirectory() as work:
            folder = Path(work)
            bin_dir = folder / "bin"
            bin_dir.mkdir()
            for name, body in {
                "go": """#!/bin/sh
case "$*" in
  'mod download all') echo 'download complete';;
  'mod verify') echo 'all modules verified';;
  'list -m -json all') printf '%s\\n' '{"Main":true}';;
  *) exit 99;;
esac
""",
                "git": """#!/bin/sh
if [ "$NORA_TEST_CHANGED_LOCK" = 1 ]; then
  echo 'go.sum changed'
  exit 1
fi
"""
            }.items():
                command = bin_dir / name
                command.write_text(body)
                command.chmod(0o755)
            arguments = {"PATH": str(bin_dir) + ":" + os.environ["PATH"],
                         "source": work, "tmp": work, "NORA_TEST_CHANGED_LOCK": "0"}
            result = subprocess.run(["bash", "-e", "-c", source], env=arguments,
                                    capture_output=True, text=True)
            self.assertEqual(result.returncode, 0, result.stderr)
            self.assertEqual(json.loads((folder / "modules.json").read_text()), {"Main": True})
            self.assertIn("all modules verified", result.stdout)
            arguments["NORA_TEST_CHANGED_LOCK"] = "1"
            result = subprocess.run(["bash", "-e", "-c", source], env=arguments,
                                    capture_output=True, text=True)
            self.assertNotEqual(result.returncode, 0)
            self.assertIn("go.sum changed", result.stdout)
