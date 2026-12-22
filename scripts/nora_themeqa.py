#!/usr/bin/env python3
"""Build a debug-only, side-by-side Nora Theme QA APK in a disposable checkout."""
import os
import json
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
UPSTREAM = ROOT / "upstream/V2rayNG"
QA_ID = "app.noraproxy.themeqa"
OFFICIAL = "app.noraproxy"
NS = "http://schemas.android.com/apk/res/android"
A = "{" + NS + "}"
ET.register_namespace("android", NS)


def replace_once(text, old, new):
    if text.count(old) != 1:
        raise ValueError(f"Missing or ambiguous QA overlay anchor {old!r}")
    return text.replace(old, new, 1)


def isolate_gradle(text):
    if re.search(r"signingConfig|storePassword|keyPassword", text, re.I):
        raise ValueError("QA refuses an upstream tree containing a custom signer")
    text = replace_once(text, f'applicationId = "{OFFICIAL}"', f'applicationId = "{QA_ID}"')
    # Even an already overlaid PR checkout may contain ad IDs or a report URL.
    # Scrub every known production value before a distinct debug build.
    text = re.sub(r'(?m)^([ \t]*manifestPlaceholders\["TapsellMediationAppKey"\] = ).*$', r'\1"00000000-0000-0000-0000-000000000000"', text)
    text = re.sub(r'(?m)^([ \t]*buildConfigField\("boolean", "NORA_TAPSELL_ENABLED", ).*$', r'\1"false")', text)
    for name in ("NORA_TAPSELL_INTERSTITIAL_ZONE_ID", "NORA_BUG_REPORT_ENDPOINT"):
        pattern = rf'(?m)^([ \t]*buildConfigField\("String", "{name}", ).*$'
        text = re.sub(pattern, lambda m: m[1] + json.dumps('""') + ')', text)
    for line in (
        '    implementation("ir.tapsell:tapsell:1.4.0-alpha04")\n',
        '    implementation("ir.tapsell.mediation.adapter:legacy:1.4.0-alpha04")\n',
    ):
        text = text.replace(line, "")
    return text + '''
// Only the explicit side-by-side debug variant may be built from this checkout.
androidComponents {
    beforeVariants(selector().withBuildType("release")) { variant -> variant.enable = false }
}
'''


def isolate_manifest(text):
    root = ET.fromstring(text)
    if root.tag != "manifest" or root.get(A + "sharedUserId") is not None:
        raise ValueError("Unexpected Android manifest identity")
    app = root.find("application")
    if app is None:
        raise ValueError("Missing Android application")
    app.set(A + "label", "NoraProxy Theme QA")
    app.set(A + "allowBackup", "false")
    for item in list(root):
        if item.tag == "uses-permission" and item.get(A + "name") in (
            "android.permission.REQUEST_INSTALL_PACKAGES", "com.google.android.gms.permission.AD_ID"
        ):
            root.remove(item)
    for item in list(app):
        if item.tag == "provider":
            authority = item.get(A + "authorities", "")
            if authority == OFFICIAL + ".updates":
                app.remove(item)
            elif not all(sub.startswith("${applicationId}.") for sub in authority.split(";")):
                raise ValueError(f"Unscoped provider authority: {authority}")
        if item.tag in ("activity", "activity-alias"):
            for flt in item.findall("intent-filter"):
                launcher = any(c.get(A + "name") == "android.intent.category.LAUNCHER" for c in flt.findall("category"))
                actions = [c.get(A + "name") for c in flt.findall("action")]
                if not launcher or actions != ["android.intent.action.MAIN"]:
                    item.remove(flt)
            if not item.findall("intent-filter"):
                item.set(A + "exported", "false")
        if item.tag == "meta-data" and item.get(A + "name", "").startswith("ir.tapsell."):
            app.remove(item)
    encoded = ET.tostring(root, encoding="unicode")
    # Keep Gradle/manifest placeholders as literal XML attribute text.
    return '<?xml version="1.0" encoding="utf-8"?>\n' + encoded + "\n"


def mutate(path, updater):
    path.write_text(updater(path.read_text(encoding="utf-8")), encoding="utf-8")


