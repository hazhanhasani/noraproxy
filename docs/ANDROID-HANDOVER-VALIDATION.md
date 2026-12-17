# Android release gate: connection status and network handover

Status: **not executed on a physical device**. The Android 15 offline-emulator timeout is a separate passing test, not an active-tunnel handover result.

## Setup

- Use an authorized dedicated test device and two controlled underlays (Wi-Fi and test cellular / private APN). Record Android version, model, APK commit, build variant, checksum, and profile type. Have a second Android version available where practical.
- Use an authorized VPN lab peer reachable over both underlays, with an owned test responder routed through the tunnel and not directly reachable. The responder must return a unique per-request nonce (or equivalent non-cached response). Never substitute a public connectivity check, production keys or a customer profile.
- Start a one-request-per-second probe with a fresh connection and bounded deadline; log only relative time, success/failure and sanitized mode. Record Nora state and actual underlay transitions separately. Do not save credentials, endpoint addresses, Android full logs or customer traffic in shared evidence.
- To claim a production upgrade, install the reviewed signed candidate over the previous stable without clearing app data. Confirm expected package/signature compatibility and profile preservation. Do not attempt this with the debug APK.

## Test matrix

| Case | Action | Expected observation |
| --- | --- | --- |
| Baseline | Start Nora on Wi-Fi and confirm several distinct fresh responses. | Correct web payload over tunnel; starting state does not silently stick. |
| Wi-Fi → mobile | With cellular already available, turn Wi-Fi off and keep probes running. | The independently observed underlay changes. After the transition, fresh payload resumes without manual reconnect; record time and report state transitions, rather than asserting success from the VPN icon. |
| Mobile → Wi-Fi | Re-enable known Wi-Fi; independently confirm it actually became the selected underlay. | Same evidence in reverse. If Wi-Fi never became selected, mark case inconclusive. |
| Sustained loss | Disable both underlays for at least 20 seconds; restore exactly one. | No direct response bypass; offline/reconnecting state is visible, one sustained-loss episode rather than callback spam, then fresh payload resumes. Record when UI first acknowledged loss. |
| No initial reachability | Start on an unavailable controlled peer; separately deny VPN permission. | Explicit timeout or denial, no false connected state; retry after consent/network recovery works. |
| Repeatability | Repeat both transitions three times per tested protocol and device, including one with Nora backgrounded then resumed. | No crash, connecting state hung indefinitely, false ready state or duplicate sustained-loss reports. Report failed vs inconclusive vs passed by protocol. |

Acceptance: any prolonged outage hidden behind a connected state, direct-path reply, manual-retry dependency, or reproducible app crash blocks claiming the issue is fixed. A gap of one probe during handover can be reported as a measured interruption; do not claim zero packet loss.

## Emulator evidence

The existing offline Android 15 workflow checks permission denial and startup timeout using a synthetic profile. A future handover emulator case should first prove two distinct network identities and controlled reply paths: toggling the emulator's cellular controls alone does not prove physical Wi-Fi/carrier routing. Guard missing underlay capability as **inconclusive**, not passing. Follow [Android network state guidance](https://developer.android.com/develop/connectivity/network-ops/reading-network-state) when mapping callback identity and [emulator extended controls](https://developer.android.com/studio/run/emulator-extended-controls) for bounded synthetic scenarios.
