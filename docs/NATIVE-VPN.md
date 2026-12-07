# Native VPN integration (NoraProxy v0.2.39)

## Product promise

The user's phone connects through **NoraProxy itself**, using Android VPN permission and the Xray core. V2Box and v2rayNG are not required, opened, or invoked at runtime. This replaces the earlier selector-only v0.1.0 architecture.

## Runtime pipeline

    seller subscription / private noraproxy://setup invitation
          |
    original v2rayNG import and subscription updater
          |
    native MMKV profile repository
          |
    NoraRouteSelector (best known delay; one profile per country)
          |
    NoraProxy home Connect button -> original MainAction.SelectServer
          |
    original MainActivity -> VpnService.prepare -> LauncherManager
          |
    CoreVpnService + Xray native libv2ray + hev tunnel
          |
    Android TUN routing / encrypted tunnel / traffic

The NoraProxy overlay replaces the upstream phone home presentation at build time. The built-in Android TV presentation and upstream VPN service, config manager, and tunnel implementation remain upstream. The runtime is reproducibly pinned at the latest v2rayNG master commit [37f3b51615675294e1f7e76a0f2a2fd53f9a53fb](https://github.com/2dust/v2rayNG/commit/37f3b51615675294e1f7e76a0f2a2fd53f9a53fb), on the 2.4.5 source line. It includes the 2.4.5 pre-release feature set, subsequent upstream fixes, parser test coverage added on 2026-12-07 and the AGP 9.5.3 build-tool update.

The Gradle app namespace remains com.v2ray.ang for source compatibility, but package/applicationId is **app.noraproxy**, branded launcher label and icon **NoraProxy**. The built app is self-contained.

## Server selection

NoraRouteSelector reads profile GUIDs and real delay values from upstream MMKV. Positive delay is measured, zero means unknown (not 0 ms), negative means test failure. Measured nodes rank first, then unknown nodes, then failed nodes. Per-country deduplication takes the best node in that country; all other same-country configs stay internally available. Pressing Connect activates the desired route, and the underlying MainActivity uses the original Android VPN permission flow.

Native RealPing runs after an eligible foreground subscription refresh and when the user explicitly requests a ping. Nora Smart Core also checks the active route every three minutes only while the app is visible and the VPN is connected. It keeps a bounded local history by physical transport (Wi-Fi/cellular/Ethernet), scores median latency, jitter and packet loss, and uses a confidence blend so a new route can still win on a fresh measurement. Automatic failover requires the configured 2–4 independent negative native probes, a positive tested alternative, the preferred country when one is selected, no manual-selection priority window and a configurable 1–10 minute cooldown. A network change invalidates in-flight probe evidence. No hidden background polling or silent speed-only restarts are used.

## NoraProxy Quick Settings tile and Android shortcuts (v0.2.39)

The upstream Android `QSTileService` remains the toggle implementation. The build overlay changes only its system-facing identity: the tile uses NoraProxy's monochrome `nora_status` vector and the fixed `NoraProxy` label in every locale. Its click handler still calls upstream `LauncherManager.startServiceFromToggle` while inactive and `LauncherManager.stopService` while active; upstream service broadcasts continue to refresh the tile state. No second VPN engine, duplicate connection state, or separate profile store is introduced.

The four upstream dynamic shortcuts (switch, scan, start and stop) are also retained. Their hard-coded upstream `targetPackage` is rewritten to `app.noraproxy` for Play Store and `app.noraproxy.fdroid` for F-Droid. The F-Droid-specific app label is also changed from the upstream override to NoraProxy; CI fails if any shortcut or label points to the original upstream identity. The home-screen widget, boot receiver and Tasker integration remain native upstream entry points and are included in the device acceptance matrix.

**One-time setup:** open NoraProxy, add/select a usable profile, choose VPN mode, and approve Android's VPN permission request from the app. Then open Android Quick Settings, tap Edit, and drag **NoraProxy** into the active tiles. Android does not allow the tile to silently grant first-use VPN consent; after the one-time setup, tapping the tile starts or stops the existing connection without opening NoraProxy's main screen. The tile follows the app's currently selected profile and connection mode.

The full protocol, transport, DNS, routing, subscription, backup, root-mode and Android integration inventory is maintained in [V2RAYNG-FEATURE-AUDIT.md](V2RAYNG-FEATURE-AUDIT.md). Device verification requirements are in [UPSTREAM-ANDROID-PARITY.md](UPSTREAM-ANDROID-PARITY.md). Smart Core scoring, monitoring boundaries, subscription alerts and privacy-safe diagnostics are documented in the same feature audit.

## Reseller safety

One shared APK works with private customer-issued subscriptions. A private seller deep link contains the seller name and a HTTPS URL. Seller branding is a local display preference. This is **not** server-side tenant isolation, white-label distribution, or an account system. A customer should only be handed their own token, never the reseller's master URL.

Do not log credentials; minimize HTTP redirects and secret propagation. Remote subscription URLs can be bearer tokens, and deep links should only be sent privately. Production requires opaque one-time invitation exchange and tenant ownership enforcement.

## Build prerequisites

- Official v2rayNG and its git submodules checked out to upstream/
- Android SDK 37 + NDK 30.0.16248370
- JDK 21 and the upstream Gradle wrapper
- Upstream-matched libv2ray.aar from AndroidLibXrayLite tag

Run scripts/prepare_native_vpn.py, then the upstream Gradle playstore debug build. CI executes these tasks and uploads the native APK after success.

## Acceptance before commercial distribution

1. Native CI green with a real Xray AAR and hev tunnel bundled
2. Fresh Android installation: import HTTPS subscription and grant VPN permission
3. Confirm traffic exits through chosen server, verify DNS and IPv6 behavior
4. Validate VLESS Reality/XTLS, VMess, Trojan, Shadowsocks and subscription refresh
5. Test real latency signals on multiple cellular/Wi-Fi providers
6. Verify disconnect, background, screen lock and network handover on real phones
7. Confirm signing identity, version upgrades, GPL attribution and supported dependency license notices

No production readiness claim until all of these succeed.


## Automatic verified OTA release workflow (v0.2.3+)

A successful `main` native build now publishes the fixed-signature Universal APK
and companion `.apk.sha256` to GitHub Releases automatically. The version and
asset names are extracted from the actual overlaid Gradle `versionName`, never
hand-maintained in the workflow. A build cannot publish unless its APK's signing
certificate matches the pinned production fingerprint and SHA-256 check succeeds.

- Publish only from `main`, after all build/signature verification steps succeed.
- If the same version already exists, leave its assets immutable and succeed without republishing.
- Reject an older version than a published stable version.
- For each intended update, increase both `versionName` and `versionCode` in
  `scripts/prepare_native_vpn.py` before pushing to main.
- Releases are distributed through `/releases/latest` and the APK stays inside
  Android app-private storage until explicit user-approved installation.
- The updater validates SHA-256, package ID, signing certificate and increasing
  version code. If GitHub omits `asset.digest`, the updater reads the matching
  published `.apk.sha256` asset; never skip checksum verification.

Build success does not replace actual Android-device VPN, navigation, updater,
and reseller subscription testing prior to wider production rollout.


## MIUI/Android native in-app installation fix (v0.2.5)

The updater still downloads APK bytes in NoraProxy's private storage and checks:
GitHub release SHA-256, APK package ID, versionCode monotonicity, and matching
installed signing certificate. Just before install, it repeats SHA-256 and APK
package/signature verification.

NoraProxy now uses Android's `PackageInstaller.Session` rather than sending a
`FileProvider` URI to Xiaomi's package installer with `ACTION_VIEW`.
The verified APK is streamed into a full-install session and fsynced. A
non-exported `NoraInstallResultActivity` receives status callbacks via an
explicit mutable activity PendingIntent; on `STATUS_PENDING_USER_ACTION`
it opens Android's official user-confirmation UI. Android's unknown-source
permission is still required and install consent is never skipped.

The activity shows a visible error message if the system installer reports a
failure or rejects confirmation. Device-specific installation behavior still
requires manual testing on MIUI/HyperOS hardware.

## Subscription groups, QR gallery and usage (v0.2.7)

The subscription tab exposes the pinned upstream Subscription Manager for group creation,
renaming, deleting and per-group URLs, including local-only groups with empty URLs.
NoraProxy's own main UI displays the groups, switches the selected group in the
upstream MainViewModel, and calls MainAction.SelectServer with an actual GUID from
that group. Location deduplication and real latency tests are scoped to the group.

Both multiline raw node links and HTTPS subscriptions use the upstream
AngConfigManager import path. QR scanning uses upstream CameraX; gallery images
use Android's content picker and are decoded at reduced resolution in a worker.
Decoding failures do not alter existing subscriptions.

Remaining traffic and expiry come only from the optional subscription-userinfo
response header. HTTP requests use HTTPS, disabled redirects, bounded timeouts,
no private IP literals, and no token logging. Missing data is shown as unknown;
raw configurations do not include account balances. Quota data is held in memory
and refreshed on subscription tab entry/explicit refresh, not downloaded constantly.

The pinned upstream VPN service, native Xray runtime, authorization flow and
Tapsell interstitial implementation are unchanged.

## NoraProxy-only subscription management (v0.2.8)

The `Subscriptions` screen remains within the native NoraProxy dark theme.
Editing uses branded Compose dialogs and persists directly to the upstream
MMKV subscription model, while retaining existing profiles. Removal requires
a confirmation and is disabled while connected. No v2rayNG light-themed
`SubSettingActivity` is opened from the native NoraProxy tab.

Human-facing volume and expiry labels are rendered in Persian digits and units
to prevent RTL/LTR reordering. Missing metadata is never treated as zero usage
or an unlimited account. The actual VPN backend and pinned upstream repository
are unchanged.

## Single subscription import entry (v0.2.9)

The branded group editor now edits **only the group name**, keeping its previously
stored subscription URL, UUID, server list and auto-update policy intact.
Users paste one HTTPS subscription URL or one/multiple raw proxy URIs in the
**Add to selected group** section; camera scanning, gallery QR, clipboard and
local file import all use the same routing logic.

A subscription URL updates the *selected group's* subscription record, then
asks upstream to refresh that group. This avoids creating a second "import sub"
group via the upstream generic batch-import path. Raw nodes remain within a
local-only group. Mixed URL/raw lists are rejected with guidance because an
upstream subscription refresh replaces the remote group's server list.
Existing old imported groups are not automatically deleted or migrated.

Creating a group selects it automatically while the VPN is disconnected to
reduce accidental imports into the previously active group. No changes were
made to the Xray, signing, OTA updater, or Tapsell runtime.

## Automatic import routing (v0.2.10)

Group selection is no longer required before an import. Each distinct HTTPS
subscription creates a separate persistent group (or reuses the group with an
identical URL). Multiple URLs may be pasted in one operation and each is fetched
only for its corresponding group. All raw share links, whether pasted, scanned
from a camera, imported from gallery, or shared from another app, are stored in
the stable upstream `DEFAULT_SUBSCRIPTION_ID` group named Default.
When that reserved ID already contains a legacy remote subscription, NoraProxy
protects that subscription and uses a separate persistent "Default · خام"
fallback group rather than overwriting its URL or profile data. Existing
groups are not deleted or migrated.
