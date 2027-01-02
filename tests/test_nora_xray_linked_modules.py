import importlib.util
import json
from pathlib import Path
import tempfile
import unittest

spec = importlib.util.spec_from_file_location("linked", Path(__file__).resolve().parents[1] / "scripts/nora_xray_linked_modules.py")
try:
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
except FileNotFoundError:
    module = None

S = "h1:" + "A" * 43 + "="
M = "h1:" + "B" * 43 + "="
NAME = "example.org/runtime"
VERSION = "v1.2.3"

def metadata(source, arch="arm64", suffix=""):
    return ("libgojni.so: go1.27.5\n\tpath\tgobind/gobind\n\tmod\tgobind\t(devel)\t\n"
            "\tdep\tgithub.com/2dust/AndroidLibXrayLite\tv0.0.0-00010101000000-000000000000\n"
            f"\t=>\t{source}\t(devel)\t\n\n\tdep\t{NAME}\t{VERSION}\t{S}\n"
            f"{suffix}\tbuild\t-buildmode=c-shared\n\tbuild\tGOOS=android\n\tbuild\tGOARCH={arch}\n")

class LinkedModulesTest(unittest.TestCase):
    def setUp(self):
        self.assertIsNotNone(module, "linked module graph collector required")

    def test_exact_binary_dependencies_exclude_unlinked_graph(self):
        with tempfile.TemporaryDirectory() as work:
            lock = f"{NAME} {VERSION} {S}\n{NAME} {VERSION}/go.mod {M}\nexample.org/unused v1.0.0 {S}\n"
            deps = module.parse_buildinfo(metadata(work), Path(work), "arm64", lock)
            self.assertEqual(deps, {(NAME, VERSION): (S, M)})
            with self.assertRaises(ValueError):
                module.parse_buildinfo(metadata(work, "amd64"), Path(work), "arm64", lock)
            with self.assertRaises(ValueError):
                module.parse_buildinfo(metadata(work, suffix=f"\tdep\texample.org/unknown\tv1.0.0\t{S}\n"), Path(work), "arm64", lock)
            with self.assertRaises(ValueError):
                module.parse_buildinfo(metadata(work, suffix="\t=>\t/other\t(devel)\t\n"), Path(work), "arm64", lock)
            with self.assertRaises(ValueError):
                module.parse_buildinfo(metadata(work).replace(S, M), Path(work), "arm64", lock)

    def test_download_metadata_must_match_both_locked_hashes_and_all_modules(self):
        with tempfile.TemporaryDirectory() as work:
            d = Path(work) / "module"
            d.mkdir()
            expected = {(NAME, VERSION): (S, M)}
            entry = {"Path": NAME, "Version": VERSION, "Sum": S, "GoModSum": M, "Dir": str(d)}
            actual = module.validate_downloads(json.dumps(entry), expected, Path(work))
            self.assertEqual(actual, [entry])
            for bad in [{**entry, "GoModSum": S}, {**entry, "Dir": "/tmp"}, {**entry, "Error": "network failure"}]:
                with self.assertRaises(ValueError):
                    module.validate_downloads(json.dumps(bad), expected, Path(work))
            with self.assertRaises(ValueError):
                module.validate_downloads("", expected, Path(work))
            with self.assertRaises(ValueError):
                module.validate_downloads(json.dumps(entry) + json.dumps(entry), expected, Path(work))
