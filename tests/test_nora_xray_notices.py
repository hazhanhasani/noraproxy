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

    def test_nested_third_party_notices_preserved_without_replacing_root(self):
        with tempfile.TemporaryDirectory() as work:
            folder = Path(work)
            source = folder / "module"
            source.mkdir()
            (source / "LICENSE").write_text("root license")
            for name in ("third/one", "third/two"):
                d = source / name
                d.mkdir(parents=True)
                (d / "LICENSE").write_text(name)
            graph = folder / "graph.json"
            graph.write_text(json.dumps({"Path": "example/module", "Version": "v1.0.0", "Dir": str(source)}))
            out = folder / "out"
            module.notices(graph, out)
            catalog = json.loads((out / "module-licenses.json").read_text())
            self.assertCountEqual([(out / name).read_text() for name in catalog[0]["license_files"]],
                                  ["root license", "third/one", "third/two"])
            self.assertEqual(len(set(catalog[0]["license_files"])), 3)
            self.assertNotIn(work, json.dumps(catalog))
            (source / "LICENSE").unlink()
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
  'mod verify') echo 'all modules verified';;
  *) exit 99;;
esac
""",
                "python3": """#!/bin/sh
case "$1" in
  */nora_xray_linked_modules.py) printf '%s\\n' '{"Main":true}' > "$4";;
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
                         "source": work, "tmp": work, "output": work + "/fixture.aar",
                         "root": work, "NORA_TEST_CHANGED_LOCK": "0"}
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

    def test_go_runtime_and_standard_library_vendor_notices_are_preserved(self):
        with tempfile.TemporaryDirectory() as work:
            folder = Path(work)
            goroot = folder / "go"
            goroot.mkdir()
            vendor = goroot / "src/vendor/example.org/one"
            vendor.mkdir(parents=True)
            out = folder / "out"
            (vendor / "LICENSE").write_text("vendor license")
            (vendor / "NOTICE").write_text("vendor notice")
            (goroot / "PATENTS").write_text("runtime patents")
            with self.assertRaises(ValueError):
                module.runtime_notices(goroot, out)
            (goroot / "LICENSE").write_text("runtime license")
            module.runtime_notices(goroot, out)
            self.assertEqual((out / "Go-runtime-LICENSE.txt").read_text(), "runtime license")
            self.assertEqual((out / "Go-runtime-PATENTS.txt").read_text(), "runtime patents")
            vendor_texts = [x.read_text() for x in out.glob("Go-stdlib-vendor-*") if x.is_file()]
            self.assertIn("vendor license", vendor_texts)
            self.assertIn("vendor notice", vendor_texts)
