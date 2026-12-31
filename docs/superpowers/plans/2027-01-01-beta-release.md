# NoraProxy signed beta release Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: use superpowers:executing-plans.

**Goal:** Publish 0.4.0-beta.1 only to opted-in users after the existing signed acceptance gates.
**Architecture:** Reuse the production certificate, exact signed predecessor fixtures and APK/checksum proof, with an explicit beta/stable publication channel. Both channels use the same source; stable promotion requires a higher code and a pinned beta predecessor.
**Tech stack:** Python release policy, GitHub Actions, Kotlin Android.

- [ ] Add failing beta-ordering, predecessor and proof tests; reject unknown beta lanes and channel mismatches.
- [ ] Support canonical beta in the Android build version extraction and release proof, preserving stable validation and Windows policy.
- [ ] Pin exact 0.3.9 Full/Lite SHA256 and previous beta fixtures. Set version 0.4.0-beta.1 and code 4000261; preserve Persian notes.
- [ ] Require explicit beta channel for prerelease publication, --prerelease --latest=false, no automatic Telegram post; stable stays an explicitly dispatched release.
- [ ] Re-run Python/Node tests and PR Android emulator/native suites; review changes and integrate verified location/theme branches.
- [ ] Run same-commit signed main acceptance with public predecessor checks before any release; verify GitHub/OTA metadata and assets. Do not waive tests or claim a physical device pass.
