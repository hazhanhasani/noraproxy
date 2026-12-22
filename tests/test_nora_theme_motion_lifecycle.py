"""Source contract for Android's foreground ambient motion observer."""
import unittest
from pathlib import Path


class NoraThemeMotionLifecycleTests(unittest.TestCase):
    def test_motion_preference_updates_independently_of_clock_while_visible(self):
        source = (Path(__file__).resolve().parents[1] /
                  "native-vpn/NoraDynamicThemeAndroid.kt").read_text()
        self.assertIn("remember(visible, lowRam) { mutableStateOf(false) }", source)
        observer = source.split("DisposableEffect(context, visible, lowRam)", 1)[1]
        observer = observer.split("LaunchedEffect(visible)", 1)[0]
        self.assertIn("if (!visible || lowRam)", observer)
        self.assertIn("ContentObserver(Handler(Looper.getMainLooper()))", observer)
        self.assertIn("onChange(selfChange: Boolean) = syncMotionPreference()", observer)
        self.assertIn("Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE)", observer)
        self.assertIn("scale.isFinite() && scale > 0f", observer)
        self.assertIn("if (observing) syncMotionPreference()", observer)
        self.assertIn("onDispose { if (observing) resolver.unregisterContentObserver(observer) }", observer)
        self.assertEqual(source.count("Settings.Global.getFloat("), 1)
        self.assertIn("visible && allowMotion && !powerSave", source)
