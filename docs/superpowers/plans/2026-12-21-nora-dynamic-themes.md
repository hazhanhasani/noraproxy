# Nora Dynamic Themes Implementation Plan

> **For agentic workers:** Implement and validate each boundary independently before combining it into an installer.

**Goal:** Automatic, accessible visual layers on Android and Windows without changing the connection lifecycle or requiring permission to use the VPN.

**Audit baseline:** `ed4c24cc69925386df4fd6bb2e7de587c7a18adb`. Android copies its Kotlin Compose overlay with `scripts/prepare_native_vpn.py`; Home decoration lives in `native-vpn/NoraMainScreen.kt` and `native-vpn/NoraVisuals.kt`. WPF separates semantic colors in `Appearance.cs` and animation in `HomeMotion.cs`; the Home view in `MainWindow.xaml` is the first visual seam. Do not key, reconstruct, or restart those screens' connection models when the scene changes.

## Contract and visuals

A resolver receives civil time in the current device zone, effective appearance, optional coarse location, optional fresh weather and optional verified rules. The output is a presentation snapshot, not a network or connection command. Keep system/user light-dark preference before decorations, and system high contrast and reduced motion above them. The eight ordered layers are brand, base appearance, landscape, season, daylight, occasion, weather and operational state. Operational status text, badge and connect button retain existing semantic colors. Decorations are behind content, not accessibility elements, and never intercept input.

Offline golden cases: `design/nora-dynamic-themes/offline-cases.json`. The executable preview reference uses ICU's Persian calendar. Yalda: 30 Azar from 18:00 through 1 Dey before 06:00 local. Nowruz starts on Farvardin 1 and includes days 1–3. Gregorian New Year is January 1. Resolve ties by priority, then stable ID. Native platforms must run the same vectors, including leap-day, midnight and end-exclusive boundaries. Add the remaining solar and fixed Gregorian rules with explicit dates; lunar/region rules need a dated regional source and admin correction rather than presenting civil estimates as observance. Meteorological seasons start in March, June, September and December; invert for observed southern latitude; use north as the documented location-free fallback. No assumed city from language, VPN endpoint or IP.

Scenes: statically bundled vector silhouettes and cached gradients at first. Three design acceptance examples are snow/Yalda/Zagros in Sanandaj, rainy Nowruz at Rasht municipality square, and a late-summer-hour Tehran skyline. Seasonal palettes can tint the globe or background, not status or text colors. Never add redundant motion to the connect action. Static alternatives must work without any animation and on either light/dark base.

## Location and weather boundaries

Once local weather is actually wired, show one pre-permission explanation in foreground use, then use the official OS dialog. Android requests coarse foreground only; Windows requests OS-authorized desktop location and immediately coarse-grains the reading. Never ask for location in a background service or on each app launch. Treat denied, revoked, disabled and unavailable the same as no location for rendering, and clear location-related runtime state. Do not use GeoIP, subscriptions, VPN endpoints, analytics or persistent location history. Resolve supported cities against a versioned, sourced offline gazetteer. Report unsupported areas as generic rather than inventing a city. Quantize weather requests to a common 0.25° cell before crossing a process or network boundary. Explain the coarse cell recipient and purpose before any transmission. Prefer no-store logging controls and aggregate service errors only.

Candidate free service: MET Norway Locationforecast 2.0; commercial use is permitted under attribution terms, unlike the free non-commercial Open-Meteo Public API. See [MET Norway terms](https://api.met.no/doc/TermsOfService), [API FAQ](https://api.met.no/doc/FAQ) and [Open-Meteo free-service description](https://github.com/open-meteo/open-meteo). MET requires identifying User-Agent/contact, cache headers and conditional requests, no early repeat, and aggregate traffic below 20 requests/second with coordination for larger use. No SLA. Verify worldwide symbol coverage, including unknown/dust fallback; do not invent dust, lightning or extreme values from other signals. Preview must work without external egress. Before public client weather is enabled, verify an attributable shared cache and globally bounded request rate and run cross-platform 429, stale, offline, and revoke-permission tests. This plan does not provision or pay for a service.

## Manifest and admin

Envelope carries schemaVersion 1, keyId, unpadded Base64url signed payload and 64-byte standard P-256 IEEE P1363 signature. Verify through established cryptographic APIs with a key pinned in the binary, then parse bounded UTF-8 JSON; never execute server content. Match compatible schema and scene IDs, length/count/date limits, strict positive revision, validity period, and known targeting codes. Verify bytes as received rather than reserializing. A rollback is a new higher signed revision containing older validated rules, not acceptance of a lower revision. On timeout, unknown version/signature, size overflow, or malformed values, preserve the last valid unexpired manifest; otherwise use built-ins. Asset formats beyond bundled scene IDs need a separate bounded, hash-pinned asset contract and renderer review; v1 intentionally cannot fetch arbitrary vectors or scripts.

Owner-only write routes behind verified Cloudflare Access identity and same-origin checks, serving public manifests separately. Use transactional D1 revision history only where needed; use free limits only, provision or deploy nothing paid. Keep a verified staging owner test, read-only public cache route, deterministic schedule and explicit rollback. No location data in admin.

## Execution and acceptance

- [x] Audit Home/appearance entry points and choose a visual-only seam.
- [x] Add golden offline vectors and runnable reference; run `node --test design/nora-dynamic-themes/offline-reference.test.mjs`.
- [ ] Validate Android and Windows offline implementations against the exact vector behavior; check navigation and theme transition on a real live or isolated tunnel without reconstructing its state.
- [ ] Render original geographic artwork and produce verified light/dark captures; test contrast, RTL, high-contrast and Reduce Motion.
- [ ] Implement/validate local position, solar timings/polar fallback, day phases and lunar illumination. Add official test cases for DST/timezone and unavailable location.
- [ ] Implement cache/consent/network failure paths and real provider fixture evidence; verify no location in reports, logs, telemetry or VPN inputs.
- [ ] Integrate signed data client and tested admin scheduling, history and restore; reject tampered/expired/oversized/unsupported payloads and unauthorized edits. Full visual calendar, asset tool and preview need functional integration before claiming complete.
- [ ] Run the native install/upgrade and preservation suites, plus Android real-device and Windows representative DPI/high-contrast checks where available. Distinguish emulator/hosted evidence. Measure cold/warm launch, Home idle CPU/memory, frame timing, battery-saving rendering and active tunnel verification before/after on the same devices and scenarios; record actual metrics, not proxy claims.
- [ ] Produce installable QA artifacts for both platforms from the reviewed branch, independent of public release. Verify install-over/signing requirements. Do not label an incomplete or unsigned build Stable.
