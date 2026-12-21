"""Public release installation checks for a clean, hosted Android 13 AVD."""
import os
from pathlib import Path
import re
import subprocess
import sys
import time

from nora_signed_current_upgrade import FULL, native_abis, package_state, require, sha, signer
from nora_signed_pause_ui import settings_ready
from nora_ui_smoke import APP, SERIAL, adb, find, launch, reveal_setting, screen, screen_tree

STABLE, BETA = "0.3.4", "0.3.5-beta.1"
DIGESTS = {
    "NoraLite-0.3.5-beta.1-arm64-v8a.apk": "c26bb03e5771c82d99a86ccf0748fb3d986a790e7ca38a6c281d50bc5ad0fae8",
    "NoraProxy-0.3.5-beta.1.apk": "7ac570c5518847d4c15943e181bcb278706dca0fe931ceaff7357d05042ecdfd",
    "NoraLite-0.3.4-arm64-v8a.apk": "8117e968f4bee039402278bd12d1e151c2a97c18fe468725aad0c39db2e99708",
    "NoraProxy-0.3.4.apk": "d0b9c14d9aa8ac19f36cba155f682cce248080eff6ed72f966d1cce4ff49a82b"
}
ROOT = "https://github.com/hazhanhasani/noraproxy/releases/download/"


def name(version, lite=False):
    return f"NoraLite-{version}-arm64-v8a.apk" if lite else f"NoraProxy-{version}.apk"


def verify():
    sdk = Path(os.environ["ANDROID_HOME"]) / "build-tools/37.0.0"
    for version, code in ((STABLE, 4000254), (BETA, 4000255)):
        for lite in (False, True):
            apk = Path(name(version, lite))
            subprocess.run(["curl", "--retry", "3", "--fail", "--silent", "--show-error",
                            "--location", "--proto", "=https", "--proto-redir", "=https",
                            "--max-time", "180", ROOT + f"v{version}/{apk}", "-o", str(apk)], check=True)
            require(sha(apk) == DIGESTS[apk.name], "Wrong public APK digest")
            require(native_abis(apk) == ({"arm64-v8a"} if lite else FULL), "Unexpected ABI layout")
            signer(sdk / "apksigner", apk)
            subprocess.run([sdk / "apksigner", "verify", "--min-sdk-version", "33",
                            "--max-sdk-version", "33", apk], check=True)
            metadata = subprocess.check_output([sdk / "aapt2", "dump", "badging", apk], text=True)
            line = next(s for s in metadata.splitlines() if s.startswith("package: "))
            require(f"name='{APP}'" in line and f"versionCode='{code}'" in line and
                    f"versionName='{version}'" in line, "Wrong identity or version")
            print(apk, "public digest, ABI, certificate, Android 13 signature and version verified")


def install(version, lite=False):
    apk = name(version, lite)
    require(sha(Path(apk)) == DIGESTS[apk], "Unexpected local file")
    result = subprocess.run(["adb", "-s", SERIAL, "install", "--no-incremental", "-r", apk],
                            text=True, capture_output=True, timeout=100)
    if result.returncode or "Success" not in result.stdout:
        code = re.search(r"INSTALL_[A-Z_]+", result.stdout + result.stderr)
        raise AssertionError(code[0] if code else "Android rejected installation")


def check_upgrade(first, lite=False):
    v, code, new_first = package_state()
    require((v, code, new_first) == (BETA, 4000255, first), "In-place upgrade failed")
    path = adb("shell", "pm", "path", APP).removeprefix("package:")
    require(path.startswith("/data/app/") and path.endswith("/base.apk"), "Unexpected installed path")
    digest = adb("shell", "sha256sum", path).split()[0]
    require(digest == DIGESTS[name(BETA, lite)], "Installed beta differs from release")
    launch()
    require(adb("shell", "pidof", APP), "Beta did not start")


def stable(lite=False):
    if "package:" + APP in adb("shell", "pm", "list", "packages", APP).splitlines():
        # Only reset the throwaway emulator between isolated cases.
        require(adb("uninstall", APP) == "Success", "Fixture reset failed")
    install(STABLE, lite)
    adb("shell", "pm", "grant", APP, "android.permission.POST_NOTIFICATIONS")
    v, code, first = package_state()
    require((v, code) == (STABLE, 4000254), "Wrong installed predecessor")
    return first


def direct(lite=False):
    first = stable(lite)
    install(BETA, lite)
    check_upgrade(first, lite)
    print("Verified in-place installation and startup of", name(BETA, lite))


