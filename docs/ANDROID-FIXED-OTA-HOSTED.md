# Hosted Android OTA confirmation check (not a release job)

The fixed app should open Android’s confirmation only after the visible Continue action, never from a background callback. This harness tests that distinction; an adb update does not count.

## Supply an approved fixed-source fixture

Run this only in the repository's existing trusted Android signing boundary, on a
GitHub-hosted disposable x86_64 emulator (Android 15/API 35 or Android 16/API 36).
Use a reviewed, allowlisted commit that contains the production
`NoraInstallResultReceiver`/foreground Continue implementation and this harness.
Do not execute secret-bearing code from PRs, forks, or arbitrary refs. Do not send,
upload, or publish the fixture. The harness must be run while the public Release
API still offers the exact pinned `0.3.5-beta.1`; a superseding feed must block it,
not switch to arbitrary assets. No system time, URL, TLS, checksum, signing or
updater-verifier override is allowed.

1. Stage the reviewed fixed source with the existing Android workflow. Ensure
   the private debug fixture's pre-split Gradle inputs are
   `versionName = "0.3.4"` and `versionCode = 253`. These are already the inputs
   at 1af5434; if the next stable version has been bumped, change **only the
   temporary staged Gradle file** in a private fixture checkout. Do not change
   version inputs for the eventual stable package.
2. Reuse the repository's ordinary protected signing setup
   (`scripts/enable_release_signing.py`) inside its existing trusted job;
   do not read, duplicate, export or log keys. Build
   `:app:assemblePlaystoreDebug` with that configuration, choose just the
   x86_64 APK, and keep it in `RUNNER_TEMP`. Standard existing verification
   expects `0.3.4-dev` / Android versionCode `4000253` and the permanent signer.
   Abort if the expected safe build inputs, signer or x86_64-only APK are absent.
3. Start a newly created AVD, allow Internet only for the existing GitHub update
   path and keep both the app and OS package confirmation visible. Fix screen
   density at 420 and size at 1080x2340 for consistency with other UI tests;
   use an English device setup for the OS Allow-from-this-source/Update buttons.
   Do not grant the install-source app-op via adb, inject a successor APK, or
   preinstall any NoraProxy version.
4. In the **same job**, with the approved fixed commit checked out, run:

```bash
export ANDROID_SERIAL=emulator-5554
test "$GITHUB_SHA" = "$APPROVED_FIXED_SOURCE_SHA"
test -n "$PRIVATE_FIXED_X86_64_FIXTURE"
python3 -B -m unittest discover -s tests -p test_nora_fixed_ota_smoke.py
python3 -u scripts/nora_fixed_ota_smoke.py \
  --fixture "$PRIVATE_FIXED_X86_64_FIXTURE" \
  --fixture-sha256 "$(sha256sum "$PRIVATE_FIXED_X86_64_FIXTURE" | cut -d' ' -f1)" \
  --source-sha "$APPROVED_FIXED_SOURCE_SHA" \
  --apksigner "$ANDROID_HOME/build-tools/37.0.0/apksigner"
```

A successful run proves exact fixed-source installed bytes on entry, an actual new
Android install-source permission round trip, no approval window before visible
Continue, a separate user action in the real OS confirmation, and the exact
public successor's installed SHA-256/versionCode with the original installation UID
and timestamps. A failure is an acceptance blocker, not a basis to relax package
validation. If the test artifact is off-device/historical or cannot be tied to the
same protected builder, do not set its expected digest by hand. This test is
separate from signed-produced stable predecessor/retention proof and does not
publish, generate a publish receipt, or attest to MIUI/new hardware behavior.
