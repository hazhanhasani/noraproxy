"""Trusted Android release gate: exact public 0.3.3 Full and x86_64 Lite."""
import base64
import hashlib
import os
from pathlib import Path
import re
import secrets
import subprocess
import sys
import tempfile
import time
from zipfile import ZipFile

from nora_signed_pause_ui import settings_ready, share
from nora_ui_smoke import APP, adb, find, screen_tree

BASE = "https://github.com/hazhanhasani/noraproxy/releases/download/v0.3.3/"
EXPECTED_CERT = "248e68eda1329080c3d05252392c585996b014280c4a380411b0cb3e88ee9a8a"
FULL = {"arm64-v8a", "armeabi-v7a", "x86", "x86_64"}
LANES = (
    ("NoraProxy-0.3.3.apk", "07fd0848944f71d0c2d7b1d8a73bc7170757c95ec5238119e397ccb6a89ba06b", FULL),
    ("NoraLite-0.3.3-x86_64.apk", "94f1e754a902603b9f96fba7dbfef05f6b341c25cf6de2d795e1015670528f8b", {"x86_64"}),
)
ACTIVITY = APP + "/com.v2ray.ang.ui.mobile.main.MainActivity"


def require(condition, message):
    if not condition:
        raise AssertionError(message)


def sha(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def native_abis(path):
    with ZipFile(path) as archive:
        return {parts[1] for name in archive.namelist()
                if len(parts := name.split("/")) == 3 and parts[0] == "lib" and parts[2].endswith(".so")}


def signer_digest(lines):
    # Build Tools 37 reports "V2 Signer:" for the public 0.3.3 release.
    # Require exactly one verified signer and the fixed NoraProxy certificate.
    counts = [line.strip() for line in lines.splitlines() if line.strip().startswith("Number of signers:")]
    require(counts == ["Number of signers: 1"], "Expected one verified APK signer")
    marker = "certificate SHA-256 digest:"
    certs = [line.strip() for line in lines.splitlines() if marker in line]
    labels = [line.partition(marker)[0].strip() for line in certs]
    label = r"(?:V[1234](?:\.1)? )?Signer(?: #1| \(minSdkVersion=\d+, maxSdkVersion=\d+\))?:?"
    require(len(labels) == 1 and re.fullmatch(label, labels[0]),
            f"Expected one APK signer certificate digest, found labels {labels!r}")
    raw = certs[0].partition(marker)[2].strip().lower()
    require(re.fullmatch(r"[a-f0-9]{64}|(?:[a-f0-9]{2}:){31}[a-f0-9]{2}", raw),
            "Malformed signer certificate digest")
    digest = raw.replace(":", "")
    require(digest == EXPECTED_CERT, "Unexpected NoraProxy signing certificate")
    return digest


def signer(apksigner, path):
    lines = subprocess.check_output(
        [apksigner, "verify", "--verbose", "--print-certs", str(path)], text=True,
        stderr=subprocess.DEVNULL, timeout=70,
    )
    return signer_digest(lines)


def package_state():
    result = adb("shell", "dumpsys", "package", APP)
    require("Package [" + APP + "]" in result, "The expected Android application is not installed")
    keys = [re.search("^ *" + key + r"=(\S+)", result, re.M)
            for key in ("versionName", "versionCode", "firstInstallTime")]
    require(all(keys), "Android did not report complete package metadata")
    first = re.search(r"^ *firstInstallTime=(.+)$", result, re.M).group(1).strip()
    return keys[0].group(1), int(keys[1].group(1)), first


def launch():
    adb("shell", "am", "force-stop", APP)
    result = adb("shell", "am", "start", "-W", "-n", ACTIVITY,
                 "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER")
    require("Status: ok" in result, "Installed application did not launch")


def marker():
    find("انتخاب لوکیشن", tap=True)
    visible = find("SSH · ")
    names = {m.group() for label, _ in visible for m in re.finditer(r"SSH · [0-9a-f]{6}", label)}
    require(len(names) == 1, "Expected the single synthetic SSH profile")
    return names.pop()


def check_theme(select):
    find("تنظیمات", tap=True)
    find("ظاهر برنامه")
    if select:
        find("تاریک", tap=True)
    for _ in range(6):
        # A selectable Compose tab can have a separate, unselected child Text.
        if any(tab.get("package") == APP and tab.get("selected") == "true" and
               any("تاریک" in (label.get("text", ""), label.get("content-desc", ""))
                   for label in tab.iter("node"))
               for tab in screen_tree().iter("node")):
            return
        time.sleep(1)
    raise AssertionError("The chosen Dark app setting is not selected")


def download_public(previous, digest):
    subprocess.run(["curl", "--retry", "3", "--fail", "--silent", "--show-error",
                    "--location", "--proto", "=https", "--proto-redir", "=https",
                    "--max-time", "120", BASE + previous.name, "-o", str(previous)], check=True)
    require(sha(previous) == digest, "The exact public predecessor checksum does not match")


def lane(directory, version, apksigner, temporary, name, digest, arch):
    previous = temporary / name
    candidate = directory / name.replace("0.3.3", version)
    download_public(previous, digest)
    manifest = candidate.with_name(candidate.name + ".sha256").read_text().split()
    require(len(manifest) == 2 and manifest[1].lstrip("*") == candidate.name and
            re.fullmatch(r"[a-f0-9]{64}", manifest[0]) and sha(candidate) == manifest[0],
            "Candidate checksum does not match its exact canonical payload")
    require(native_abis(previous) == arch == native_abis(candidate), "Unexpected Full/Lite ABI layout")
    require(signer(apksigner, previous) == signer(apksigner, candidate), "The trusted signer changed")

    # Reset between lanes only; never between the two installs in a lane.
    if "package:" + APP in adb("shell", "pm", "list", "packages", APP).splitlines():
        require(adb("uninstall", APP) == "Success", "Could not isolate the next fixture lane")
    require("Success" in adb("install", "--no-incremental", str(previous)), "Public APK install failed")
    old_version, old_code, old_first = package_state()
    require(old_version == "0.3.3" and old_code == 4000253, "Unexpected public version metadata")
    adb("shell", "pm", "grant", APP, "android.permission.POST_NOTIFICATIONS")
    launch()
    settings_ready("افزودن اشتراک")
    pin = base64.b64encode(secrets.token_bytes(32)).decode("ascii").rstrip("=")
    share("ssh://fixture:offline@127.0.0.1:2222?hostkey=SHA256:" + pin)
    expected = marker()
    launch()
    settings_ready("انتخاب لوکیشن")
    check_theme(select=True)
    launch()
    settings_ready("انتخاب لوکیشن")
    check_theme(select=False)

    require("Success" in adb("install", "--no-incremental", "-r", str(candidate)), "In-place install command failed")
    new_version, new_code, new_first = package_state()
    require(new_version == version and new_code > old_code and new_first == old_first,
            "Upgrade changed install identity or did not monotonically advance the version")
    launch()
    settings_ready("انتخاب لوکیشن")
    require(marker() == expected, "The original profile was not retained")
    launch()
    settings_ready("انتخاب لوکیشن")
    check_theme(select=False)
    print(f"Exact 0.3.3 {name} in-place upgrade to {version} verified, with retained profile and setting.")


def main():
    directory, version, apksigner = sys.argv[1:]
    require(os.environ.get("GITHUB_REPOSITORY") == "hazhanhasani/noraproxy" and
            os.environ.get("RUNNER_ENVIRONMENT") == "github-hosted" and
            os.environ.get("GITHUB_REF") == "refs/heads/main" and
            os.environ.get("PUBLISH_PROOF") == "true" and
            adb("shell", "getprop", "ro.kernel.qemu") == "1",
            "Run only in the trusted main signed-acceptance job")
    require(re.fullmatch(r"(0|[1-9][0-9]{0,2})(\.(0|[1-9][0-9]{0,2})){2}", version) and
            tuple(map(int, version.split("."))) > (0, 3, 3),
            "This gate requires a new stable version above public 0.3.3")
    adb("shell", "cmd", "connectivity", "airplane-mode", "enable")
    adb("shell", "svc", "wifi", "disable")
    adb("shell", "svc", "data", "disable")
    adb("shell", "cmd", "uimode", "night", "no")
    require(adb("shell", "settings", "get", "global", "airplane_mode_on") == "1",
            "Fixture must remain offline")
    with tempfile.TemporaryDirectory(prefix="nora-public-033-") as work:
        for name, digest, arch in LANES:
            lane(Path(directory), version, apksigner, Path(work), name, digest, arch)


if __name__ == "__main__":
    try:
        main()
    except Exception as exc:
        print(str(exc) if isinstance(exc, AssertionError) else type(exc).__name__)
        raise SystemExit(1) from None
