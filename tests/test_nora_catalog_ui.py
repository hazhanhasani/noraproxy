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
