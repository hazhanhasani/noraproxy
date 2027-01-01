import unittest
from xml.etree import ElementTree

from scripts.nora_catalog_ui import import_button


class CatalogActions(unittest.TestCase):
    def test_import_only_after_compose_enables_the_parent_button(self):
        tree = ElementTree.fromstring('''<hierarchy>
          <node package="other" enabled="true" clickable="true" text="وارد کردن" bounds="system"/>
          <node package="app" class="android.widget.EditText" clickable="true" text="وارد کردن" bounds="field"/>
          <node package="app" enabled="false" clickable="true" bounds="[25,40][75,90]">
            <node package="app" enabled="true" text="وارد کردن"/>
          </node>
        </hierarchy>''')
        self.assertIsNone(import_button(tree, "app"))
        tree[2].set("enabled", "true")
        self.assertEqual("[25,40][75,90]", import_button(tree, "app"))

    def test_merged_button_must_have_the_ready_label(self):
        tree = ElementTree.fromstring('<node package="app" enabled="true" clickable="true" bounds="button"/>')
        tree.set("text", "در حال آماده‌سازی…")
        self.assertIsNone(import_button(tree, "app"))
        tree.set("text", "وارد کردن")
        self.assertEqual("button", import_button(tree, "app"))

    def test_exact_profiles_are_selected_directly_in_offline_smoke(self):
        from pathlib import Path
        path = Path(__file__).resolve().parents[1] / 'scripts/nora_ui_smoke.py'
        smoke = path.read_text().split('def manual_route_check():', 1)[1]
        self.assertIn('find("۲ لوکیشن")', smoke)
        self.assertNotIn('find("همهٔ سرورها", tap=True)', smoke)
        self.assertIn('find("Germany-Beta", tap=True)', smoke)

    def test_background_regression_checks_visible_cache_without_reselecting_active_tab(self):
        from pathlib import Path
        path = Path(__file__).resolve().parents[1] / 'native-vpn/androidTest/NoraRefreshFixtureTest.kt'
        source = path.read_text()
        returning = source.split('private fun verifyBackgroundReturn', 1)[1].split('private fun modelEvidence', 1)[0]
        self.assertIn('hasCachedLocations(visibleNodes())', returning)
        after_return = source.split('repeat(2) { verifyBackgroundReturn(port, 1 to 1) }', 1)[1].split('searchLocation("Local-155")', 1)[0]
        self.assertNotIn('clickVisible("لوکیشن‌ها")', after_return)

    def test_navigation_timeout_reports_real_window_and_controls(self):
        from pathlib import Path
        source = (Path(__file__).resolve().parents[1] / 'native-vpn/androidTest/NoraRefreshFixtureTest.kt').read_text()
        action = source.split('private fun clickVisible', 1)[1].split('private fun fixtureState', 1)[0]
        self.assertIn('rootInActiveWindow', action)
        self.assertIn('visibleNodes()', action)
        self.assertIn('catch (failure: AssertionError)', action)
        self.assertIn('throw AssertionError', action)
        self.assertIn('window=', action)
        self.assertIn('clickable=', action)

    def test_navigation_requeries_the_platform_cache_before_clicking(self):
        from pathlib import Path
        source = (Path(__file__).resolve().parents[1] / 'native-vpn/androidTest/NoraRefreshFixtureTest.kt').read_text()
        action = source.split('private fun clickVisible', 1)[1].split('private fun fixtureState', 1)[0]
        self.assertIn('uiAutomation.clearCache()', action)
        self.assertIn('rows = visibleNodes()', action)
        self.assertIn('node = control(rows, title)', action)
        self.assertIn('click(node, title)', action)
        self.assertNotIn('injectInputEvent', action)
