#!/usr/bin/env python3
"""Verify the same-run Android signed acceptance proof; never attest physical VPN success."""
import argparse
import hashlib
import json
from pathlib import Path
import re

if __package__:
    from .nora_signed_upgrade_catalog import predecessor_lanes
else:
    from nora_signed_upgrade_catalog import predecessor_lanes

ABIS = ("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
BASE = {"tag": "v0.3.2", "sha256": "94b545f27a4300b570c98c8e6e03e95c905f367c80acaaaa7d4be800f42d47f8"}
CHECKS = (
    "previous-public-signed-to-release-in-place",
    "both-signed-candidates-reject-dormant-import",
    "signed-ssh-and-wireguard-local-sessions",
)


def apk_names(version: str) -> list[str]:
    if not re.fullmatch(r"(?:0|[1-9][0-9]{0,2})(?:\.(?:0|[1-9][0-9]{0,2})){2}", version):
        raise ValueError("Noncanonical Android stable version")
    return [f"NoraProxy-{version}.apk", *(f"NoraLite-{version}-{abi}.apk" for abi in ABIS)]


def create_proof(sha: str, run: str, version: str, directory: Path) -> dict:
    if not re.fullmatch(r"[0-9a-f]{40}", sha) or not re.fullmatch(r"[1-9][0-9]*", run):
        raise ValueError("Invalid source revision or run identity")
    names = apk_names(version)
    if {apk.name for apk in directory.glob("*.apk")} != set(names):
        raise ValueError("Missing or unexpected signed Android artifacts")
    hashes = {}
    for name in names:
        apk = directory / name
        if not apk.is_file() or apk.is_symlink() or apk.stat().st_size == 0:
            raise ValueError("Invalid signed APK input")
        with apk.open("rb") as stream:
            hashes[name] = hashlib.file_digest(stream, "sha256").hexdigest()
    proof = {"schema": 1, "commit": sha, "run": run, "tag": "v" + version, "base": BASE,
             "checks": list(CHECKS), "apks": hashes}
    if tuple(map(int, version.split("."))) >= (0, 3, 5):
        proof["schema"] = 2
        proof["checks"].append("public-stable-and-beta-full-lite-in-place")
        proof["signed_predecessors"] = [lane.proof_identity() for lane in predecessor_lanes(version)]
    return proof


def verify_proof(proof: dict, sha: str, run: str, version: str, directory: Path) -> None:
    if type(proof.get("schema")) is not int or proof != create_proof(sha, run, version, directory):
        raise ValueError("Android pause proof does not match this workflow, source and signed packages")


def read_proof(path: Path) -> dict:
    def unique(pairs):
        result = {}
        for key, value in pairs:
            if key in result:
                raise ValueError("Duplicate proof field")
            result[key] = value
        return result

    if path.stat().st_size > 8192:
        raise ValueError("Oversized proof")
    result = json.loads(path.read_text(encoding="utf-8"), object_pairs_hook=unique)
    if not isinstance(result, dict):
        raise ValueError("Invalid proof format")
    return result


def source_paused(text: str) -> bool:
    return len(re.findall(r'^\s*OPENVPN\("OpenVPN", "ovpn", available = false\),\s*$', text, re.M)) == 1


def paused_notes(paused: bool, status: str, acknowledge_unverified: bool, notes: str) -> str:
    if not paused or status != "not_applicable_paused" or acknowledge_unverified:
        raise ValueError("Select the explicit paused scope; no physical success or waiver may be substituted")
    if not notes.strip() or re.search(r"open[\s_-]*vpn|\.ovpn|اوپن[\s‌-]*وی[\s‌-]*پی", notes, re.I):
        raise ValueError("New release notes are missing or mention the paused transport")
    return notes


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=["record", "verify"])
    parser.add_argument("--commit", required=True)
    parser.add_argument("--run", required=True)
    parser.add_argument("--version", required=True)
    parser.add_argument("--apk-dir", type=Path, required=True)
    parser.add_argument("--proof", type=Path, required=True)
    parser.add_argument("--scope")
    parser.add_argument("--acknowledge")
    parser.add_argument("--source", type=Path)
    parser.add_argument("--notes", type=Path)
    args = parser.parse_args()
    try:
        if args.command == "record":
            proof = create_proof(args.commit, args.run, args.version, args.apk_dir)
            args.proof.write_text(json.dumps(proof, sort_keys=True) + "\n", encoding="utf-8")
        else:
            if args.acknowledge != "false" or not args.source or not args.notes:
                raise ValueError("Explicit scoped source and non-waiver required")
            verify_proof(read_proof(args.proof), args.commit, args.run, args.version, args.apk_dir)
            paused_notes(source_paused(args.source.read_text(encoding="utf-8")),
                         args.scope, False, args.notes.read_text(encoding="utf-8"))
    except (OSError, ValueError) as error:
        parser.error(str(error))


if __name__ == "__main__":
    main()
