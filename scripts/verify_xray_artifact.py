"""Verify the exact Android Xray runtime archive before Gradle consumes it."""

import argparse
import hashlib
from pathlib import Path
from zipfile import BadZipFile, ZipFile


def verify(artifact: Path, expected_digest: str) -> None:
    with artifact.open("rb") as stream:
        actual = hashlib.file_digest(stream, "sha256").hexdigest()
    if actual != expected_digest:
        raise ValueError(f"{artifact.name}: SHA-256 mismatch")
    try:
        with ZipFile(artifact) as archive:
            if "classes.jar" not in archive.namelist() or archive.testzip() is not None:
                raise ValueError(f"{artifact.name}: invalid Android library archive")
    except BadZipFile as exc:
        raise ValueError(f"{artifact.name}: invalid Android library archive") from exc


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("artifact", type=Path)
    parser.add_argument("sha256")
    args = parser.parse_args()
    try:
        verify(args.artifact, args.sha256)
    except (OSError, ValueError) as exc:
        parser.exit(1, f"{exc}\n")
