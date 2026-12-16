# NoraProxy version numbering

New official Android (v…) and Windows (windows-preview-v…) releases use
major.minor.patch with one decimal digit each for minor and patch. Major can
grow past 9. Examples: 0.1.9 → 0.2.0 and 0.9.9 → 1.0.0.

Run python scripts/nora_release_version.py next 0.1.9 for the next version.
The two platforms maintain independent release histories. Existing tags and
assets are immutable; builds or pull requests can still use a legacy version.

Before changing Android's displayed version, find the highest published stable
tag and its actual Android package versionCode. From v0.2.44, the first
valid higher candidate is v0.3.0; if anything newer has since shipped, use
that history instead. Do not republish or renumber older tags. Increase
Android versionCode strictly above the last installed predecessor, preserving
the existing ABI-specific monotonic upgrade scheme. Do not compute versionCode
from the new display-version digits. Run signed in-place upgrade and OTA
checks before publication.
