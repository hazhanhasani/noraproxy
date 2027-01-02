"""Audit the candidate's actual four ABI library entries and reproducibility."""
import argparse
import hashlib
import json
from pathlib import Path
import struct
from zipfile import ZipFile

ABIS = {"arm64-v8a": (2, 183), "armeabi-v7a": (1, 40),
        "x86_64": (2, 62), "x86": (1, 3)}


def digest(data):
    return hashlib.sha256(data).hexdigest()


def manifest(candidate, official, source, patch, native, toolchain):
    with ZipFile(candidate) as aar, ZipFile(official) as reference:
        entries = [item for item in aar.infolist() if not item.is_dir()]
        assert len(entries) == len({item.filename for item in entries}), "duplicate archive entry"
        assert aar.testzip() is None, "corrupt archive"
        original_assets = {i.filename: digest(reference.read(i)) for i in reference.infolist()
                           if not i.is_dir() and i.filename.startswith("assets/")}
        rebuilt_assets = {i.filename: digest(aar.read(i)) for i in entries if i.filename.startswith("assets/")}
        assert rebuilt_assets == original_assets, "geodata mismatch"
        expected = {f"jni/{abi}/libgojni.so" for abi in ABIS}
        assert {i.filename for i in entries if i.filename.startswith("jni/")} == expected, "ABI mismatch"
        for abi, (elfclass, machine) in ABIS.items():
            data = aar.read(f"jni/{abi}/libgojni.so")
            assert data[:4] == b"\x7fELF" and data[4:6] == bytes((elfclass, 1)), f"Invalid ELF {abi}"
            assert struct.unpack_from("<H", data, 18)[0] == machine, f"Wrong machine {abi}"
        assert "classes.jar" in aar.namelist(), "missing Java bindings"
        return {"source": source, "controller_patch_sha256": digest(patch.read_bytes()),
                "native_sha256": digest(native.read_bytes()), "toolchain": toolchain,
                "official_aar_sha256": digest(official.read_bytes()),
                "candidate_sha256": digest(candidate.read_bytes()),
                "archive_entries": {i.filename: digest(aar.read(i)) for i in sorted(entries, key=lambda x:x.filename)}}


def compare(a, b):
    left, right = json.loads(a.read_text()), json.loads(b.read_text())
    # Archive ZIP headers/timestamps cannot hide differences in actual payload.
    # Require exact provenance and byte equality of every uncompressed entry.
    mismatches = [k for k in set(left) | set(right) if k != "candidate_sha256" and left.get(k) != right.get(k)]
    if mismatches:
        print("Manifest differences:", sorted(mismatches))
        if "archive_entries" in mismatches:
            print("Differing entries:", sorted(k for k in set(left["archive_entries"]) | set(right["archive_entries"])
                  if left["archive_entries"].get(k) != right["archive_entries"].get(k)))
        raise ValueError("non-reproducible candidate payload")
    print("Independent builds have identical archive-entry bytes and provenance.")


if __name__ == "__main__":
    p = argparse.ArgumentParser()
    sub = p.add_subparsers(dest="action", required=True)
    m = sub.add_parser("manifest")
    for arg in ("candidate", "official", "patch", "native", "output"):
        m.add_argument(arg, type=Path)
    m.add_argument("source")
    m.add_argument("toolchain")
    c = sub.add_parser("compare")
    c.add_argument("a", type=Path)
    c.add_argument("b", type=Path)
    args = p.parse_args()
    if args.action == "compare":
        compare(args.a, args.b)
    else:
        result = manifest(args.candidate, args.official, args.source, args.patch, args.native, args.toolchain)
        args.output.write_text(json.dumps(result, indent=2, sort_keys=True) + "\n")
