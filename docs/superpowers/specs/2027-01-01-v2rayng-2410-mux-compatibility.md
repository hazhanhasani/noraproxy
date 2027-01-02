# Nora Android: legacy Mux upgrade, safe migration boundary

The 2.4.10 / AndroidLibXrayLite 26.12.31 branch is a **draft**. The first
migration increment is an isolated planner, not an enabled storage migration.
Do not promote this branch until storage wiring, incompatible-profile UI,
backup restore and signed upgrade tests are complete.

## Verified engine semantics

Exact old AndroidLib pin 26.12.11 uses Xray Go revision 676eaf66f8f0;
the new 26.12.31 pin uses b1ed35bdafa1. Review the pinned upstream code
`app/proxyman/outbound/handler.go`, `infra/conf/xray.go`,
`infra/conf/vless.go`, `infra/conf/vmess.go`,
`proxy/vless/account.go`, and `proxy/vless/multiplex/client.go`.

- Legacy TCP 0..128 actually creates a 128-inner-connection pool; negative
  disables TCP. UDP negative bypasses; zero shares TCP; positive is separate.
  Both old pools reuse 1024. Old explicit UDP/443 reject ran even with disabled
  pools. New multiplex rejects negative pool sizes, zero TCP disables it,
  zero UDP shares positive TCP, and both zero normalize to nil (no rejection).
- Map only exact equivalents, preserve explicit new fields, never silently
  turn bypass into shared Mux or drop UDP/443 reject. An incompatible profile
  carries a local review reason, not an automatically altered network policy.
- XDrive always forces Mux; legacy skip/blank became reject, and new core
  independently forces TCP at least 128 and reuse 65535. Keep XDrive outcome
  distinct from exact migration. Its builder retains upstream forced behavior.
- New non-XDrive explicit TCP zero is distinct from a missing field; the
  overlay corrects the default-to-eight error and adds a real builder test.

## Storage and UX requirements before activation

Classifiers preserve original JSON trees and unknown fields. The restart-safe
store planner snapshots IDs and the original global Mux choices before writing and only marks completion after
all writes. It never rewrites new explicit fields or profiles added after an
interrupted snapshot. Invalid JSON is preserved; no raw credential or profile
content in logs. Original global preferences remain for recovery.

Wire the adapter inside the existing MMKV cross-process index lock; don't
modify indexes/order or transfer favorites. Fresh installs should not
inherit legacy prefs; old restored backups must run the same migration
before a service restart. Confirm partial-write recovery and restore using
actual disposable MMKV, not only mock storage. If migration is incomplete,
do not silently run an affected unconverted route using new defaults.

The review marker must survive profile editing/saving and re-import
reconciliation unless the user deliberately chooses a new supported pool
policy. The refresh planner indexes the exact old profile JSON (except
creation time and local Mux fields) plus its raw payload; it transfers only
identical local choices when no explicit new Mux is supplied. Different
choices on indistinguishable duplicates get an AMBIGUOUS_REFRESH review
marker. Wire this within the actual group replacement lock before payload
writes, so exact unchanged profiles keep favorite and measurement identity.
Do not log profile JSON or match by label/host alone. Exclude such profiles from automatic connection while retaining an
individual location row, with direct edit/review CTA, clear Persian reason
and actual mobile/TV handling. Do not silently drop a profile, bypass an
explicit UDP/443 rule, or hide review-only routes. Verify actual runtime
connection paths and fail-closed behavior before a release. This increment
does not yet connect the planner to MMKV or the UI.

## 14:25 Tehran increment (still draft)
The overlay now persists the review reason in the actual ProfileItem schema,
preserves it through the mobile and TV editor draft/saver paths, and refuses
outbound construction for a non-null reason before protocol dispatch. Regular
editing cannot implicitly clear the marker. It also integrates the refresh
planner into the upstream MMKV group replacement lock before payload writes,
using normalized ProfileItem JSON and exact raw payload identity. The real
Android fixture now reimports 156 synthetic profiles through the replacement
path and asserts that a local Mux policy survives the new GUID. This is staged
for hosted testing, not yet compiled/executed on an Android emulator. Existing
cancellation/ping/location assertions remain unchanged. Startup/restore
migration storage and explicit review UI are still unimplemented.

## Draft runtime migration and verification (2027-01-01)

The actual overlay now adds a bounded, strict private journal codec (version 1,
at most 20,000 distinct IDs, 4 MiB, strictly typed fields and no duplicate or
unknown fields). It snapshots the old choices before touching profile payloads,
syncs the journal first, preserves unknown JSON fields with raw profile writes,
syncs profiles before the completion marker, and retries with the recorded
choices. A corrupt journal blocks runtime configuration, never silently resets.
The profile index lock serializes migration, batch replacement and individual
deletion. Both Xray runtime and latency configuration entrypoints require the
migration. Startup invokes the migration before workers. Review-marked
outbounds remain nonlaunchable. The backup restore path takes a private
rollback capture before restoring a matching profile/settings/MAIN archive
and runs migration before restarting the service. A failed rollback retains
its private recovery copy and writes a blocking marker where possible.
Pinned MMKV 1.3.17 uses recursive cached per-instance file locks for restoration
(official Core/MMKV.cpp and InterProcessLock.cpp); the actual Android fixture
must still validate this integration, especially successful backup restore.
The existing 156-profile loopback test also checks preserved Mux fields after
a real group replacement. A separate disposable-Android instrumentation
method exercises real raw MMKV global values, migration/retry, unknown JSON,
corrupted-journal rejection at actual core entrypoints and a legacy backup
restore before the 156-profile fixture.

This branch is **not ready for merge or publication**. The private journal
and pure policy tests passed 23/23 under Kotlin 2.0.21/Gson 2.15.0; fresh
pinned prepared-source tests passed 191 (2 skipped), but the new instrumented
restore/migration and signed old-version upgrade have not run. Explicit review
must be visibly selectable and resolvable in both Mobile/TV editors, including
invalid and ambiguous legacy choices, individual review rows and exclusion
from all automatic selection/ping. Check bound startup time on large profiles,
backup rollback/crash handling, and all profile write paths. This branch is
still versioned as the published beta for build QA only; a unique future beta
version and new signed predecessor catalog are mandatory before release.
