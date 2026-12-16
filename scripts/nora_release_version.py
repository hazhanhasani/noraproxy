#!/usr/bin/env python3
"""Release-only numeric version policy shared by Android and Windows."""
import argparse
import re
import sys

CANONICAL = re.compile(r"(0|[1-9][0-9]*)\.([0-9])\.([0-9])", re.ASCII)
LEGACY = re.compile(r"(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)", re.ASCII)


def parts(version: str, *, legacy: bool = False) -> tuple[int, int, int]:
    match = (LEGACY if legacy else CANONICAL).fullmatch(version)
    if not match:
        raise ValueError(f"Invalid release version: {version!r}. Expected major.minor.patch with one digit each for minor and patch.")
    return tuple(map(int, match.groups()))


def next_version(version: str) -> str:
    major, minor, patch = parts(version, legacy=True)
    if patch < 9 and minor < 10:
        patch += 1
    elif minor < 9:
        minor, patch = minor + 1, 0
    else:
        major, minor, patch = major + 1, 0, 0
    return f"{major}.{minor}.{patch}"


def validate_release(tag: str, prefix: str, published: list[str]) -> None:
    if not tag.startswith(prefix):
        raise ValueError(f"Release tag must start with {prefix!r}")
    current = parts(tag[len(prefix):])
    for other in published:
        if not other.startswith(prefix):
            continue
        value = other[len(prefix):]
        if LEGACY.fullmatch(value) and parts(value, legacy=True) >= current:
            raise ValueError(f"Refusing release {tag}: already-published version {other} is not older.")


def main() -> None:
    cli = argparse.ArgumentParser(description=__doc__)
    sub = cli.add_subparsers(dest="command", required=True)
    next_cmd = sub.add_parser("next")
    next_cmd.add_argument("version")
    validate = sub.add_parser("validate")
    validate.add_argument("tag")
    validate.add_argument("--prefix", choices=["v", "windows-preview-v"], required=True)
    args = cli.parse_args()
    try:
        if args.command == "next":
            print(next_version(args.version))
        else:
            validate_release(args.tag, args.prefix, sys.stdin.read().splitlines())
    except ValueError as exc:
        cli.exit(1, f"{exc}\n")


if __name__ == "__main__":
    main()
