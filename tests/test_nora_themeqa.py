from pathlib import Path
import tempfile
import unittest

from scripts.nora_themeqa import isolate_gradle, isolate_manifest, QA_ID


class ThemeQaTest(unittest.TestCase):
    def test_explicit_debug_identity_no_release_or_inherited_signer(self):
        gradle = 'android {\n        applicationId = "app.noraproxy"\n}'
        out = isolate_gradle(gradle)
        self.assertIn(f'applicationId = "{QA_ID}"', out)
        self.assertIn('withBuildType("release")', out)
        self.assertNotIn('signingConfig', out)
        with self.assertRaises(ValueError):
            isolate_gradle(gradle + '\n signingConfig = secrets')
        with self.assertRaises(ValueError):
            isolate_gradle(out)

    def test_manifest_permissions_entrypoints_and_authorities_are_isolated(self):
        manifest = '''<manifest xmlns:android="http://schemas.android.com/apk/res/android">
          <uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES"/>
          <application android:label="NoraProxy">
            <activity android:exported="true" android:name=".Main">
              <intent-filter><action android:name="android.intent.action.MAIN"/>
              <category android:name="android.intent.category.LAUNCHER"/></intent-filter>
              <intent-filter><action android:name="android.intent.action.VIEW"/></intent-filter>
            </activity>
            <activity android:exported="true" android:name=".Links">
              <intent-filter><action android:name="android.intent.action.SEND"/></intent-filter>
            </activity>
            <provider android:authorities="app.noraproxy.updates"/>
            <provider android:authorities="${applicationId}.files"/>
          </application>
        </manifest>'''
        out = isolate_manifest(manifest)
        self.assertIn("NoraProxy Theme QA", out)
        self.assertNotIn("REQUEST_INSTALL_PACKAGES", out)
        self.assertNotIn("app.noraproxy.updates", out)
        self.assertNotIn("android.intent.action.VIEW", out)
        self.assertNotIn("android.intent.action.SEND", out)
        self.assertIn("${applicationId}.files", out)
        self.assertIn('android:exported="false" android:name=".Links"', out)

    def test_unscoped_authority_rejected(self):
        manifest = """<manifest xmlns:android="http://schemas.android.com/apk/res/android">
            <application><provider android:authorities="foreign.authority"/></application></manifest>"""
        with self.assertRaises(ValueError):
            isolate_manifest(manifest)