def tap(bounds):
    x, y, u, v = map(int, re.findall(r"\d+", bounds))
    adb("shell", "input", "tap", str((x + u) // 2), str((y + v) // 2))
    time.sleep(1)


def confirm(first, from_downloads=False):
    for _ in range(11):
        if package_state()[0] == BETA:
            check_upgrade(first)
            return
        tree = screen_tree()
        for node in tree.iter("node"):
            if (node.get("package") not in ("com.google.android.packageinstaller", "com.android.packageinstaller")
                    or node.get("resource-id") != "android:id/button1" or node.get("enabled") != "true"):
                continue
            action = node.get("text", "").lower()
            labels = [n.get("text", "") for n in tree.iter("node")]
            if from_downloads and action == "continue" and any(
                    s.startswith("Your phone and personal data are more vulnerable to attack by unknown apps.")
                    for s in labels):
                # Only the verified public file on the fresh Downloads test AVD.
                from_downloads = False
                tap(node.get("bounds"))
                break
            if action in ("install", "update") and "NoraProxy" in labels:
                tap(node.get("bounds"))
                break
        time.sleep(1)
    raise AssertionError("Package Installer did not complete")


def downloads():
    first = stable()
    apk = name(BETA)
    path = "/sdcard/Download/" + apk
    adb("push", apk, path)
    require(adb("shell", "sha256sum", path).split()[0] == DIGESTS[apk], "Downloads copy changed")
    adb("shell", "am", "broadcast", "-a", "android.intent.action.MEDIA_SCANNER_SCAN_FILE",
        "-d", "file://" + path)
    for package in ("com.android.documentsui", "com.google.android.documentsui"):
        if "package:" + package in adb("shell", "pm", "list", "packages", package).splitlines():
            adb("shell", "appops", "set", package, "REQUEST_INSTALL_PACKAGES", "allow")
    adb("shell", "am", "start", "-W", "-a", "android.intent.action.VIEW_DOWNLOADS")
    find_file = False
    for _ in range(6):
        for node in screen_tree().iter("node"):
            if (node.get("package", "").endswith(".documentsui")
                    and "NoraProxy-0.3.5" in node.get("text", "")):
                tap(node.get("bounds"))
                find_file = True
                break
        if find_file:
            break
        time.sleep(1)
    require(find_file, "Could not locate beta in system Downloads")
    confirm(first, from_downloads=True)
    print("Verified full upgrade from Android Downloads using the system confirmation dialog")


def updater():
    first = stable()
    adb("shell", "appops", "set", APP, "REQUEST_INSTALL_PACKAGES", "allow")
    launch()
    settings_ready("تنظیمات")
    find("تنظیمات", tap=True)
    reveal_setting("به‌روزرسانی برنامه")
    find("دریافت نسخه‌های آزمایشی", tap=True)
    items = find("دانلود نسخهٔ جدید")
    require(any("beta" in s.lower() for s, _ in items), "Expected a beta update")
    print("The 0.3.4 updater detected the beta in the public feed")
    find("دانلود نسخهٔ جدید", tap=True)
    deadline = time.monotonic() + 170
    while time.monotonic() < deadline:
        items = screen()
        if any("ناموفق" in s for s, _ in items):
            raise AssertionError("In-app download or verification failed")
        if any("نصب به‌روزرسانی" in s for s, _ in items):
            break
        time.sleep(1)
    find("نصب به‌روزرسانی", tap=True)
    print("The installed stable app verified the download and requested installation")
    confirm(first)
    print("Verified in-app Full upgrade with the public APK and Android confirmation")


def test():
    require(SERIAL == "emulator-5554" and adb("shell", "getprop", "ro.kernel.qemu") == "1"
            and adb("shell", "getprop", "ro.build.version.sdk") == "33", "Expected an Android 13 AVD")
    abis = adb("shell", "getprop", "ro.product.cpu.abilist").split(",")
    print("AVD supported ABIs", abis)
    direct()
    cases = [downloads, updater]
    if "arm64-v8a" in abis:
        cases.append(lambda: direct(True))
    failures = []
    for case in cases:
        adb("logcat", "-c")
        try:
            case()
        except Exception as exc:
            message = str(exc) if isinstance(exc, AssertionError) else type(exc).__name__
            print(case.__name__, message[:120])
            try:
                nodes = list(screen_tree().iter("node"))
                print("Foreground packages", sorted({n.get("package", "") for n in nodes}))
                for n in nodes:
                    pkg = n.get("package", "")
                    label = n.get("text", "")
                    if pkg.endswith((".packageinstaller", ".documentsui", ".permissioncontroller")) and label:
                        print("System UI", n.get("resource-id", ""), label[:100])
                    if pkg == APP and label.startswith(("بررسی ناموفق", "دانلود یا اعتبارسنجی ناموفق", "نسخهٔ جدیدتری")):
                        print("Update status", label.split("https://")[0][:100])
            except Exception:
                print("Unable to capture system UI")
            print("Installer codes", sorted(set(re.findall(r"INSTALL_[A-Z_]+", adb("logcat", "-d")))))
            failures.append(case.__name__)
    require(not failures, "Checks needing review: " + ", ".join(failures))


if __name__ == "__main__":
    require(os.environ.get("RUNNER_ENVIRONMENT") == "github-hosted" and
            os.environ.get("GITHUB_REPOSITORY") == "hazhanhasani/noraproxy", "Use a fresh hosted runner")
    {"verify": verify, "test": test}[sys.argv[1]]()
