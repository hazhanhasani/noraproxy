import copy
import json
import unittest
from pathlib import Path
from xml.etree import ElementTree

from preview import render, validate


class IllustrationTests(unittest.TestCase):
    def setUp(self):
        self.root = Path(__file__).resolve().parent
        self.catalog = json.loads((self.root / "scenes.json").read_text(encoding="utf-8"))

    def test_reproducible_atlas_and_roster(self):
        self.assertEqual(len(validate(self.catalog)), 10)
        generated = render(self.catalog)
        self.assertEqual(generated, (self.root / "atlas.svg").read_text(encoding="utf-8"))
        svg = ElementTree.fromstring(generated)
        self.assertEqual(len(svg.findall("{*}g")), 13)
        allowed = {"svg", "rect", "title", "desc", "defs", "clipPath", "g", "text", "path", "circle", "ellipse"}
        for element in svg.iter():
            self.assertIn(element.tag.split("}")[-1], allowed)
            for key, value in element.attrib.items():
                self.assertNotIn("href", key)
                if "url(" in value:
                    self.assertEqual(value, "url(#tile-clip)")

    def test_rejects_out_of_bounds_unclosed_or_unsupported_paths(self):
        invalid = [
            "M 0 0 L 321 0 Z",
            "M 0 0 L 0 181 Z",
            "M 0 0 L 1 1",
            "L 1 0 Z",
            'M 0 0 Z " /><script>',
            "M 0 0 A 4 4 0 1 1 10 10 Z",
        ]
        for path in invalid:
            with self.subTest(path=path):
                candidate = copy.deepcopy(self.catalog)
                candidate["scenes"]["nora"]["layers"][0]["d"] = path
                with self.assertRaises(ValueError):
                    validate(candidate)

    def test_fixed_layer_order_and_no_unknown_fields(self):
        bad = copy.deepcopy(self.catalog)
        bad["scenes"]["nora"]["layers"].reverse()
        with self.assertRaises(ValueError):
            validate(bad)
        bad = copy.deepcopy(self.catalog)
        bad["scenes"]["nora"]["layers"][0]["href"] = "https://example.com"
        with self.assertRaises(ValueError):
            validate(bad)


if __name__ == "__main__":
    unittest.main()
