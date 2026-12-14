# NoraProxy Android acceptance checks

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

## Foreground route health and command confirmation (0.2.41)

- Leave the Android VPN permission dialog open for more than 15 seconds. Denial must show the permission message. Granting it should start a fresh confirmation window. Rotate while waiting for the native response and tap again. There must be only one native command.
- With a test daemon that delays start or stop broadcasts, check that the client asks for state at 4 and 12 seconds without sending another toggle. After 15 seconds without confirmation, the UI should let the user retry, keep the last observed service state, and distinguish starting from stopping in the local report. A late confirmation must clear the warning without an ad. Confirmed starts should show at most one ad.
- Connect and use **خانه ← کیفیت مسیر فعال ← سنجش**. This checks only the active route. Compare its result with the widget and the diagnostics dialog. Repeat while the Smart Core monitor is off. No bulk ping, subscription refresh or automatic switch should be triggered by this button.
- Test missing, duplicate and cancelled probe replies. No reply should unlock the button after 20 seconds without adding a failed sample. A negative native measurement should appear as a dot. The chart should retain only the last 12 measurements. Check the statistics and TalkBack labels in both themes.
- Switch between two Wi-Fi networks, from Wi-Fi to cellular, and between servers during a check. Late samples must not be attributed to the next route. The chart resets when the app leaves the foreground. Test split-screen, rotation, a small display and large text.
- In advanced settings, try "بکاپ", "پشتیبانگیری", "DNS", "per app", "مسیریابی" and an unmatched string. Clear search and verify access to all eight native destinations and profile management.

## Persian dashboard and settings navigation (0.2.42)

- Install with an empty data directory. Open import directly from Home. Cancel, then exercise the subscription tab. Verify clipboard, QR scanner, gallery, file and manual URI handlers remain reachable. A selected group without a server should also allow import.
- With a server, tap the track, deny permission and retry. Drag from right to left to disconnect. Check busy and failure states, the session timer, diagnostics and the distinction between an active service and an unresponsive route.
- Check normal and large text at 320 dp, 360 dp, landscape and tablet widths. Test device, light and dark themes. Change theme, restart, and check the same choice in the upstream theme settings.
- Verify that location search, favorites and delay filters can be combined. Clear them together. Scroll a long list, change tabs and return. Reselect the current list tab to move to its top.
- From each settings detail page, use both the header arrow and Android Back. Both should return to the settings index. Check advanced search, refresh, install, privacy controls, smart mode, history and the native profile editor.
- With no banner available, Home reserves no empty advertising area. Restore the network and verify licensed banners still rotate, open their configured HTTPS targets and retain their ad label.

- Use a group with two German servers, one stable at 400 ms and another at 45 ms. With Smart Core preferring the stable route, filter to ≤150 ms. Verify the 45 ms node is shown and chosen. Try a flag, Persian and ASCII digits, and a nonmatching favorite. The overview counts only launchable routes, including unsampled ones.
- Rotate after choosing an individual server. Verify that selection survives. Rename another group without changing the current selection. Re-tapping the current group must not restart the session. Test both group dialogs in light and dark modes.
- Test an oversized paste, invalid schemes, dismiss and reopen, and missing external pickers. No shortened input should be imported. Confirm the same used percentage on Home and the selected group. Test empty, loading and unusable groups separately.
- Use the Home update banner to go straight to the update page. Test system Back in that page and the configuration list. Confirm a failed route sample does not imply the native service has stopped.
- Enable the upstream All group, add a local and a remote server and verify both appear once. All has no rename or delete menu. Select a non-default server, then compare the Home card with the chosen route after a ping changes the ranking.
