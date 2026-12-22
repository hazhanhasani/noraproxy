# Upstream Android feature parity and device QA

NoraProxy 0.3.8 candidate pins [v2rayNG 2.4.7 pre-release](https://github.com/2dust/v2rayNG/commit/c149b06cdcc7b548e83e2146be3cf268db8442b0). Android TV includes the upstream routing editor, per-app settings and app picker. See [the device checks and conversion matrix](ANDROID-043.fa.md).

The complete feature-by-feature inventory, Nora coverage map and roadmap are in [V2RAYNG-FEATURE-AUDIT.md](V2RAYNG-FEATURE-AUDIT.md).


## 2.4.7 integration notes

- Exact upstream tag `2.4.7` (`c149b06cdcc7b548e83e2146be3cf268db8442b0`); the upstream HEV submodule changes to `74a76b9eca60f34b72f333f8664d353a0c9adf20` and gets its own cache key. The existing independently validated, newer Xray AAR `v26.12.11` is retained rather than downgraded to the upstream release-note version.
- Upstream scoped-routing rules must never become global when package UID resolution fails; retain the upstream config builder and its regression tests unchanged. Default-group imports append, and the improved cache invalidation/cancellation semantics stay intact while cancelled measurements are not published as Nora health results.
- Preserve the Nora phone Home, dynamic themes, subscriptions, promoted beta features, consent, update validation and mobile/TV QR import coordinator. The TV updater uses the same Nora package/checksum/certificate/ABI and opt-in beta path, not v2rayNG's updater. The native TV backup, logcat, QR scanner and navigation remain upstream.
- In addition to hosted native build, Kotlin tests, phone emulator and signed upgrade gates, test the TV remote focus, scanner and update screen on a TV device before claiming TV-device acceptance. No physical device coverage is inferred from host tests.

## Architecture and ownership

The native upstream Android source is compiled into the standalone NoraProxy APK. The app namespace remains `com.v2ray.ang` for source compatibility while the application ID is `app.noraproxy`.

- Nora Home, Locations and Subscription surfaces are the product UI.
- `NoraAdvancedProfiles` embeds the upstream native `MainScreen` with the same `MainViewModel`, profile repository and `MainActivity` action handler. It is the full profile manager, not a second engine.
- `NoraAdvancedHub` opens the native Settings, Routing, Per-App Proxy, User Assets, Backup/Restore, Logcat, advanced Subscription editor and About screens.
- Xray/libv2ray, CoreVpnService, CoreProxyOnlyService, CoreRootService, MMKV, protocol parsers and config builders remain upstream-owned.
- Nora's subscription importer, smart route selection, diagnostics, updater and brand are overlays. They must not fork the upstream profile store or start a second VPN service.
- The mobile home UI is Nora-branded. Android TV remains the upstream TV UI and must be tested separately.

## Feature-to-entry-point QA matrix

| Area | Nora entry and source owner | Device acceptance |
| --- | --- | --- |
| Connection lifecycle | Nora Home uses native `MainActivity`, `MainViewModel`, `LauncherManager` and native VPN events. | Allow and deny VPN permission; connect/disconnect; verify actual traffic; restart and process recreation; no false CONNECTED state; notification controls and system Always-on behavior. |
| Profile manager | Nora Subscription → advanced profiles; upstream `MainScreen`, `MainContract`, `MainViewModel`. | Search, groups, selected profile, drag reorder, one/two-column list, locate, share QR/clipboard/full content, edit, delete, export, remove all/duplicates/invalid, test/cancel/sort. |
| Protocols and transports | Native server editors, `ProfileItem`, format parsers, Xray config builder. | Test VMess, VLESS Reality, Shadowsocks, SOCKS, HTTP, Trojan, WireGuard, Hysteria2, MASQUE, legacy Hysteria import, custom JSON/outbound, policy group and proxy chain; test TCP, WS, gRPC, XHTTP, HTTP Upgrade, XDrive and relevant TLS/Reality fields. |
| Import/export | Native import menu plus `NoraImportCoordinator`; scanner, gallery, Clipboard, file and deep link. | Import supported URI, v2rayN share, QR, image QR, file, JSON and subscription URL; reject malformed/unsupported data safely; export and re-import without credential leakage. |
| Subscriptions | Nora Subscription tab and advanced native Subscriptions screen. | Multiple groups, reorder, add/edit/delete, enable/disable, per-group refresh, update-more selection, User-Agent, request headers, regex filter, auto-update interval, pre/post proxy, usage/expiry, optional per-host x-hwid. Confirm disabled URLs are never fetched and manual x-hwid takes precedence. |
| Engine settings | Advanced Hub → native Settings/MMKV. | UI, language/theme, IPv6, DNS, MTU/interface, LAN bypass, HEV, local SOCKS, proxy sharing, Mux/XUDP, fragmentation, Observatory, boot, VPN/proxy mode and root-only controls. Verify persistence and actual traffic. |
| Routing and assets | Advanced Hub → Routing and User Assets. | Proxy/direct/block rules, order, presets, QR/Clipboard Rule Set URL, GeoIP/GeoSite local/URL assets, failed download rollback, and behavior after restart. |
| Per-app proxy | Advanced Hub → native Per-App Proxy and App Picker. | Test allow/bypass modes using two real apps; verify selection, search, import/export, persistence and restart. |
| Balancing and measurement | Native policy group, RealPing service and Observatory settings; Nora smart selector. | Test leastPing, leastLoad, random, roundRobin, fallback, real delay, concurrency, cancel, auto-sort and auto-remove invalid. Nora failover must honor manual selection and cooldown. |
| Nora Smart Core | Nora adaptive route history and active RealPing probe. | Verify per-network histories, median latency/jitter/loss score, confidence blending, current-failure override, visible-only 3-minute monitoring, configurable 2–4 failure threshold, 1–10 minute cooldown, country lock and manual pin priority. |
| Subscription alerts | Nora Home and subscription group cards. | Verify 80%/90% quota and three-day/expired alerts using provider metadata; missing/unlimited fields must not trigger warnings. |
| Local history and diagnostics | Nora Settings and connection diagnostics dialog. | Verify connect/disconnect/route/network/failover timeline, clear controls, default-route/DNS/IPv4/IPv6 flags, and that no IP, DNS address, SSID, GUID, URL or config is exported. |
| Platform integrations | Quick Settings tile, widget, shortcuts, BootReceiver, Tasker, URL/share intents, VPN service. | Add Nora tile and test both states; launch all four shortcuts in both Play Store and F-Droid flavors; test widget, boot/package update, Tasker action, deep link, share intent and Always-on VPN. |
| Backup and diagnostics | Advanced Hub → Backup/Restore and Logcat; Nora connection diagnostics. | Local and WebDAV backup/restore; corrupt archive and denied URI; log filter/clear/copy/share; inspect exports for secrets; confirm report consent is opt-in. |
| About and update | Advanced Hub → About; Nora signed updater in Nora Settings. | Verify version, OSS licenses, attribution and privacy links; update download, hash/signature rejection, install return and same-certificate upgrade. Never launch upstream v2rayNG updater for Nora app updates. |
| Android TV | Upstream `TvMainActivity`, TV Settings, TV subscription and asset screens. | D-pad/focus navigation, remote input, TV subscription/assets and connection behavior. Do not claim Nora-specific TV redesign. |

## Nora-specific behavior and limitations (0.2.40)

- Route history is separated by Wi-Fi, cellular and Ethernet, with an all-network fallback. Only hashed group/transport/profile keys and numeric latency samples are persisted.
- The adaptive score uses 50% reliability (success ratio), 35% median latency and 15% median absolute consecutive-latency variation (jitter). It uses the last 24 hours, keeps at most 12 samples per route and retains history for up to seven days.
- A minimum of three samples gives full historical influence; before that, fresh measured latency retains influence. A current failed result overrides a previously good historical score.
- Nora checks the active route every 1, 3 (default) or 10 minutes only while the app is visible and VPN is running. It does not create a hidden background polling loop or a second VPN service.
- Failover threshold is configurable from two to four consecutive failures; cooldown is configurable from one to ten minutes. It requires a tested positive alternative, respects the chosen country and recent manual selection, and ignores results that belong to the previous physical network.
- Connection history records connect/disconnect, route changes, automatic failover and network changes. It does not store raw profile GUIDs, names, subscription URLs or configs and can be cleared in Settings.
- Subscription alerts are in-app only: 80%/90% traffic thresholds, expiry within three days and expired state. Missing provider metadata never produces a guessed alert. Quota/expiry is read from the normal provider refresh response; the app does not make a separate direct metadata request.
- Optional `x-hwid` uses a random local secret and a host-specific HMAC identifier. It is off by default, sent only to public HTTPS subscription hosts, respects a manually configured header and can be reset. User-Agent and custom headers remain available in the native subscription editor.
- Support diagnostics report Android network validation, DNS configuration presence, IPv4/IPv6 address presence, default-route presence and metered state. They deliberately omit IP/DNS addresses and do not claim that DNS resolution itself was tested.
- Nora's custom Persian UI is not fully localized by changing the upstream app language; native upstream screens follow their own locale resources.
- Speed and list-layout preferences affect the embedded native profile manager, not necessarily Nora's custom Home/Locations cards.
- The native Routing, Per-App, Rule Set and Backup/Restore screens are exposed. Nora-specific routing preset preview/diff and automatic rollback are not implemented.
- Root, Tasker, WebDAV, widget, shortcuts, Always-on VPN and TV require physical-device testing. Host unit tests do not establish these behaviors.

## Build and release gates

1. **Generated-source checks:** verify the pinned SHA, protected native VPN files, Nora app ID, manifest entries, tile icon/label, four flavor-specific shortcut targets (`app.noraproxy` / `app.noraproxy.fdroid`) and F-Droid launcher label, and the advanced-hub destinations.
2. **Build and tests:** build the native Android APK and run routing, subscription, refresh, Nora policy and signing-overlay tests.
3. **Physical-device matrix:** current Android phone plus an older supported API; Wi-Fi and mobile data; RTL and LTR; large font and TalkBack; VPN permission allow/deny; app process recreation; tile/widget/shortcut/Tasker/boot; root only on a rooted test device.
4. **Traffic verification:** use controlled endpoints to verify DNS, IPv4/IPv6, per-app policy, direct/proxy/block rules, selected egress and network handoff.
5. **Release verification:** use the permanent Nora signing identity; verify package, certificate, SHA-256, OTA metadata and upgrade over an existing signed install. A Debug artifact is not a production release.
