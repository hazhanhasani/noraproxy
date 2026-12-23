#!/usr/bin/env python3
"""Build a C++ predecessor-manifest header from two independent hosted captures.

This is build-only and not a trust oracle. Only feed evidence collected by an
authorized maintainer on separate disposable canonical hosted runners, then
review the generated header/diff before pinning it. Never feed an install under
test or paths supplied by the end user. Does not enable the upgrade.
"""
import argparse
import hashlib
import json
import re
from pathlib import Path, PureWindowsPath

RELEASE = {
    "tag": "windows-preview-v0.2.4", "assetId": 911599458,
    "url": "https://github.com/hazhanhasani/noraproxy/releases/download/windows-preview-v0.2.4/NoraProxy-Xray-Setup-0.2.4-win-x64.exe",
    "size": 105715715,
    "sha256": "4a69a70534a6ff39d4d48d1fe8e0c37e8efa0a6ade216be4035552fa12d11ff5",
}
PINNED_CAPTURE_SHA256 = "c8bfa98961ab72a165363e201213fb36dc57364cbff8f22c586c3451ad953cf5"
RELEASE_025 = {
    "tag": "windows-preview-v0.2.5", "assetId": 912020830,
    "url": "https://github.com/hazhanhasani/noraproxy/releases/download/windows-preview-v0.2.5/NoraProxy-Xray-Setup-0.2.5-win-x64.exe",
    "size": 105802001,
    "sha256": "f3e1378ccef8ac8c522902fcd88f4cb085d4db715210e2a0b936a6f66b0fff4d",
}
# Reviewed byte-identical independent hosted captures 17522945615 and 17521579247
# from run 51000843043; exact public 0.2.5 installer digest and inventory verified.
RELEASE_026 = {
    "tag": "windows-preview-v0.2.6", "assetId": 920443128,
    "url": "https://github.com/hazhanhasani/noraproxy/releases/download/windows-preview-v0.2.6/NoraProxy-Xray-Setup-0.2.6-win-x64.exe",
    "size": 111967356,
    "sha256": "d32faec5a04655e4e1ed938bd72a37d2c9afdceb3d80b0c8af70913f253f5971",
}
RELEASES = {"0.2.4": RELEASE, "0.2.5": RELEASE_025, "0.2.6": RELEASE_026}
# 0.2.6 reviewed identical hosted captures 17644087625 and 17644830370 from run 51289687119.
PINNED_CAPTURE_SHA256_BY_VERSION = {"0.2.4": PINNED_CAPTURE_SHA256, "0.2.5": "60dab255b4ea70fccb35ec67e3df82da40df9c19fd6db4f896f5f13860f94783", "0.2.6": "a613b24aff35753652fa825a21067a9722d9ecf3c8f4ae9ee24f0b237be86968"}
APP_ID = "{269AF8CC-65D4-48A4-9D22-6C873A7ABCCB}"
REG_KEY = "SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\" + APP_ID + "_is1"
GENERATED = {"tunnelruntime/unins000.dat", "tunnelruntime/unins000.exe"}
REQUIRED = {"desktop/noraproxy.exe", "tunnelruntime/noraproxy.tunnelbroker.exe",
            "tunnelruntime/nora-xray-helper.exe", "tunnelruntime/wintun.dll"}
BASE_DIRS = {"desktop", "tunnelruntime"}


def require(ok, message):
    if not ok:
        raise ValueError(message)


def strict_dict(pairs):
    result = {}
    for key, value in pairs:
        require(key not in result, "duplicate JSON key")
        result[key] = value
    return result


def read(path, pinned_sha256=None):
    with path.open("rb") as f:
        data = f.read(2_000_001)
    require(len(data) <= 2_000_000, "capture too large")
    if pinned_sha256 is not None:
        require(hashlib.sha256(data).hexdigest() == pinned_sha256, "canonical snapshot digest mismatch")
    return json.loads(data.decode("utf-8"), object_pairs_hook=strict_dict)


def version(text):
    require(isinstance(text, str), "version must be text")
    require(re.fullmatch(r"(?:0|[1-9][0-9]{0,4})(?:\.(?:0|[1-9][0-9]{0,4})){2}", text),
            "version must have three canonical numeric components")
    parts = tuple(map(int, text.split(".")))
    require(max(parts) <= 65535, "version component exceeds Windows range")
    return parts


def canonical(relative):
    require(isinstance(relative, str), "non-text path")
    chunks = relative.split("/")
    require(chunks[0].lower() in BASE_DIRS, "unsupported inventory root")
    for part in chunks:
        require(re.fullmatch(r"[a-zA-Z0-9_-][a-zA-Z0-9._ -]{0,99}", part)
                and part[-1] not in " .", "noncanonical inventory path")
        require(not re.fullmatch(r"con|prn|aux|nul|(?:com|lpt)[0-9]", part.split(".")[0].lower()),
                "reserved path")
    return relative.lower()


