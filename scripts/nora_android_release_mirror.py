"""Generate a small public-only Android feed from authenticated official GitHub release metadata."""
import datetime as dt
import json
import re
import sys
from pathlib import Path

PREFIX = "https://github.com/hazhanhasani/noraproxy/releases/download/"
MAX_APK = 200 * 1024 * 1024
TAG = re.compile(r"v(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})(?:-beta\.([1-9][0-9]{0,8}))?")
DIGEST = re.compile(r"sha256:[0-9a-f]{64}")
ABIS = ("arm64-v8a", "armeabi-v7a", "x86", "x86_64")


def asset_record(source, tag, name):
    size = source.get("size")
    limit = 4096 if name.endswith(".sha256") else MAX_APK
    minimum = 1 if name.endswith(".sha256") else 1_000_000
    if (source.get("state") != "uploaded" or type(size) is not int or
            not minimum <= size <= limit or
            source.get("browser_download_url") != PREFIX + tag + "/" + name):
        raise ValueError("Invalid public Android asset")
    result = {"name": name, "size": size, "state": "uploaded",
              "browser_download_url": PREFIX + tag + "/" + name}
    digest = source.get("digest")
    if digest is not None:
        if not isinstance(digest, str) or not DIGEST.fullmatch(digest):
            raise ValueError("Invalid public Android asset digest")
        result["digest"] = digest
    return result


def release_record(source):
    tag = source["tag_name"]
    version = tag[1:]
    names = [f"NoraProxy-{version}.apk"] + [f"NoraLite-{version}-{abi}.apk" for abi in ABIS]
    assets = source.get("assets")
    if not isinstance(assets, list):
        raise ValueError("Missing public Android assets")
    output = []
    for apk in names:
        for name in (apk, apk + ".sha256"):
            matches = [a for a in assets if isinstance(a, dict) and a.get("name") == name]
            if len(matches) != 1:
                raise ValueError("Missing or duplicate public Android asset")
            output.append(asset_record(matches[0], tag, name))
    body = source.get("body")
    if body is None:
        body = ""
    if not isinstance(body, str) or len(body) > 16000:
        raise ValueError("Invalid public Android release notes")
    return {"tag_name": tag, "prerelease": source["prerelease"], "draft": False,
            "assets": output, "body": body}


def catalog(feed, generated_at):
    if not isinstance(feed, list):
        raise ValueError("Expected public releases list")
    tracks = {False: [], True: []}
    seen = set()
    for entry in feed:
        if not isinstance(entry, dict) or entry.get("draft") is not False:
            continue
        tag = entry.get("tag_name")
        match = TAG.fullmatch(tag) if isinstance(tag, str) else None
        if not match:
            continue
        beta = match.group(4) is not None
        if entry.get("prerelease") is not beta:
            continue
        if tag in seen:
            raise ValueError("Duplicate public Android release tag")
        seen.add(tag)
        core = tuple(int(match.group(i)) for i in (1, 2, 3))
        order = core + (int(match.group(4)) if beta else 1_000_000_000,)
        tracks[beta].append((order, entry))
    if not tracks[False]:
        raise ValueError("No complete public stable Android release")
    output = []
    for entries in tracks.values():
        for index, (order, entry) in enumerate(sorted(entries, key=lambda x: x[0], reverse=True)[:5]):
            try:
                output.append((order, release_record(entry)))
            except ValueError:
                # The newest public release on a track must be complete.
                # Historical releases may predate the current five-asset catalog.
                if index == 0:
                    raise
    return {"schema": 1, "generated_at": generated_at,
            "releases": [item for _, item in sorted(output, key=lambda x: x[0], reverse=True)]}


def main():
    raw = json.load(sys.stdin)
    if isinstance(raw, list) and all(isinstance(page, list) for page in raw):
        raw = [item for page in raw for item in page]
    stamp = dt.datetime.now(dt.timezone.utc).isoformat(timespec="seconds").replace("+00:00", "Z")
    output = catalog(raw, stamp)
    destination = Path(sys.argv[1])
    payload = json.dumps(output, ensure_ascii=False, separators=(",", ":")) + "\n"
    if len(payload.encode("utf-8")) > 2_097_152:
        raise ValueError("Public release catalog is too large")
    destination.write_text(payload, encoding="utf-8")
    print("Validated public Android releases:", ", ".join(item["tag_name"] for item in output["releases"]))


if __name__ == "__main__":
    main()
