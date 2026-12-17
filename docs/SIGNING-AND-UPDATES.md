# NoraProxy: permanent signing and in-app updates

Production identity certificate SHA-256:

24:8E:68:ED:A1:32:90:80:C3:D0:52:52:39:2C:58:59:96:B0:14:28:0C:4A:38:04:11:B0:CB:3E:88:EE:9A:8A

This identity was created offline and is not committed in the public repo.
Keep at least two private backups and store its password separately.

## GitHub Actions Secrets (one time)

Go to Settings > Secrets and variables > Actions, and create:

| Name | Value |
|------|-------|
| NORA_KEYSTORE_BASE64 | Base64-encoded bytes of noraproxy-release.jks |
| NORA_SIGNING_STORE_PASSWORD | Store password from the private recovery document |
| NORA_SIGNING_KEY_ALIAS | Alias from the private recovery document |
| NORA_SIGNING_KEY_PASSWORD | Key password from the private recovery document |

Encode locally with base64 -w0 noraproxy-release.jks on Linux.
Never commit or paste any private signing material into README, Issues,
Pull Requests or application source.

## Producing signed APKs

- PR/push builds produce an ephemeral **debug test** APK only.
- Once Secrets have been configured, Actions > Build NoraProxy Native VPN >
  Run workflow creates a permanently signed APK artifact. Leave `publish_release`
  unchecked to build a signed test candidate without publishing it.
- Missing Secrets deliberately fail the release build; the workflow does not
  silently fall back to the debug key.
- Validate with apksigner and test real traffic before distribution.
- All future upgrades must use the same applicationId, certificate and a
  strictly increasing versionCode.

Users with debug-signed test builds may need one uninstall/reinstall when
moving to the first production signed release: different Android signatures
cannot update each other in place.

## Publishing and fetching new versions

A push to main that changes native build inputs runs signing and verification but
never publishes a release. A manual dispatch on main also builds a signed candidate
by default. Only an explicit `publish_release=true` dispatch publishes the verified
APK to GitHub Releases and attempts Telegram distribution. Feature-branch dispatches
can produce signed artifacts without publishing. A PR only builds disposable debug packages.

From 0.2.44 the release includes one standalone APK per supported ABI in addition
to the universal APK. All outputs have the same Play Store version code. The build
verifies the permanent certificate on every output before copying it byte for byte,
checking the native library directories and generating per-file SHA-256 manifests.

| Filename | Compatibility |
| --- | --- |
| NoraProxy-VERSION.apk | Universal, including older Nora updaters and the Telegram channel |
| NoraLite-VERSION-ABI.apk | arm64-v8a, armeabi-v7a, x86_64 or x86 |

Keep the NoraProxy- prefix exclusive to the universal APK. Updaters through
0.2.43 accept the first matching file in release order. The new updater prefers
the first supported ABI reported by Android and retains the universal fallback.
It checks matching asset URLs, length, SHA-256, application ID, increasing
versionCode and the installed signing certificate before staging the verified
file through Android PackageInstaller. Android requires installation confirmation.

## Release notes

Keep a complete Persian file at release-notes/vVERSION.fa.txt. It supplies the
release body and the offline history. The overlay aborts when the current notes
are absent. A fresh install records a baseline silently. For older installs with
no marker, the first upgrade uses package timestamps and opens the current notes.
Subsequent upgrades include all documented versions since the last acknowledgement.
The history stays available in Settings → Update. The Telegram caption remains
separately length-limited.

## Review

The PR workflow uses a disposable, offline Android emulator. It installs the
same debug build twice before first open to exercise the legacy unmarked-upgrade
path, then verifies relaunch, tab navigation, report opt-out, manual history and
a clean install. It does not test a real signed production upgrade or VPN traffic.
Telegram distribution is gated by the same explicit publication input; a normal push,
PR merge, or candidate build does not publish or announce a release.
