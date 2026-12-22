#!/usr/bin/env python3
"""Prove a Theme QA package coexists with the existing app on a disposable Android emulator."""
from argparse import ArgumentParser
import hashlib
from pathlib import Path
import re
import subprocess

try:
    from .nora_themeqa import OFFICIAL, QA_ID
except ImportError:
    from nora_themeqa import OFFICIAL, QA_ID

OFFICIAL_CERT = "248e68eda1329080c3d05252392c585996b014280c4a380411b0cb3e88ee9a8a"


def run(*args):
    try:
        return subprocess.check_output(args, timeout=90, text=True, stderr=subprocess.STDOUT).strip()
    except subprocess.CalledProcessError as error:
        # Keep the actual emulator diagnostic visible instead of only the exit code.
        raise SystemExit(f"ADB or verification command failed: {error.output.strip()}") from error


def metadata(aapt, apk, package):
    info = run(aapt, "dump", "badging", apk)
    if not info.startswith(f"package: name='{package}' "):
        raise SystemExit(f"APK package identity mismatch for {package}")
    return info


def verify_qa(aapt, apksigner, apk):
    info = metadata(aapt, apk, QA_ID)
    if "application-label:'NoraProxy Theme QA'" not in info or "application-debuggable" not in info:
        raise SystemExit("QA APK must be clearly labeled and debuggable")
    permissions = run(aapt, "dump", "permissions", apk)
    if "android.permission.ACCESS_COARSE_LOCATION" not in permissions or any(permission in permissions for permission in (
        "android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_BACKGROUND_LOCATION",
        "android.permission.REQUEST_INSTALL_PACKAGES", "com.google.android.gms.permission.AD_ID"
    )):
        raise SystemExit("QA APK location, installation or ads permission check failed")
    report = run(apksigner, "verify", "--print-certs", apk)
    digests = {value.replace(":", "").lower() for value in re.findall(
        r"certificate SHA-256 digest:\s*([0-9a-fA-F:]+)", report
    )}
    if not digests or OFFICIAL_CERT in digests:
        raise SystemExit("QA APK must not use the official NoraProxy certificate")
    return info


def snapshot(adb, package):
    details = adb("shell", "dumpsys", "package", package)
    lines = tuple(line.strip() for line in details.splitlines() if
                  line.strip().startswith(("versionCode=", "versionName=", "firstInstallTime=", "lastUpdateTime=",
                                           "dataDir=", "userId=")))
    paths = [line.removeprefix("package:") for line in adb("shell", "pm", "path", package).splitlines()
             if line.startswith("package:")]
    if not lines or not paths:
        raise SystemExit("Existing production app snapshot was not found")
    digests = []
    for apk in sorted(paths):
        # The installed APK path is queried from the disposable emulator itself.
        # Hash its bytes directly rather than copying the whole APK via adb sync.
        if not re.fullmatch(r"/data/app/[A-Za-z0-9_+=./~-]+\.apk", apk):
            fail("Unexpected installed APK path")
        output = adb("shell", "sha256sum", apk)
        match = re.fullmatch(r"([0-9a-fA-F]{64})[ \t]+" + re.escape(apk), output)
        if not match:
            fail("Could not verify the installed APK SHA-256")
        digests.append(match[1].lower())
    return lines, tuple(digests)


def main():
    parser = ArgumentParser()
    parser.add_argument("--adb", default="adb")
    parser.add_argument("--emulator", required=True, help="Disposable emulator serial such as emulator-5554")
    parser.add_argument("--aapt", required=True)
    parser.add_argument("--apksigner", required=True)
    parser.add_argument("--qa-apk", required=True)
    parser.add_argument("--baseline-apk", required=True)
    args = parser.parse_args()
    if not re.fullmatch(r"emulator-[0-9]+", args.emulator):
        fail("Only disposable local emulators are accepted")
    adb = lambda *cmd: run(args.adb, "-s", args.emulator, *cmd)
    if adb("shell", "getprop", "ro.kernel.qemu") != "1":
        fail("Do not run the installation scenario on a real device")
    metadata(args.aapt, args.baseline_apk, OFFICIAL)
    verify_qa(args.aapt, args.apksigner, args.qa_apk)
    before = adb("shell", "pm", "list", "packages")
    if any(f"package:{package}" in before.splitlines() for package in (OFFICIAL, QA_ID)):
        fail("Use a fresh disposable emulator; this test never updates or uninstalls an existing baseline")
    adb("install", args.baseline_apk)
    original = snapshot(adb, OFFICIAL)
    with Path(args.baseline_apk).open("rb") as stream:
        expected = hashlib.file_digest(stream, "sha256").hexdigest()
    if original[1] != (expected,):
        fail("Installed production bytes differ from the pinned baseline APK")
    adb("install", args.qa_apk)
    for package in (QA_ID, OFFICIAL):
        resolved = adb("shell", "cmd", "package", "resolve-activity", "--brief",
                       "-a", "android.intent.action.MAIN", "-c", "android.intent.category.LAUNCHER", package)
        component = resolved.splitlines()[-1]
        if not component.startswith(package + "/"):
            fail(f"Incorrect launcher resolution for {package}")
        result = adb("shell", "am", "start", "-W", "-n", component)
        if "Status: ok" not in result:
            fail(f"Launcher failed for {package}")
    if original != snapshot(adb, OFFICIAL):
        fail("Production identity, sandbox path or APK bytes changed after QA installation")
    print("Both packages installed and launched; baseline install metadata, data directory and APK bytes unchanged.")


def fail(message):
    raise SystemExit(message)


if __name__ == "__main__":
    main()
