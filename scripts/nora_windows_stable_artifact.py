#!/usr/bin/env python3
"""Check stable Windows release names, approvals, and frozen bytes; never sign."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import stat

UPGRADE_CODE = "EB39AB03-CA2E-4408-8C09-21B4F3CECF22"
SCHEMA = "noraproxy-windows-stable-payload-v1"
FIRST_PARTY = (
    "Desktop/NoraProxy.exe",
    "TunnelRuntime/NoraProxy.TunnelBroker.exe",
    "TunnelRuntime/nora-xray-helper.exe",
)
MANIFEST_ENTRY = "TunnelRuntime/stable-payload.json"
HEX = re.compile(r"[a-f0-9]{64}")
REPARSE_POINT = getattr(stat, "FILE_ATTRIBUTE_REPARSE_POINT", 1024)


class Error(ValueError):
    """A required release invariant was not met."""


def require(ok, reason):
    if not ok:
        raise Error(reason)


def release_version(tag):
    m = re.fullmatch(r"windows-v(0|[1-9]\d{0,2})\.(0|[1-9]\d{0,2})\.(0|[1-9]\d{0,4})", tag, re.ASCII)
    require(m is not None, "Not a canonical Windows Stable tag.")
    v = tuple(map(int, m.groups()))
    require(v > (0, 0, 0) and v[0] <= 255 and v[1] <= 255 and v[2] <= 65535, "Version out of MSI range.")
    return v


def cabinet_id(path):
    return "F" + hashlib.sha256(path.encode("utf-8")).hexdigest()[:32].upper()


def safe_path(path, *, directory=False):
    path = path.absolute()
    for item in (path, *path.parents):
        info = item.lstat()
        require(not stat.S_ISLNK(info.st_mode) and not getattr(info, "st_file_attributes", 0) & REPARSE_POINT,
                "Links and reparse points are not allowed.")
        require((stat.S_ISDIR if (item != path or directory) else stat.S_ISREG)(info.st_mode),
                "Unexpected artifact file type.")
    return path


def file_digest(path, max_bytes):
    path = safe_path(path)
    with path.open("rb") as f:
        size = path.stat().st_size
        require(0 < size <= max_bytes, "Unexpected artifact size.")
        return size, hashlib.file_digest(f, "sha256").hexdigest()


def bounded(path, maximum):
    path = safe_path(path)
    with path.open("rb") as f:
        raw = f.read(maximum + 1)
    require(0 < len(raw) <= maximum, "Unexpected metadata size.")
    return raw


def unique_dict(pairs):
    result = {}
    for key, value in pairs:
        require(key not in result, "Duplicate manifest key.")
        result[key] = value
    return result


def entries_for(raw, version):
    manifest = json.loads(raw.decode("utf-8"), object_pairs_hook=unique_dict)
    require(type(manifest) is dict and set(manifest) == {"Schema", "UpgradeCode", "ProductVersion", "Files"},
            "Unexpected payload manifest fields.")
    require((manifest["Schema"], manifest["UpgradeCode"], manifest["ProductVersion"]) == (SCHEMA, UPGRADE_CODE, version),
            "Payload manifest release identity mismatch.")
    files = manifest["Files"]
    require(type(files) is list and 3 <= len(files) <= 2048, "Unexpected payload file count.")
    expected = {}
    seen = set()
    paths = []
    for item in files:
        require(type(item) is dict and set(item) == {"Path", "Bytes", "Sha256"}, "Unexpected payload record fields.")
        path, size, sha = item["Path"], item["Bytes"], item["Sha256"]
        require(type(path) is str and len(path) <= 220, "Invalid payload path.")
        parts = path.split("/")
        require(len(parts) >= 2 and parts[0] in {"Desktop", "TunnelRuntime"}, "Path outside stable payload root.")
        for part in parts:
            require(re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9._ -]{0,79}", part) is not None and not part.endswith((".", " ")),
                    "Unsafe Windows path component.")
            require(not re.match(r"(?i)^(CON|PRN|AUX|NUL|COM[0-9]|LPT[0-9])(\.|$)", part),
                    "Reserved Windows device name.")
        lower = path.lower()
        require(lower != MANIFEST_ENTRY.lower() and lower not in seen, "Aliased or duplicate payload path.")
        seen.add(lower)
        paths.append(path)
        require(type(size) is int and 0 < size <= 536870912 and type(sha) is str and HEX.fullmatch(sha),
                "Missing valid payload hash or size.")
        key = cabinet_id(path)
        require(key not in expected, "Colliding WiX identity.")
        expected[key] = (size, sha)
    require(paths == sorted(paths) and all(p in paths for p in FIRST_PARTY), "Incomplete or noncanonical payload ordering.")
    require(not any(any("/".join(p.split("/")[:i]).lower() in seen for i in range(1, len(p.split("/")))) for p in paths),
            "A payload path cannot be both file and directory.")
    return expected


def verify(*, tag, previous_tag, first_stable, msi, checksum, manifest, msi_sha, manifest_sha, cabinet=None):
    version = release_version(tag)
    require(bool(previous_tag) != bool(first_stable), "Specify exactly one previous tag or explicitly assert first Stable.")
    if previous_tag:
        require(version > release_version(previous_tag), "Stable package is not newer than the previous stable Windows release.")
    version_id = ".".join(map(str, version))
    name = f"NoraProxy-Windows-Setup-{version_id}-win-x64.msi"
    require(msi.name == name and checksum.name == name + ".sha256" and manifest.name == "stable-payload.json",
            "Noncanonical Windows Stable release filename.")
    require(HEX.fullmatch(msi_sha) and HEX.fullmatch(manifest_sha), "Missing protected, pinned SHA-256 values.")
    sf = bounded(checksum, 250).decode("ascii").replace("\r\n", "\n")
    require(sf == msi_sha + "  " + name + "\n", "Release checksum file does not bind this exact asset.")
    require(file_digest(msi, 2147483648)[1] == msi_sha, "MSI does not match the frozen release digest.")
    payload = bounded(manifest, 1048576)
    require(hashlib.sha256(payload).hexdigest() == manifest_sha, "Payload manifest does not match frozen digest.")
    expected = entries_for(payload, version_id)
    if cabinet is not None:
        cabinet = safe_path(cabinet, directory=True)
        require(cabinet.name == "File", "Expected WiX File export.")
        embedded = cabinet_id(MANIFEST_ENTRY)
        require(embedded not in expected, "Colliding frozen-manifest identity.")
        all_expected = expected | {embedded:(len(payload), manifest_sha)}
        actual = {f.name:f for f in cabinet.iterdir()}
        require(actual.keys() == all_expected.keys(), "Extra or missing WiX cabinet file identity.")
        for name, expected_file in all_expected.items():
            require(file_digest(actual[name], 536870912) == expected_file, "WiX cabinet file content or ownership mismatch.")
    return {"Channel":"Stable","Tag":tag,"ProductVersion":version_id,"UpgradeCode":UPGRADE_CODE,
            "MsiSha256":msi_sha,"PayloadManifestSha256":manifest_sha,"FileCount":len(expected)}


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--tag", required=True)
    prev = p.add_mutually_exclusive_group(required=True)
    prev.add_argument("--previous-tag")
    prev.add_argument("--first-stable", action="store_true")
    for k in ("msi", "checksum", "manifest"):
        p.add_argument("--"+k, required=True, type=Path)
    for k in ("msi-sha", "manifest-sha"):
        p.add_argument("--"+k, required=True)
    p.add_argument("--cabinet", type=Path)
    try:
        print(json.dumps(verify(**vars(p.parse_args()))))
    except (Error, OSError, UnicodeError, ValueError, RecursionError) as err:
        p.exit(1, f"ARTIFACT REJECTED: {err}\n")


if __name__ == "__main__":
    main()
