# NoraProxy 0.2.27 acceptance checks

## Connection duration

- With automatic country selection and recovery enabled, connect to a test subscription. After the clock has advanced, make the current test route fail and allow a viable replacement. The replacement must continue the same session clock after reconnecting.
- Disconnect explicitly: go offline, then reconnect. The new session must start at zero. Repeat during recovery; an abandoned handoff must not keep the prior timer.
- Switch to another tab and back while connected, then rotate or recreate the activity. The timer must stay consistent and must not count time while the service is permanently down.
- Repeat on Wi-Fi and mobile data. Check actual traffic as well as the VPN status icon; the timer is not a proof of connectivity.

## Phone UI

- Verify RTL layout at 360dp and on a large phone, with normal and enlarged font sizes.
- Add a subscription and a personal config independently. Check manual entry, camera, gallery, and clipboard where available.
- Select a group, refresh it, edit it and verify deleting a group still requires confirmation. Check that long names wrap or truncate without hiding actions, and that credentials and link tokens are not displayed in lists.
- Check empty/loading/error states and the location health action with collapsed/expanded filters. Try TalkBack navigation.
- Verify all five previous first-party home banners still rotate.

## Ping and country selection

- Add multiple valid routes with the same country and at least two other countries. Run the real Xray URL latency test and verify the lowest successful measured delay represents and selects that country.
- Verify the complete, search, favorites and recent location lists show positive delays in ascending order; untested and failed entries follow. The active-group configuration list should also be ordered by delay.
- Start another measurement. Last measured values must stay visible, with the in-progress caption, until replaced. A confirmed failure must say no response, not display zero or a fabricated number.
- While connected, verify the home ping changes when a fresh native response arrives. Switch routes; stale results from the old route must not replace the new one.
