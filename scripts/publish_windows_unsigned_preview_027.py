#!/usr/bin/env python3
"""Publish only the two same-run, accepted, canonical 0.2.7 unsigned setup files."""
import hashlib
import json
import os
import re
import subprocess
import sys
import tempfile
from pathlib import Path

REPO = "hazhanhasani/noraproxy"
TAG = "windows-preview-v0.2.7"
FILES = ("NoraProxy-Setup-0.2.7-win-x64.exe", "NoraProxy-Xray-Setup-0.2.7-win-x64.exe")


def require(ok, message):
    if not ok:
        raise ValueError(message)


def sha(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def verify_files(root, expected):
    names = {name for f in FILES for name in (f, f + ".sha256")}
    require({p.name for p in root.iterdir()} == names, "unexpected artifact inventory")
    for filename, digest in zip(FILES, expected, strict=True):
        f, side = root / filename, root / (filename + ".sha256")
        require(all(p.is_file() and not p.is_symlink() for p in (f, side)) and f.stat().st_size > 0,
                "unexpected artifact type")
        require(sha(f) == digest and side.read_bytes() == f"{digest}  {filename}\n".encode("ascii"),
                f"acceptance checksum mismatch: {filename}")


def gh(*args):
    return subprocess.check_output(["gh", *args], text=True)


def validate_releases(history):
    require(isinstance(history, list) and all(isinstance(page, list) for page in history), "bad release API data")
    releases = [release for page in history for release in page]
    require(not any(release["tag_name"] == TAG for release in releases), "existing release (including drafts)")
    newest_candidates = [release["tag_name"] for release in releases if not release["draft"]]
    subprocess.run([sys.executable, "scripts/nora_release_version.py", "validate", TAG, "--prefix",
                    "windows-preview-v"], input="\n".join(newest_candidates), text=True, check=True)


def verify_tag(commit):
    ref = json.loads(gh("api", f"repos/{REPO}/git/ref/tags/{TAG}"))
    require(ref["ref"] == f"refs/tags/{TAG}" and ref["object"]["type"] == "commit"
            and ref["object"]["sha"] == commit, "release tag no longer points at accepted commit")


def publish(root, expected, commit):
    verify_files(root, expected)
    base = f"repos/{REPO}"
    validate_releases(json.loads(gh("api", "--paginate", "--slurp", f"{base}/releases?per_page=100")))
    existing = json.loads(gh("api", f"{base}/git/matching-refs/tags/{TAG}"))
    require(isinstance(existing, list) and not any(x["ref"] == f"refs/tags/{TAG}" for x in existing),
            "existing release tag")
    # Exclusive creation; any race, API failure, or prior tag stops here.
    created = json.loads(gh("api", "--method", "POST", f"{base}/git/refs",
                            "-f", f"ref=refs/tags/{TAG}", "-f", f"sha={commit}"))
    require(created["ref"] == f"refs/tags/{TAG}" and created["object"]["sha"] == commit, "wrong tag target")
    gh("release", "create", TAG, "--repo", REPO, "--draft", "--verify-tag", "--prerelease", "--latest=false",
       "--title", "NoraProxy Windows 0.2.7 • Unsigned Preview (x64)",
       "--notes-file", "desktop/windows/windows-preview-v0.2.7.md")
    gh("release", "upload", TAG, *[str(p) for p in sorted(root.iterdir())], "--repo", REPO)
    with tempfile.TemporaryDirectory() as download:
        gh("release", "download", TAG, "--repo", REPO, "--pattern", "*", "--dir", download)
        verify_files(Path(download), expected)
    verify_tag(commit)
    # No automatic delete, rollback or reuse of the tag/draft on a failure.
    gh("release", "edit", TAG, "--repo", REPO, "--draft=false", "--prerelease", "--latest=false")
    final = json.loads(gh("api", f"{base}/releases/tags/{TAG}"))
    require(final["tag_name"] == TAG and final["draft"] is False and final["prerelease"] is True,
            "public prerelease readback did not confirm")
    expected_assets = {p.name: "sha256:" + sha(p) for p in root.iterdir()}
    require(len(final["assets"]) == len(expected_assets) and
            {asset["name"]: asset["digest"] for asset in final["assets"]} == expected_assets,
            "public release asset digest readback differs")
    verify_tag(commit)
    print(final["html_url"])


def main():
    require(os.environ.get("GITHUB_REPOSITORY") == REPO and os.environ.get("GITHUB_REF") == "refs/heads/main"
            and os.environ.get("GITHUB_EVENT_NAME") == "workflow_dispatch"
            and os.environ.get("CONFIRM_UNSIGNED_PREVIEW") == TAG
            and os.environ.get("APPROVE_UNSIGNED_PREVIEW") == "true", "explicit canonical manual approval missing")
    expected = os.environ.get("PER_USER_SHA256", ""), os.environ.get("COMBINED_SHA256", "")
    require(all(re.fullmatch(r"[a-f0-9]{64}", digest) for digest in expected) and expected[0] != expected[1],
            "missing or non-distinct acceptance job hashes")
    commit = os.environ.get("GITHUB_SHA", "")
    require(re.fullmatch(r"[a-f0-9]{40}", commit), "invalid release commit")
    publish(Path(sys.argv[1]), expected, commit)


if __name__ == "__main__":
    main()
