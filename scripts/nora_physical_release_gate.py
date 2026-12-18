#!/usr/bin/env python3
"""Require a deliberate choice for the physical OpenVPN stable-release gate."""
import argparse
from pathlib import Path


UNVERIFIED_NOTE = (
    "**وضعیت OpenVPN روی گوشی واقعی: تأیید نشده.** ورود کانفیگ واقعی، "
    "برقراری تونل و عبور ترافیک روی گوشی برای همین بیلد هنوز تأیید نشده‌اند. "
    "این نتیجه با تست ساخت یا ارتقای شبیه‌ساز جایگزین نمی‌شود."
)


def release_notes(status: str, acknowledged: str, notes: str) -> str:
    if not notes.strip():
        raise ValueError("Release notes are empty.")
    if status == "failed":
        raise ValueError("Physical OpenVPN failed on this build. Stable release is blocked.")
    if status == "passed":
        return notes
    if status != "unverified":
        raise ValueError("Unexpected physical OpenVPN status. Stable release is blocked.")
    if acknowledged != "true":
        raise ValueError("Physical OpenVPN unverified; explicit stable approval is required.")
    return UNVERIFIED_NOTE + "\n\n" + notes


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--status", required=True)
    parser.add_argument("--acknowledged", required=True)
    parser.add_argument("--notes", required=True, type=Path)
    parser.add_argument("--output", required=True, type=Path)
    args = parser.parse_args()
    try:
        output = release_notes(args.status, args.acknowledged, args.notes.read_text(encoding="utf-8"))
    except ValueError as exc:
        parser.error(str(exc))
    args.output.write_text(output, encoding="utf-8")


if __name__ == "__main__":
    main()
