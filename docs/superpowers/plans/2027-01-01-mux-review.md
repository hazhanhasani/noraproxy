# Mux Review Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: use superpowers:executing-plans for test-first isolated steps.

**Goal:** Keep unresolved legacy profiles visible but inactive and allow safe explicit resolution on Android phone and TV.

**Architecture:** Pure policy shared by core and editors; staged draft decisions only clear the persisted marker on a validated save. Route presentation separates editable review entries from launchable routes; worker checks again before network operations.

**Tech Stack:** Kotlin, Compose, JUnit, MMKV, upstream overlay.

**Spec:** docs/superpowers/specs/2027-01-01-v2rayng-mux-review-editor.md

## Constraints
- Never silently replace unsupported values or enable transport for a marked profile.
- No new dependencies, paid infrastructure, unrelated release/version changes.
- Preserve exact existing subscription identity and tests.

## Tasks
- [ ] Unit-test explicit ranges, disabled pool semantics, XDrive, Vision, and unknown reason; implement pure config policy, reuse at core and editor boundaries.
- [ ] Test route ordering/search, quality count, stale favorites, no auto-connect and real worker skip; keep review rows visible with explicit editor affordance.
- [ ] Test editor draft round-trip, validation failure and ordinary edit marker retention, explicit acknowledgment, mobile and TV controls; preserve raw text and no accidental default.
- [ ] Prepare exact pinned upstream, run existing and new tests, Android emulator across mobile and TV plus signed upgrade. Keep draft until complete; review newer main before merge.
