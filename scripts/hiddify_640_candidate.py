#!/usr/bin/env python3
"""Verify pinned Hiddify 6.4.0 artifacts, offline only. Never installs/runs a VPN."""
import argparse
import hashlib
import io
import json
import shutil
import subprocess
import tarfile
import tempfile
import zipfile
from pathlib import Path

VERSION = "v6.4.0"
APP_REVISION = "0af5e59628fba998e25d5d269b373a0681169e9f"
CORE_REVISION = "6eb98df9025ac8f230bd9bbb9419db2b5de0ff4c"
SING_BOX_REVISION = "02d2e32910641500e1192910556f316798cbc91c"
RAY2SING_REVISION = "71a0c8fc8c3b6b763b399503fe158c649a1efeda"
LINUX_SHA = "555d039a44bef22bbc70d1f9bce8748d9448c038c7385ff1f2f162a1ef13f27f"
ANDROID_SHA = "7504aab00dc08896b3801607c977aa61d530ce591271f3cf1a2022f550145ada"
ABIS = frozenset(("arm64-v8a", "armeabi-v7a", "x86", "x86_64"))
BRIDGE_CLASSES = ("Native", "PlatformInterface", "TunOptions", "HiddifyCoreKt")
ROUTES = """vless://00000000-0000-4000-8000-000000000001@127.0.0.1:48001?encryption=none&security=tls&sni=localhost&type=tcp#nora-vless-fixture
trojan://synthetic-only@127.0.0.1:48002?security=tls&sni=localhost#nora-trojan-fixture
hysteria2://synthetic-only@127.0.0.1:48003?sni=localhost#nora-hy2-fixture
tuic://00000000-0000-4000-8000-000000000002:synthetic-only@127.0.0.1:48004?sni=localhost&congestion_control=bbr#nora-tuic-fixture
anytls://synthetic-only@127.0.0.1:48005?sni=localhost#nora-anytls-fixture
"""


def verify_sha256(path: Path, expected: str) -> None:
    with path.open("rb") as f:
        actual = hashlib.file_digest(f, "sha256").hexdigest()
    if actual != expected:
        raise ValueError(f"Artifact digest mismatch: {path.name}")


def extract_exact_member(archive: Path, member: str, dest: Path, max_bytes: int) -> None:
    # Never extract arbitrary tar paths, symlinks or special files.
    with tarfile.open(archive, "r:*") as t:
        found = [m for m in t if m.name == member]
        if len(found) != 1 or not found[0].isfile() or not 0 < found[0].size <= max_bytes:
            raise ValueError(f"Unexpected archive member: {member}")
        with t.extractfile(found[0]) as src, dest.open("wb") as target:
            shutil.copyfileobj(src, target, 1024 * 1024)


def inspect_android_aar(aar: Path) -> dict[str, int]:
    with zipfile.ZipFile(aar) as z:
        names = z.namelist()
        if len(set(names)) != len(names):
            raise ValueError("AAR has duplicate entries")
        expected = {f"jni/{abi}/libhiddifycore.so" for abi in ABIS}
        actual = {name for name in names if name.startswith("jni/") and name.endswith(".so")}
        if expected != actual:
            raise ValueError("AAR ABI library set changed")
        if "classes.jar" not in names or not 0 < z.getinfo("classes.jar").file_size <= 8_000_000:
            raise ValueError("Invalid AAR bridge classes")
        with zipfile.ZipFile(io.BytesIO(z.read("classes.jar"))) as classes:
            class_names = set(classes.namelist())
            if not {f"com/hiddify/core/{name}.class" for name in BRIDGE_CLASSES} <= class_names:
                raise ValueError("AAR bridge API changed")
        return {abi: z.getinfo(f"jni/{abi}/libhiddifycore.so").compress_size for abi in sorted(ABIS)}


def verify_candidate(linux_archive: Path, android_archive: Path) -> dict:
    verify_sha256(linux_archive, LINUX_SHA)
    verify_sha256(android_archive, ANDROID_SHA)
    with tempfile.TemporaryDirectory(prefix="nora-hiddify-candidate-") as directory:
        root = Path(directory)
        cli, aar = root / "hiddify-core", root / "hiddify-core.aar"
        extract_exact_member(linux_archive, "hiddify-core-linux-amd64-glibc/hiddify-core", cli, 300_000_000)
        extract_exact_member(android_archive, "./hiddify-core.aar", aar, 300_000_000)
        abi_bytes = inspect_android_aar(aar)
        cli.chmod(0o700)
        # Exact upstream artifact, bounded commands, disposable cwd; no install, no network/service.
        common = [str(cli), "--disable-color", "-D", str(root)]
        result = subprocess.run(common + ["version"], cwd=root, capture_output=True, text=True, check=True, timeout=15)
        if f"hiddify-core version {VERSION}" not in result.stdout or f"Revision: {CORE_REVISION}" not in result.stdout:
            raise ValueError("Hiddify executable revision mismatch")
        fixture = root / "routes.txt"
        fixture.write_text(ROUTES)
        subprocess.run(common + ["parse", str(fixture), "-o", "parsed.json"], cwd=root,
                       capture_output=True, check=True, timeout=15)
        parsed = json.loads((root / "parsed.json").read_text())
        observed = {outbound.get("type"): (outbound.get("server"), outbound.get("server_port"))
                    for outbound in parsed.get("outbounds", [])}
        required = {name: ("127.0.0.1", 48001 + n) for n, name in enumerate(
            ("vless", "trojan", "hysteria2", "tuic", "anytls"))}
        if observed != required:
            raise ValueError("Offline Hiddify parser lost or reinterpreted a fixture")
        return {"version": VERSION, "core_revision": CORE_REVISION, "android_abi_compressed_bytes": abi_bytes,
                "offline_parsed_and_checked": sorted(observed), "android_vpn_runtime_verified": False,
                "windows_vpn_runtime_verified": False}


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--linux-archive", required=True, type=Path)
    parser.add_argument("--android-archive", required=True, type=Path)
    args = parser.parse_args()
    print(json.dumps(verify_candidate(args.linux_archive, args.android_archive), ensure_ascii=False, indent=2))