def validate(capture):
    require(isinstance(capture, dict) and set(capture) == {"schema", "release", "registration", "inventory"}
            and type(capture["schema"]) is int and capture["schema"] == 1, "invalid capture schema")
    matches = [v for v, release in RELEASES.items() if capture["release"] == release]
    require(len(matches) == 1, "unexpected public installer evidence")
    previous = matches[0]
    reg = capture["registration"]
    require(isinstance(reg, dict) and set(reg) == {"hive", "view", "appId", "key", "values"}
            and reg["hive"] == "HKLM" and reg["view"] == 64 and reg["appId"] == APP_ID
            and isinstance(reg["key"], str) and reg["key"].lower() == REG_KEY.lower(),
            "unexpected registration")
    fields = reg["values"]
    keys = {"DisplayName", "DisplayVersion", "Publisher", "InstallLocation", "UninstallString"}
    require(isinstance(fields, dict) and fields.keys() == keys
            and all(isinstance(s, str) and re.fullmatch(r"[\x20-\x7e]{1,512}", s) for s in fields.values()),
            "invalid observed registry fields")
    require(fields["DisplayVersion"] == previous, "unexpected predecessor version")
    loc = PureWindowsPath(fields["InstallLocation"])
    require(loc.is_absolute() and len(loc.parts) == 4 and re.fullmatch(r"[a-zA-Z]:", loc.drive)
            and tuple(s.casefold() for s in loc.parts[1:]) == ("program files", "noraproxy", "tunnelruntime"),
            "unexpected observed install directory")
    require(fields["UninstallString"] == '"' + str(loc / "unins000.exe") + '"',
            "uninstall command is not exact/quoted")
    require(isinstance(capture["inventory"], list), "inventory is not an array")
    seen, files, directories, generated = set(), {}, set(), set()
    for entry in capture["inventory"]:
        require(isinstance(entry, dict) and {"path", "kind"} <= entry.keys(), "malformed inventory entry")
        name = canonical(entry["path"])
        require(name not in seen, "case-colliding inventory path")
        seen.add(name)
        if entry["kind"] == "directory":
            require(set(entry) == {"path", "kind"} and name not in GENERATED | REQUIRED, "invalid directory")
            directories.add(name)
            continue
        require(set(entry) == {"path", "kind", "size", "sha256", "generatedUninstaller"} and
                entry["kind"] == "file" and type(entry["generatedUninstaller"]) is bool, "invalid file")
        if entry["generatedUninstaller"]:
            require(name in GENERATED and entry["size"] is None and entry["sha256"] is None,
                    "invalid generated file")
            generated.add(name)
        else:
            require(name not in GENERATED and type(entry["size"]) is int and entry["size"] >= 0
                    and isinstance(entry["sha256"], str)
                    and re.fullmatch(r"[a-f0-9]{64}", entry["sha256"]), "invalid static file")
            files[name] = (entry["size"], entry["sha256"])
    require(generated == GENERATED and REQUIRED <= files.keys() and BASE_DIRS <= directories,
            "incomplete combined install evidence")
    for name in seen - BASE_DIRS:
        require(name.rpartition("/")[0] in directories, "inventory omitted parent directory")
    return fields, files, directories


def wide(text):
    return 'L"' + text.replace("\\", "\\\\").replace('"', '\\"') + '"'


def header(first, second, next_version, *, pinned=False):
    require(first == second, "independent captures disagree; inspect rather than whitelist")
    fields, files, dirs = validate(first)
    previous = fields["DisplayVersion"]
    require(version(next_version) > version(previous), "candidate version must be newer")
    require(not pinned or PINNED_CAPTURE_SHA256_BY_VERSION.get(previous) is not None,
            "no reviewed canonical capture digest for this predecessor")
    lines = [f"// Generated from corroborated public combined {previous} captures.",
             "#pragma once", "#include <array>", "#include <utility>", "namespace nora {",
             f"inline constexpr bool kCorroboratedPublicCombined = {str(pinned).lower()};",
             f"inline constexpr auto kPreviousReviewVersion = {wide(previous)};",
             f"inline constexpr auto kNextReviewVersion = {wide(next_version)};",
             f"inline constexpr auto kPreviousCombinedDisplayName = {wide(fields['DisplayName'])};",
             f"inline constexpr auto kPreviousCombinedPublisher = {wide(fields['Publisher'])};",
             f"inline constexpr auto kPreviousCombinedAppId = {wide(APP_ID)};",
             "inline constexpr std::array<std::pair<const wchar_t*, const wchar_t*>, "
             f"{len(files)}> kPreviousReviewFiles{{{{"]
    lines.extend(f"    {{{wide(p.replace('/', chr(92)))}, {wide(digest)}}}," for p, (_, digest) in sorted(files.items()))
    lines.extend(["}};", f"inline constexpr std::array<const wchar_t*, {len(dirs)}> kPreviousCombinedDirectories{{{{"])
    lines.extend(f"    {wide(p.replace('/', chr(92)))}," for p in sorted(dirs))
    lines.extend(["}};", "}", ""])
    return "\n".join(lines)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("first", type=Path)
    parser.add_argument("second", type=Path, nargs="?")
    parser.add_argument("--baseline", choices=tuple(RELEASES), default="0.2.4")
    parser.add_argument("--pinned-canonical", action="store_true",
                        help="require the exact privately corroborated hosted snapshot SHA-256")
    parser.add_argument("next_version")
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    try:
        if args.pinned_canonical:
            require(args.second is None, "pass one file in pinned mode")
            pin = PINNED_CAPTURE_SHA256_BY_VERSION[args.baseline]
            require(pin is not None, "no reviewed canonical capture digest for this predecessor")
            snapshot = read(args.first, pin)
            require(snapshot["release"] == RELEASES[args.baseline], "baseline release mismatch")
            content = header(snapshot, snapshot, args.next_version, pinned=True)
        else:
            require(args.second is not None and not args.first.samefile(args.second),
                    "pass separate capture files from independent runner jobs")
            first, second = read(args.first), read(args.second)
            require(first["release"] == RELEASES[args.baseline], "baseline release mismatch")
            content = header(first, second, args.next_version)
        # Exclusive create: do not overwrite a trusted checked-in manifest silently.
        with args.output.open("x", encoding="ascii", newline="\n") as out:
            out.write(content)
    except (OSError, ValueError, TypeError) as e:
        parser.exit(2, f"Manifest refused: {e}\n")


if __name__ == "__main__":
    main()
