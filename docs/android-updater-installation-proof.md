# Android updater installation handoff

The known public Android 0.3.4 failure reached the Android 15 installer after
validating the APK and accepting install-source permission. The hosted
[reproduction](https://github.com/hazhanhasani/noraproxy/actions/runs/50912361743/job/157160002845)
observed a committed NoraProxy session followed by Android blocking the
background callback Activity. A checksum, signer, ABI, or version failure was
not observed in that reproduction.

The replacement delivers status only to an explicit non-exported broadcast
receiver. It keeps an expiring pending confirmation in process memory, accepts
only an exact tracked session and opaque callback token, and resolves a
session-scoped system installer target. It rebuilds the launch Intent without
arbitrary payload, flags, data or extras. No activity is opened by the
receiver. The visible app's **Continue installation in Android** button opens
Android's confirmation, which must still be approved separately; neither the
callback nor the button is recorded as successful installation. The existing
download checks and PackageInstaller USER_ACTION_REQUIRED remain in force.

A killed process cannot restore the pending OS Intent from storage. A private
journal records only the old own session ID and whether confirmation was
already opened. A recovered unpresented session can be abandoned and staged
again; a presented, still-owned session is not forcibly abandoned or duplicated.
In the same process, canceling an unpresented request does not delete the
verified download; a retry validates it again before staging.

## Hosted acceptance before release claims

The historical public 0.3.4 → public 0.3.5-beta.1 test can reproduce the old
callback, but cannot exercise fixed **source** updater code. On an isolated
Android 15 runner, use the fixed updater built as an older fixture and a
higher, same-package, same-certificate APK fixture. A protected release lane
may provide a private signed old fixture with the already-published version
name/code and use the exact public signed Beta while the feed
still offers it. Do not upload the privately signed old fixture as a public
artifact. If the public feed has moved on, use a test-only controlled HTTPS
fixture build, not a production endpoint override or a TLS/checksum bypass.
The fixture doesn't replace exact predecessor upgrade/retention checks in
the signed release gate.

1. Install only the old fixed-source fixture on a fresh disposable emulator.
   Seed only synthetic profiles/settings if checking retention.
2. Open Settings → App update. Use the actual app to resolve/download the
   matching target and require its own verification to expose the Install action.
3. Without granting install-source rights through adb, accept the Android
   settings control, return, and stage the installation. Verify the app shows
   Continue while the old version remains installed, with no unsolicited OS
   dialog and no Android background-launch rejection.
4. Tap Continue; confirm Android's own Install/Update dialog. Accept it and
   prove the package's first-install metadata, app UID, fixture data and
   actual installed APK checksum/version. This is separate from adb sideload
   acceptance, which does not establish in-app OTA.
5. Exercise decline, duplicate clicks, Beta opt-out before Continue, moving
   the app to the background, and killing/reopening the app before Continue.
   No automatic OS approval, stale Activity launch, second install session or
   false success is acceptable.

Host policy tests and the Android app build are necessary but are not an
on-device install/consent proof. Failure codes and fixed stage labels only
should be retained; do not dump callback Intents, installer messages or APK data.
