"""Synthetic accessibility-tree checks; actual device actions run on hosted QA."""
import unittest
from unittest.mock import patch, call
from scripts import nora_signed_mux_ui as mux
from xml.etree import ElementTree as ET
from scripts.nora_signed_mux_ui import field_value, numeric_text, title_matches


class FixtureSemantics(unittest.TestCase):
    def test_old_profile_ready_requires_exact_imported_profile_not_home_cta(self):
        # A VLESS profile can be auto-selected: Home now contains Connect,
        # not Choose location. Verify the actual entry before any force-stop.
        with patch.object(mux, "ui") as ui, patch.object(mux, "tab") as tab, \
                patch.object(mux, "scroll_until") as scroll:
            mux.verify_old_fixture()
            tab.assert_called_once_with("اشتراک")
            self.assertEqual(scroll.call_args_list, [
                call("کانفیگ‌ها", click=True, exact=True),
                call(mux.FIXTURE_NAME, click=True, exact=True),
            ])
            self.assertEqual(ui.return_value.find.call_args_list, [
                call("ویرایش کانفیگ"),
                call("بستن", tap=True),
            ])

    def test_numeric_value_not_substring_or_another_field(self):
        tree = ET.fromstring('''<hierarchy><node package="app.noraproxy">
            <node package="app.noraproxy" class="android.widget.EditText" text="137" bounds="[10,100][300,180]" />
            <node package="app.noraproxy" text="TCP maximum" bounds="[20,100][145,130]" />
            <node package="app.noraproxy" class="android.widget.EditText" text="1370" bounds="[10,200][300,280]" />
            <node package="app.noraproxy" text="UDP maximum" bounds="[20,200][145,230]" />
            <node package="other" class="android.widget.EditText" text="9" bounds="[10,100][300,180]" />
            </node></hierarchy>''')
        self.assertEqual(field_value(tree, "TCP maximum"), "137")
        self.assertEqual(field_value(tree, "UDP maximum"), "1370")
        self.assertIsNone(field_value(tree, "not a field"))

    def test_merged_semantics_and_localized_digits(self):
        tree = ET.fromstring('''<hierarchy>
            <node package="app.noraproxy" class="android.widget.EditText" text="۱۳۷" content-desc="TCP maximum" bounds="[0,0][300,100]" />
            <node package="app.noraproxy" class="android.widget.EditText" text="۱۰۲۴، TCP reuse" bounds="[0,110][300,210]" />
            </hierarchy>''')
        self.assertEqual(field_value(tree, "TCP maximum"), "137")
        self.assertEqual(field_value(tree, "TCP reuse"), "1024")
        self.assertEqual(numeric_text("−۱"), "-1")
        self.assertIsNone(numeric_text("137 points"))

    def test_duplicate_matches_fail_closed(self):
        tree = ET.fromstring('''<hierarchy>
            <node package="app.noraproxy" class="android.widget.EditText" text="1" content-desc="TCP maximum" bounds="[0,0][300,100]" />
            <node package="app.noraproxy" class="android.widget.EditText" text="2" content-desc="TCP maximum" bounds="[0,110][300,210]" />
            </hierarchy>''')
        self.assertIsNone(field_value(tree, "TCP maximum"))
        self.assertFalse(title_matches("Other TCP maximum", "TCP maximum"))
        self.assertTrue(title_matches("137، TCP maximum", "TCP maximum"))


if __name__ == "__main__":
    unittest.main()
