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



# Android's updater accepts the same bounded numeric components and beta suffix.
# Stable ranks above every beta of the same version; beta never replaces stable.
ANDROID_VERSION = re.compile(r"(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})\.(0|[1-9][0-9]{0,2})(?:-beta\.([1-9][0-9]{0,8}))?", re.ASCII)


def android_version(version: str) -> tuple[int, int, int, int]:
    match = ANDROID_VERSION.fullmatch(version)
    if not match:
        raise ValueError(f"Invalid Android version: {version!r}")
    major, minor, patch, beta = match.groups()
    return int(major), int(minor), int(patch), int(beta) if beta else 2_147_483_647


def validate_android_release(tag: str, channel: str, published: list[str]) -> None:
    if channel not in ("stable", "beta") or not tag.startswith("v"):
        raise ValueError("Invalid Android release channel or tag")
    current = android_version(tag[1:])
    parts(tag[1:].split("-beta.", 1)[0])
    if (current[-1] != 2_147_483_647) != (channel == "beta"):
        raise ValueError("Android release channel must match the APK version")
    for other in published:
        if other.startswith("v") and ANDROID_VERSION.fullmatch(other[1:]):
            if android_version(other[1:]) >= current:
                raise ValueError(f"Refusing release {tag}: already-published version {other} is not older.")


def main() -> None:
    cli = argparse.ArgumentParser(description=__doc__)
    sub = cli.add_subparsers(dest="command", required=True)
    next_cmd = sub.add_parser("next")
    next_cmd.add_argument("version")
    validate = sub.add_parser("validate")
    validate.add_argument("tag")
    validate.add_argument("--prefix", choices=["v", "windows-preview-v"], required=True)
    android = sub.add_parser("validate-android")
    android.add_argument("tag")
    android.add_argument("--channel", choices=["stable", "beta"], required=True)
    args = cli.parse_args()
    try:
        if args.command == "next":
            print(next_version(args.version))
        elif args.command == "validate-android":
            validate_android_release(args.tag, args.channel, sys.stdin.read().splitlines())
        else:
            validate_release(args.tag, args.prefix, sys.stdin.read().splitlines())
    except ValueError as exc:
        cli.exit(1, f"{exc}\n")


if __name__ == "__main__":
    main()
