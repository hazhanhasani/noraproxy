"""Read-only, offline metadata check for a future 0.2.5 Preview -> Windows Stable gate.

Does not execute/verify the future candidate, run msiexec, sign, fetch or publish.
Preview byte verification is by the pinned public assets, not Authenticode trust.
"""
from __future__ import annotations

import argparse
from dataclasses import dataclass
import hashlib
import json
from pathlib import Path
import re
from typing import BinaryIO


TAG = "windows-preview-v0.2.5"
RELEASE_ID = 490295839
RELEASE_URL = "https://github.com/hazhanhasani/noraproxy/releases/download/" + TAG + "/"
BASELINE_VERSION = (0, 2, 5)
STABLE = re.compile(r"windows-v(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,4})")
MAX_RELEASE_METADATA = 128 * 1024


class MigrationPreflightError(ValueError):
    """The pinned preflight input did not match."""


@dataclass(frozen=True)
class Pin:
    name: str
    id: int
    size: int
    sha256: str


@dataclass(frozen=True)
class Predecessor:
    setup: Pin
    checksum: Pin


BASELINES = {
    "desktop": Predecessor(
        Pin("NoraProxy-Setup-0.2.5-win-x64.exe", 912020833, 62640024,
            "ef992384c164088185a178dba6ec27e1599ebed4a9d5de6c1fd89655b49d1000"),
        Pin("NoraProxy-Setup-0.2.5-win-x64.exe.sha256", 912020828, 100,
            "2757e464865327d68e2e976a1d8bb73b85b25cc5b19465fcb9b5deaa57cb9c8a"),
    ),
    "combined": Predecessor(
        Pin("NoraProxy-Xray-Setup-0.2.5-win-x64.exe", 912020830, 105802001,
            "f3e1378ccef8ac8c522902fcd88f4cb085d4db715210e2a0b936a6f66b0fff4d"),
        Pin("NoraProxy-Xray-Setup-0.2.5-win-x64.exe.sha256", 912020832, 105,
            "5517b4c6e7ddaf60f84b1063e2a89289f7d80b6abc27c000026eee15241c9537"),
    ),
}


def need(condition: bool, message: str) -> None:
    if not condition:
        raise MigrationPreflightError(message)


def verify_baseline_listing(release: object) -> None:
    need(type(release) is dict and release.get("id") == RELEASE_ID and release.get("tag_name") == TAG
         and release.get("draft") is False and release.get("prerelease") is True,
         "unexpected Preview predecessor release identity")
    assets = release.get("assets")
    need(type(assets) is list and len(assets) == 4 and all(type(asset) is dict for asset in assets),
         "unexpected Preview predecessor asset inventory")
    for route in BASELINES.values():
        for pin in (route.setup, route.checksum):
            matches = [asset for asset in assets if asset.get("name") == pin.name]
            need(len(matches) == 1, "missing or duplicated pinned predecessor name")
            asset = matches[0]
            need(asset.get("id") == pin.id and asset.get("size") == pin.size and asset.get("state") == "uploaded"
                 and asset.get("digest") == "sha256:" + pin.sha256
                 and asset.get("browser_download_url") == RELEASE_URL + pin.name,
                 "pinned predecessor metadata changed")


def canonical_candidate_names(tag: str) -> tuple[str, str]:
    match = STABLE.fullmatch(tag)
    need(match is not None, "use a canonical, non-prerelease windows-v tag")
    version = tuple(int(part) for part in match.groups())
    need(version > BASELINE_VERSION and version[0] <= 255 and version[1] <= 255 and version[2] <= 65535,
         "Stable MSI version must exceed the exact Preview predecessor and fit MSI version fields")
    name = "NoraProxy-Setup-" + tag.removeprefix("windows-v") + "-win-x64.msi"
    return name, name + ".sha256"


def verify_candidate_names(tag: str, msi_name: str, checksum_name: str) -> None:
    need((msi_name, checksum_name) == canonical_candidate_names(tag),
         "asset names disagree with the canonical Windows app and website Stable schema")


def verify_stream(stream: BinaryIO, pin: Pin) -> None:
    sha = hashlib.sha256()
    size = 0
    while block := stream.read(1024 * 1024):
        size += len(block)
        need(size <= pin.size, "pinned predecessor exceeds the exact size")
        sha.update(block)
    need(size == pin.size and sha.hexdigest() == pin.sha256, "pinned predecessor bytes do not match")


def verify_local_pair(setup: Path, checksum: Path, baseline: Predecessor) -> None:
    for path, pin in ((setup, baseline.setup), (checksum, baseline.checksum)):
        need(path.name == pin.name and path.is_file() and not path.is_symlink(),
             "use exact, ordinary predecessor filenames")
        with path.open("rb") as stream:
            verify_stream(stream, pin)
    with checksum.open("rb") as stream:
        raw = stream.read(baseline.checksum.size + 1)
    need(raw == f"{baseline.setup.sha256}  {baseline.setup.name}\n".encode("ascii"),
         "published sidecar doesn't identify its expected predecessor bytes")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--release-json", required=True, type=Path)
    parser.add_argument("--candidate-tag", required=True)
    parser.add_argument("--candidate-msi-name", required=True)
    parser.add_argument("--candidate-checksum-name", required=True)
    parser.add_argument("--kind", choices=tuple(BASELINES))
    parser.add_argument("--preview-exe", type=Path)
    parser.add_argument("--preview-checksum", type=Path)
    args = parser.parse_args()
    pair = args.kind is not None
    if not pair and (args.preview_exe is not None or args.preview_checksum is not None):
        parser.error("select the exact Preview baseline kind when checking local bytes")
    if pair and (args.preview_exe is None or args.preview_checksum is None):
        parser.error("both local assets are needed to check Preview bytes")
    try:
        with args.release_json.open("rb") as stream:
            metadata = stream.read(MAX_RELEASE_METADATA + 1)
        need(len(metadata) <= MAX_RELEASE_METADATA, "release metadata exceeds bound")
        verify_baseline_listing(json.loads(metadata))
        verify_candidate_names(args.candidate_tag, args.candidate_msi_name, args.candidate_checksum_name)
        if pair:
            verify_local_pair(args.preview_exe, args.preview_checksum, BASELINES[args.kind])
    except (OSError, ValueError) as exc:
        parser.exit(1, f"Stable migration metadata rejected: {exc}\n")
    print(json.dumps({"predecessorTag": TAG, "predecessorListingVerified": True,
                      "localPreviewKind": args.kind, "predecessorBytesVerified": pair,
                      "candidateNamesVerified": True, "publisherVerified": False,
                      "installOrMigrationTested": False, "publicationAuthorized": False}))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
