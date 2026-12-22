# Android release verification

A CI build is a build check, not a connection or touch test. Test the candidate on a real Android phone with a private test subscription before merging to `main`: the native workflow can publish a signed OTA release and notify the Telegram channel on a new version.

| Scenario | Expected result |
| --- | --- |
| Upgrade an existing signed installation | Install succeeds with the original certificate. Existing groups, profiles and settings are retained. |
| Fresh install, then allow or refuse VPN permission | The app returns to a usable state either way, and a later attempt can request permission and connect. |
| Swipe partly, lift, cancel, then swipe fully | A partial or interrupted gesture returns to rest. A full swipe performs one operation. Also verify the accessibility action, rapid taps and one-handed use. |
| Import valid and malformed links | Valid supported links and valid HTTPS subscriptions import. Unsupported or malformed input gets an actionable message, without exposing link data or replacing cached profiles. |
| Connect on Wi‑Fi and mobile data, then switch networks | Verify actual traffic through a controlled endpoint. If the route cannot be used, disconnect or show a recoverable error rather than showing success indefinitely. |
| Open the Persian UI on a small phone | Check right-to-left labels, bottom navigation, system insets, TalkBack and larger text. Status is distinguishable without relying only on color. |

Use a disposable test account. Do not copy subscription URLs, access tokens, or provider credentials into GitHub, screenshots, or build logs. Record Android version, network type and steps to reproduce when reporting failures.

## Beta-to-stable promotion

Beta and stable are distribution channels for the same product. Keep approved beta
features in the eventual stable build; do not gate approved layout or core behavior
on `VERSION_NAME` or the receive-beta preference. The preference controls only update
eligibility, never already installed product features. Explicitly document any
unapproved feature held back, compare the beta tag to the proposed stable source, and
retain release-history entries and regression fixtures. Before stable publication,
exercise exact signed public stable and beta upgrades without uninstalling. Verify
that the Home promotions strip appears once, after the route and before subscription
information, and that active route measurements remain reachable in Diagnostics.

## Native connection diagnostics

- With a controlled OpenVPN server, delay the handshake, then wait for the first
  inbound packet. The UI stays cancellable and asks for traffic after the TUN
  is installed. Only authenticated data may change the status to connected.
  Allow up to 45 seconds from the first linked signal for this packet. Repeated
  linked signals must not reset this deadline.
- Withhold traffic through the verification window. Check for
  `openvpn_no_inbound_data` during recovery or after retries. Compare with
  `tunnel_timeout` before the link and `tunnel_auth` for rejected credentials.
- Copy the local report after an OpenVPN, WireGuard or SSH failure. Check the
  protocol, failure code and guidance. Verify that no previous Xray latency,
  profile name, server, login or key appears. Switch profiles and retry to
  verify that the previous failure clears. Check cancellation during verification.