def apply(gradle_root):
    app = gradle_root / "app"
    main = app / "src/main"
    kotlin = main / "java/com/v2ray/ang/ui/main"
    mutate(app / "build.gradle.kts", isolate_gradle)
    mutate(main / "AndroidManifest.xml", isolate_manifest)
    for file in app.glob("src/*/res/xml/shortcuts.xml"):
        mutate(file, lambda s: s.replace(f'android:targetPackage="{OFFICIAL}"', f'android:targetPackage="{QA_ID}"')
            .replace(f'android:targetPackage="{OFFICIAL}.fdroid"', f'android:targetPackage="{QA_ID}.fdroid"'))
    ads_path = kotlin / "NoraTapsellAds.kt"
    # Preserve the shared Android Context helper; it is not part of the ad SDK.
    ads_source = ads_path.read_text(encoding="utf-8")
    helper_anchor = "fun Context.noraActivity(): Activity? {"
    if ads_source.count(helper_anchor) != 1:
        raise ValueError("Missing or ambiguous shared Activity helper")
    activity_helper = helper_anchor + ads_source.split(helper_anchor, 1)[1]
    ads_path.write_text("""
package com.v2ray.ang.ui.main
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
// No advertising SDK is linked into this QA package.
class NoraTapsellAds(@Suppress("UNUSED_PARAMETER") activity: Activity?) {
    val blocking = MutableStateFlow(false).asStateFlow()
    fun start() = Unit
    fun onVpnConnected() = Unit
    fun dispose() = Unit
}
""".lstrip() + "\n" + activity_helper, encoding="utf-8")
    def no_updates(s):
        for entry in ("fun check() {", "fun download() {", "fun install() {", "fun continueInstallation(activity: Activity?) {", "fun setBetaEnabled(enabled: Boolean) {"):
            s = replace_once(s, entry, entry + '\n        if (context.packageName == "' + QA_ID + '") return')
        return s
    mutate(kotlin / "NoraUpdater.kt", no_updates)
    def no_update_ui(s):
        s = replace_once(s, "    LaunchedEffect(updater) { updater.check() }\n", "")
        return replace_once(s, """                                    NoraUpdateCard(updateState, onBetaChange = updater::setBetaEnabled, onAction = {
                                        if (updateState.confirmationReady) updater.continueInstallation(context.noraActivity())
                                        else if (updateState.installPending) updater.cancelPendingInstallation()
                                        else if (updateState.downloaded) updater.install()
                                        else if (updateState.available) updater.download()
                                        else updater.check()
                                    }, onCancelInstall = updater::cancelPendingInstallation)""", '                                    Text("به‌روزرسانی در نسخهٔ مستقل بررسی تم فعال نیست.")')
    mutate(kotlin / "MainScreen.kt", no_update_ui)
    # Review builds exercise the existing foreground consent and calendar paths,
    # but never transmit device coordinates or fetch data from the live service.
    mutate(kotlin / "NoraThemeRuntime.kt", lambda s: replace_once(s,
        '    private suspend fun bytes(path: String, cap: Int, cell: String? = null): ByteArray? {',
        '    private suspend fun bytes(path: String, cap: Int, cell: String? = null): ByteArray? {\n'
        '        if (context.packageName == "' + QA_ID + '") return null'))


def main():
    if len(sys.argv) != 2 or sys.argv[1] != "--isolated-debug":
        sys.exit("Use --isolated-debug only in a disposable checkout; never reuse it for release.")
    if any(key.startswith("NORA_SIGNING_") for key in os.environ):
        sys.exit("Remove production signing configuration before building Theme QA.")
    # Fresh unsigned-overlay tree required; the pinned overlay refuses second application.
    keep = {key: value for key, value in os.environ.items()
            if key not in {"NORA_TAPSELL_APP_ID", "NORA_TAPSELL_INTERSTITIAL_ZONE_ID",
                           "NORA_REQUIRE_TAPSELL", "NORA_BUG_REPORT_ENDPOINT"}}
    subprocess.run([sys.executable, str(ROOT / "scripts/prepare_native_vpn.py")],
                   cwd=ROOT, env=keep, check=True)
    apply(UPSTREAM)
    # Force Android's debug signing home away from any preexisting local keystore.
    with tempfile.TemporaryDirectory(prefix="nora-themeqa-android-home-") as home:
        keep["ANDROID_USER_HOME"] = home
        keep.pop("ANDROID_SDK_HOME", None)
        subprocess.run(["bash", "./gradlew", "--no-daemon", ":app:assemblePlaystoreDebug"],
                       cwd=UPSTREAM, env=keep, check=True)


if __name__ == "__main__":
    main()
