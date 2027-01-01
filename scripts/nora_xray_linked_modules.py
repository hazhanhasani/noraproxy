"""Enumerate modules actually linked into the exact Android AAR, not its test/tool graph."""
import json
from pathlib import Path
import re
import subprocess
import sys
import tempfile
from zipfile import ZipFile

ABI_ARCH = {"armeabi-v7a": "arm", "arm64-v8a": "arm64", "x86": "386", "x86_64": "amd64"}
LOCAL = "github.com/2dust/AndroidLibXrayLite"
LOCAL_VERSION = "v0.0.0-00010101000000-000000000000"
HASH = re.compile(r"h1:[A-Za-z0-9+/]{43}=")


def parse_buildinfo(info, source, arch, lock):
    """Check Go's build metadata and resolve the linked module sums against pinned go.sum."""
    lines = info.splitlines()
    if not lines or not lines[0].endswith(": go1.27.5"):
        raise ValueError("unexpected Go build version")
    known = {}
    for line in lock.splitlines():
        p, v, digest = line.split()
        if (p, v) in known or not HASH.fullmatch(digest):
            raise ValueError("invalid pinned module lock")
        known[p, v] = digest
    result, settings = {}, {}
    local = replacement = path = main = False
    previous_local = False
    for line in lines[1:]:
        if not line.strip():
            # A blank is emitted after the local replace stanza.
            previous_local = False
            continue
        row = line.strip().split("\t")
        kind, values = row[0], row[1:]
        if kind == "path":
            if path or values != ["gobind/gobind"]:
                raise ValueError("unexpected native main path")
            path = True
        elif kind == "mod":
            if main or values != ["gobind", "(devel)"]:
                raise ValueError("unexpected native main module")
            main = True
        elif kind == "dep":
            previous_local = False
            if values == [LOCAL, LOCAL_VERSION] and not local:
                local = previous_local = True
                continue
            if len(values) != 3:
                raise ValueError("invalid linked dependency")
            name, version, digest = values
            key = name, version
            if key in result or not HASH.fullmatch(digest) or known.get(key) != digest:
                raise ValueError(f"unlocked linked dependency: {name}@{version}")
            modsum = known.get((name, version + "/go.mod"))
            if not modsum:
                raise ValueError(f"missing linked module go.mod hash: {name}@{version}")
            result[key] = digest, modsum
        elif kind == "=>":
            if not previous_local or replacement or values != [str(source.resolve()), "(devel)"]:
                raise ValueError("unexpected linked module replacement")
            replacement = True
            previous_local = False
        elif kind == "build":
            if len(values) != 1 or "=" not in values[0]:
                raise ValueError("invalid build setting")
            key, value = values[0].split("=", 1)
            if key in settings:
                raise ValueError("duplicate build setting")
            settings[key] = value
        else:
            raise ValueError("unexpected Go build metadata")
        if kind != "dep":
            previous_local = False
    if not (path and main and local and replacement and result):
        raise ValueError("incomplete native build metadata")
    if any(settings.get(k) != v for k, v in
           {"-buildmode": "c-shared", "GOOS": "android", "GOARCH": arch}.items()):
        raise ValueError("unexpected linked binary target")
    return result


def validate_downloads(data, expected, cache):
    decoder, position, found, entries = json.JSONDecoder(), 0, set(), []
    while data[position:].strip():
        position += len(data[position:]) - len(data[position:].lstrip())
        entry, position = decoder.raw_decode(data, position)
        key = entry.get("Path"), entry.get("Version")
        if (key in found or key not in expected or entry.get("Error") or entry.get("Replace")
                or (entry.get("Sum"), entry.get("GoModSum")) != expected[key]):
            raise ValueError(f"invalid downloaded module proof: {key}")
        if not entry.get("Dir"):
            raise ValueError(f"unavailable module source: {key}")
        directory = Path(entry["Dir"]).resolve()
        if not directory.is_dir() or directory == cache or not directory.is_relative_to(cache):
            raise ValueError(f"invalid module source location: {key}")
        found.add(key)
        entries.append(entry)
    if found != set(expected):
        raise ValueError("incomplete linked module downloads")
    return entries


def collect(aar, source, output):
    lock = (source / "go.sum").read_text()
    linked = {}
    with ZipFile(aar) as archive, tempfile.TemporaryDirectory() as work:
        for abi, arch in ABI_ARCH.items():
            library = Path(work) / (abi + ".so")
            library.write_bytes(archive.read(f"jni/{abi}/libgojni.so"))
            info = subprocess.check_output(["go", "version", "-m", str(library)], text=True)
            selected = parse_buildinfo(info, source, arch, lock)
            for key, sums in selected.items():
                if key in linked and linked[key] != sums:
                    raise ValueError("ABI linked-module hash disagreement")
                linked[key] = sums
    # All arguments come from validated build metadata and pinned go.sum, not user input.
    command = ["go", "mod", "download", "-json", *[f"{p}@{v}" for p, v in sorted(linked)]]
    data = subprocess.check_output(command, cwd=source, text=True)
    cache = Path(subprocess.check_output(["go", "env", "GOMODCACHE"], cwd=source, text=True).strip()).resolve()
    entries = validate_downloads(data, linked, cache)
    output.write_text("\n".join(json.dumps(entry) for entry in entries) + "\n")
    print(f"Verified {len(linked)} linked modules across four Android ABIs against unchanged lock.")


if __name__ == "__main__":
    collect(*(Path(x).resolve() for x in sys.argv[1:]))
