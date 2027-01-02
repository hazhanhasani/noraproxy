"""Regression for the emulator's 1080x1920 screen and Android gesture bar."""
import ast
from pathlib import Path
import re
import unittest

SOURCE = Path(__file__).resolve().parents[1] / "scripts/nora_active_exit_emulator_qa.py"

class LocationScrollTest(unittest.TestCase):
    def exercise(self, height):
        tree = ast.parse(SOURCE.read_text())
        node = next(n for n in tree.body if isinstance(n, ast.FunctionDef) and n.name == "choose_named_location")
        app = "app.noraproxy/com.v2ray.ang.ui.mobile.main.MainActivity"
        root = [("", f"[0,60][1080,{height-60}]")]
        screens = iter([root, root+[("Exit-QA-B", "[40,700][1000,900]")]])
        gestures = []
        taps = []
        scope = dict(re=re, screen=lambda: next(screens), exact=lambda _: None,
                     tap=taps.append, adb=lambda *a: gestures.append(a),
                     current_foreground=lambda: app, APP="app.noraproxy",
                     time=type("Clock", (), {"sleep": staticmethod(lambda _: None)}))
        exec(compile(ast.Module(body=[node],type_ignores=[]), str(SOURCE), "exec"), scope)
        scope["choose_named_location"]("Exit-QA-B")
        self.assertEqual(len(gestures), 1)
        self.assertEqual(len(taps), 1)
        _, _, _, x, y, x2, y2, _ = gestures[0]
        self.assertEqual(x,x2)
        self.assertTrue(height*.5 < int(y) < height*.8, "scroll must start inside the app, not the system gesture bar")
        self.assertTrue(height*.15 < int(y2) < height*.5)

    def test_short_actual_emulator_display(self):
        self.exercise(1920)

    def test_tall_requested_emulator_display(self):
        self.exercise(2340)
