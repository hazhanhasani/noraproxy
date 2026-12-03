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

## Foreground subscription sync and all-group ping (0.2.28)

- Add two enabled URL subscriptions, one disabled subscription and one local
  configuration. Test once with the VPN stopped and once while connected.
- Open the app. Confirm both enabled URLs refresh regardless of the visible
  group, local profiles are not overwritten, and the disabled URL is skipped.
- On Locations, confirm a single real ping run begins after refresh. Switch
  between groups after completion: both enabled groups and the local profile
  have results; the disabled group has not been pinged.
- Confirm unchanged configs retain their last result while the new run works.
  A new config stays unmeasured until a result arrives. A real timeout must be
  shown separately from an unmeasured result.
- Stay foreground for more than six minutes without pressing anything.
  No periodic ping should start. Switching network transports must not
  independently start a scan.
- Press «پینگ» in Locations. It should ping without fetching subscriptions
  again; tapping repeatedly must not start overlapping runs.
- Repeat with two or more groups sharing a country; within each selected
  group its lowest successful latency still determines country order/selection.

## Selection, diagnostics and refresh state (0.2.29)

- Add two valid configurations for a country, run Ping, and tap the location
  card. Verify Home and the native selection use the displayed config; then
  choose the slower config in «همهٔ سرورها» and verify that explicit choice
  is used. Change the measured order between selection and connect.
- Remove or refresh away the pinned config, and verify another route is not
  selected silently. Changing the country or choosing automatic clears the pin.
- On a fresh install deny the VPN permission, then retry and approve.
  Verify the permission diagnosis appears only for denial, and clears on success.
  Verify the user-initiated report contains no config text, URL, host or GUID.
- Use one valid and one unavailable subscription. Verify independent attempt
  states; after a failed retry retain the timestamp of the last success.
  Manual refresh must not launch another global ping.
- Check Ping progress does not go backwards, and the completion time advances
  only after a completed scan with actual samples. Old results remain during
  the test; no scheduled scan is introduced. Repeat with Wi-Fi and mobile data
  on a real phone; automated CI does not validate network behavior.
