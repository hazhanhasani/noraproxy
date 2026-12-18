"""Verify one frozen prior NoraProxy Review workflow artifact, without running it."""

import argparse
import hashlib
import pathlib
import re
import shutil
import stat
import tempfile
import zipfile

SETUP = "NoraProxy-Xray-Combined-Review-win-x64.exe"
MANIFEST = SETUP + ".sha256"
MAX_BYTES = 400 * 1024 * 1024
PRIOR = {
    # GitHub Actions artifact ZIP SHA-256, not the inner installer hash.
    17159722803: "c76279de384b7e2d1d2a957f11bfe6d46a8adcbb1284d4fd8ecbbd7055e266d2",
    17229505957: "15b79f50873b0549d78a11954c5ed146cf9b2a13fa15f49a1a57037c5a1195a4",
}


def digest_file(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def extract_verified(path, expected, output):
    if not re.fullmatch(r"[a-f0-9]{64}", expected):
        raise ValueError("Invalid reviewed archive pin.")
    if not path.is_file() or path.is_symlink() or not (0 < path.stat().st_size <= MAX_BYTES):
        raise ValueError("Prior archive exceeds size/type restrictions.")
    if digest_file(path) != expected:
        raise ValueError("Prior archive does not match the reviewed SHA-256.")
    with zipfile.ZipFile(path, "r") as archive:
        entries = archive.infolist()
        if len(entries) != 2 or {entry.filename for entry in entries} != {SETUP, MANIFEST}:
            raise ValueError("Prior archive contains unexpected paths or duplicates.")
        if any((entry.flag_bits & 1) or entry.is_dir() or
               stat.S_IFMT(entry.external_attr >> 16) not in (0, stat.S_IFREG) for entry in entries):
            raise ValueError("Prior archive contains an unsupported file type.")
        installer = archive.getinfo(SETUP)
        manifest = archive.getinfo(MANIFEST)
        if not (0 < installer.file_size <= MAX_BYTES and 0 < manifest.file_size <= 512):
            raise ValueError("Prior package exceeds size limits.")
        line = archive.read(manifest).decode("ascii")
        match = re.fullmatch(r"([0-9a-f]{64})[ \t]+\*?" + re.escape(SETUP) + r"\r?\n?", line)
        if not match:
            raise ValueError("Invalid prior installer SHA-256 manifest.")
        with tempfile.TemporaryDirectory(prefix="nora-prior-review-", dir=output.parent) as staged:
            candidate = pathlib.Path(staged) / SETUP
            with archive.open(installer, "r") as content, candidate.open("xb") as target:
                shutil.copyfileobj(content, target)
            if candidate.stat().st_size != installer.file_size or digest_file(candidate) != match[1]:
                raise ValueError("Prior installer does not match the checksum in the pinned archive.")
            output.mkdir()
            return candidate.replace(output / SETUP)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("artifact", type=int, choices=sorted(PRIOR))
    parser.add_argument("zip", type=pathlib.Path)
    parser.add_argument("output", type=pathlib.Path)
    options = parser.parse_args()
    print(extract_verified(options.zip, PRIOR[options.artifact], options.output))


if __name__ == "__main__":
    main()
