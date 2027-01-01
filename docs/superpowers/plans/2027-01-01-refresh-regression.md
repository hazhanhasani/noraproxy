# Android cold refresh regression implementation plan

> **For agentic workers:** execute test-first with the existing isolated branch; verify on the disposable hosted emulator before claiming it passes.

**Goal:** Reproduce the reported 156-profile subscription refresh stall through the actual Android Locations and Subscription UI; verify the saved group survives a cancelled slow response and user-driven ping does not refresh the subscription.

**Architecture:** Use the ordinary debug APK and a separately built Android instrumentation APK (PR only) to seed 156 synthetic VLESS profiles in real MMKV, with a remote group pointed at a loopback-only HTTP fixture via adb reverse. The upstream `allowInsecureUrl` flag is scoped to this disposable seeded record; no production URL validation, TLS, signing, or APK release path is modified. An AVD runner drives real UI controls and verifies actual connection closure. A host socket fixture is independently tested on localhost.

**Constraints:** No provider URLs, credentials, actual user data, paid services, private remote routes, or changes to production code. No test fixture in public APKs. CI gates stay fail-closed. Test only debug build on disposable GitHub Actions emulator. Local shell does not have Android SDK; run full native Kotlin+AVD test in GitHub CI before merge.

## Tasks
- [ ] Host slow-server fixture test red → implement fixture → green. Verify actual socket termination from client abort, count each HTTP request and never listen beyond localhost.
- [ ] Test-only Kotlin seed `NoraRefreshFixtureTest.kt` in `src/androidTest` only under PR build; target debug app, require emulator, fresh disposable store; import via actual `AngConfigManager.importBatchConfig`, set selected group with `AppConfig.CACHE_SUBSCRIPTION_ID`, assert exact count. No production source hook.
- [ ] AVD test runner: start clean debug APK, dismiss permission/report prompts, finish setup and force-stop; seed instrumentation; configure reverse to localhost. On cold main launch wait for a real subscription request, switch to Locations, assert nonzero count/156 cached routes and cancellation visible; cancel and verify real socket closes, cached routes remain, no second request from navigation. Manual refresh must initiate a second request; cancel again. Manual ping becomes enabled and must not trigger subscription requests. Clean up adb reverse and uninstall afterward.
- [ ] Build/test instrumentation separately only on `pull_request` and upload test-only artifact distinct from debug APK. Add AVD matrix lane and workflow path trigger; verify Python static tests, all existing Python/Node tests and actual hosted CI. For a test red check on historical buggy UI use a test-only old source worktree; never revert production changes merely for testing.
- [ ] Keep stage separate from pending beta publication; don't modify main until beta completes and test review is green. Next stable promotion also requires verified beta APK hashes and signed predecessor gates.
