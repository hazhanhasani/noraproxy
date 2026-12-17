"""Cache-only notice inventory for the exact linked Go modules; never a license ruling."""
from __future__ import annotations

import argparse
import base64
import hashlib
import json
from pathlib import Path, PurePosixPath
import re
import zipfile


H1 = re.compile(r"h1:[A-Za-z0-9+/]{43}=")
MODULE = re.compile(r"[A-Za-z0-9][A-Za-z0-9._~+/-]*")
VERSION = re.compile(r"v[0-9][A-Za-z0-9.\-+]*")
NOTICE = re.compile(r"(?:licen[cs]e|copying|notice|copyright|unlicense)(?:[._ -].*)?$", re.I)
MAX_ARCHIVE_CONTENT = 500 * 1024 * 1024
MAX_NOTICE = 2 * 1024 * 1024


def escape_cache(value: str) -> str:
    return re.sub(r"[A-Z]", lambda match: "!" + match[0].lower(), value)


def checked_identity(module: str, version: str) -> None:
    if (not MODULE.fullmatch(module) or not VERSION.fullmatch(version)
            or any(part in {"", ".", ".."} for part in module.split("/"))):
        raise ValueError("unresolved or local module identity")


def linked_modules(text: str) -> list[tuple[str, str, str, str, str]]:
    rows: list[list[str]] = []
    previous_dep = False
    for line in text.splitlines():
        bits = line.split()
        if not bits:
            continue
        if bits[0] == "dep":
            if len(bits) not in {3, 4}:
                raise ValueError("unrecognized linked dependency row")
            path, version = bits[1:3]
            checked_identity(path, version)
            rows.append([path, version, path, version, bits[3] if len(bits) == 4 else ""])
            previous_dep = True
        elif bits[0] == "=>":
            if not previous_dep or len(bits) != 4:
                raise ValueError("missing integrity metadata or local replacement in build info")
            checked_identity(bits[1], bits[2])
            rows[-1][2:] = bits[1:]
            previous_dep = False
        else:
            previous_dep = False
    if not rows or len({(row[0], row[1]) for row in rows}) != len(rows):
        raise ValueError("missing or duplicate linked dependency rows")
    if any(not H1.fullmatch(row[-1]) for row in rows):
        raise ValueError("linked dependency missing a Go h1 checksum")
    return [tuple(row) for row in rows]


def go_sums(text: str) -> set[tuple[str, str, str]]:
    return {tuple(row.split()) for row in text.splitlines() if len(row.split()) == 3}


def check_zip(path: Path, prefix: str) -> tuple[str, dict[str, bytes]]:
    """Compute Go dirhash.Hash1/HashZip with no extraction or module download."""
    digest = hashlib.sha256()
    notices: dict[str, bytes] = {}
    with zipfile.ZipFile(path) as archive:
        entries = sorted(archive.infolist(), key=lambda item: item.filename)
        if not entries or sum(entry.file_size for entry in entries) > MAX_ARCHIVE_CONTENT:
            raise ValueError("missing or excessive module archive")
        if len({entry.filename for entry in entries}) != len(entries):
            raise ValueError("duplicate module archive paths")
        for entry in entries:
            name = entry.filename
            relative = name.removeprefix(prefix)
            if (not name.startswith(prefix) or not relative or "\r" in name or "\n" in name
                    or "\\" in name or any(part in {"", ".", ".."} for part in relative.rstrip("/").split("/"))):
                raise ValueError("unexpected module archive path")
            content_digest = hashlib.sha256()
            keep = not entry.is_dir() and NOTICE.fullmatch(PurePosixPath(relative).name)
            if keep and entry.file_size > MAX_NOTICE:
                raise ValueError("excessive notice file")
            content = bytearray() if keep else None
            with archive.open(entry) as stream:
                while data := stream.read(1024 * 1024):
                    content_digest.update(data)
                    if content is not None:
                        content.extend(data)
            digest.update(f"{content_digest.hexdigest()}  {name}\n".encode("utf-8"))
            if content and content.strip():
                notices[relative] = bytes(content)
    return "h1:" + base64.b64encode(digest.digest()).decode("ascii"), notices


def inventory(modules: str, sums: str, cache: Path, output: Path) -> dict:
    output.mkdir(parents=True, exist_ok=False)
    collected = output / "collected"
    collected.mkdir()
    report: dict = {"schema": 1, "scope": "exact linked Go modules only; not distribution clearance", "modules": [], "failures": []}
    try:
        linked = linked_modules(modules)
    except ValueError as error:
        report["failures"].append({"module": None, "issue": str(error)})
        return report
    checked_sums = go_sums(sums)
    for linked_path, linked_version, path, version, checksum in linked:
        row: dict = {"linked_module": linked_path, "linked_version": linked_version,
                     "source_module": path, "source_version": version, "go_h1": checksum, "notices": []}
        report["modules"].append(row)
        try:
            if (path, version, checksum) not in checked_sums:
                raise ValueError("binary checksum absent from the pinned upstream go.sum")
            package = cache / "cache" / "download" / escape_cache(path) / "@v" / escape_cache(version)
            if Path(str(package) + ".ziphash").read_text(encoding="ascii").strip() != checksum:
                raise ValueError("cached ziphash differs from the verified linked checksum")
            computed, notices = check_zip(Path(str(package) + ".zip"), f"{path}@{version}/")
            if computed != checksum:
                raise ValueError("recomputed module archive hash differs from build/go.sum")
            if not notices:
                raise ValueError("no non-empty LICENSE/NOTICE/COPYING/COPYRIGHT/UNLICENSE file in verified module archive")
            # A local Origin record is provenance metadata, not a second signature;
            # a version plus verified module checksum remains authoritative for bytes.
            info = Path(str(package) + ".info")
            if info.is_file():
                origin = json.loads(info.read_text(encoding="utf-8")).get("Origin") or {}
                revision = origin.get("Hash", "")
                if isinstance(revision, str) and re.fullmatch(r"[a-f0-9]{40,64}", revision):
                    row["cached_origin_revision_hint"] = revision
            for source, content in notices.items():
                identity = f"{path}@{version}/{source}"
                dest = hashlib.sha256(identity.encode("utf-8")).hexdigest() + ".txt"
                with (collected / dest).open("wb") as file:
                    file.write(content)
                row["notices"].append({"module_archive_path": source, "sha256": hashlib.sha256(content).hexdigest(),
                                       "review_only_temporary_file": "collected/" + dest})
        except (OSError, ValueError, zipfile.BadZipFile, RuntimeError) as error:
            issue = str(error) if isinstance(error, ValueError) and not isinstance(error, json.JSONDecodeError) else type(error).__name__
            report["failures"].append({"module": linked_path, "version": linked_version, "issue": issue})
    return report


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("modules", "go-sum", "cache", "output"):
        parser.add_argument("--" + name, type=Path, required=True)
    args = parser.parse_args()
    report = inventory(args.modules.read_text(encoding="utf-8-sig"), args.go_sum.read_text(encoding="utf-8"),
                       args.cache, args.output)
    (args.output / "manifest.json").write_text(json.dumps(report, sort_keys=True, indent=2) + "\n", encoding="utf-8")
    print(f"Linked Go notice audit: {len(report['modules'])} modules, {len(report['failures'])} unresolved.")
    for failure in report["failures"]:
        print(f"{failure.get('module') or 'build info'}: {failure['issue']}")
    return int(bool(report["failures"]))


if __name__ == "__main__":
    raise SystemExit(main())
