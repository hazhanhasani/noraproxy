from pathlib import Path
import tempfile
import shutil
import unittest

from scripts.nora_themeqa import isolate_gradle, isolate_manifest, QA_ID, apply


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

    def test_isolate_real_theme_and_updated_installer_source(self):
        root = Path(__file__).resolve().parents[1]
        with tempfile.TemporaryDirectory() as work:
            checkout = Path(work)
            app = checkout / "app"
            main = app / "src/main"
            kotlin = main / "java/com/v2ray/ang/ui/main"
            kotlin.mkdir(parents=True)
            (app / "build.gradle.kts").write_text('android {\n applicationId = "app.noraproxy"\n}')
            (main / "AndroidManifest.xml").write_text(
                '<manifest xmlns:android="http://schemas.android.com/apk/res/android"><application /></manifest>')
            # Reproduce the actual installed overlay name, not the source filename.
            overlay = (root / "scripts/prepare_native_vpn.py").read_text()
            self.assertRegex(overlay, r'"native-vpn/NoraMainScreen.kt",\s*"java/com/v2ray/ang/ui/main/MainScreen.kt"')
            for name in ("NoraUpdater.kt", "NoraMainScreen.kt", "NoraThemeRuntime.kt", "NoraTapsellAds.kt"):
                target = "MainScreen.kt" if name == "NoraMainScreen.kt" else name
                shutil.copyfile(root / "native-vpn" / name, kotlin / target)
            apply(checkout)
            # The ad controller also houses an unrelated Context-to-Activity helper.
            # Both normal home lifecycle and QA still need that exact helper.
            helper_anchor = "fun Context.noraActivity(): Activity? {"
            production_ads = (root / "native-vpn/NoraTapsellAds.kt").read_text()
            qa_ads = (kotlin / "NoraTapsellAds.kt").read_text()
            self.assertIn("import android.content.Context\n", qa_ads)
            self.assertIn("import android.content.ContextWrapper\n", qa_ads)
            self.assertIn(helper_anchor + production_ads.split(helper_anchor, 1)[1], qa_ads)
            self.assertNotIn("import ir.tapsell", qa_ads)
            updater = (kotlin / "NoraUpdater.kt").read_text()
            for entry in ("fun check() {", "fun download() {", "fun install() {",
                          "fun continueInstallation(activity: Activity?) {", "fun setBetaEnabled(enabled: Boolean) {"):
                self.assertIn(entry + '\n        if (context.packageName == "' + QA_ID + '") return', updater)
            ui = (kotlin / "MainScreen.kt").read_text()
            self.assertNotIn("NoraUpdateCard(updateState", ui)
            self.assertNotIn("LaunchedEffect(updater) { updater.check() }", ui)
            runtime = (kotlin / "NoraThemeRuntime.kt").read_text()
            self.assertIn('if (context.packageName == "' + QA_ID + '") return null', runtime)

    def test_isolate_gradle_scrubs_production_service_values(self):
        source = """android {
        applicationId = "app.noraproxy"
        manifestPlaceholders["TapsellMediationAppKey"] = "private-fixture-appid"
        buildConfigField("boolean", "NORA_TAPSELL_ENABLED", "true")
        buildConfigField("String", "NORA_TAPSELL_INTERSTITIAL_ZONE_ID", "private-fixture-zone")
        buildConfigField("String", "NORA_BUG_REPORT_ENDPOINT", "https://fixture.invalid/report")
}"""
        result = isolate_gradle(source)
        self.assertNotIn("private-fixture", result)
        self.assertNotIn("https://fixture.invalid", result)
        self.assertIn('buildConfigField("boolean", "NORA_TAPSELL_ENABLED", "false")', result)
