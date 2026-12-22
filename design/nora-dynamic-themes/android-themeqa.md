# Theme QA for Android: independent package

This is an opt-in review build, not a NoraProxy update and not a release workflow.
Its launcher says **NoraProxy Theme QA** and its package is
`app.noraproxy.themeqa`. Stable remains `app.noraproxy`. The QA package uses
a disposable Android debug signing home, never the official signing key;
it does not expose ads, OTA or production deep-link/share handlers. It has
its own sandbox. Do not enter real subscriptions or credentials in a QA APK.

## Build in a disposable checkout

1. Use the same checkout of pinned official upstream, JDK, Android SDK/NDK,
   native dependencies and verified core inputs as the
   [Android workflow](../../.github/workflows/native-vpn.yml), through
   the stage before “Apply NoraProxy standalone VPN overlay”. Do not run that
   overlay first and do not materialize any signing secrets. Use an isolated
   checkout, not a checkout that will later build an official release.
2. Run `python3 scripts/nora_themeqa.py --isolated-debug`. Collect the appropriate ABI's APK from
   `upstream/V2rayNG/app/build/outputs/apk/playstore/debug/`. The filename
   produced by upstream is not proof of package identity; verify the APK
   using the scenario below before delivering it.
3. No public release, OTA manifest, production signing, or Telegram post
   is part of this QA build.

## Verify both packages

Boot a fresh disposable Android 15 emulator and use public stable Android APK
bytes as the baseline, without copying profiles or credentials into the test:

```bash
python3 scripts/nora_themeqa_emulator.py \
  --emulator emulator-5554 \
  --aapt "$ANDROID_HOME/build-tools/37.0.0/aapt2" \
  --apksigner "$ANDROID_HOME/build-tools/37.0.0/apksigner" \
  --baseline-apk /path/to/official-baseline.apk \
  --qa-apk /path/to/qa-x86_64.apk
```

This checks package IDs, APK signature separation, QA permissions, both
launcher starts, and unchanged baseline install metadata, data directory and
APK bytes. It does not claim to verify a physical phone, VPN coexistence, or
that individual profiles in a signed baseline are byte-for-byte unchanged.
For visual QA, compare the ordinary calendar fallback and explicitly accept
or deny the **Theme QA** only approximate-location prompt. Live weather is not
enabled by this package. The app does not directly transfer its location fix.
