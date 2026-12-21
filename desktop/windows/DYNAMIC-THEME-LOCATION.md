# Windows Nora Dynamic Themes: offline locality

`WindowsThemeLocation.ResolvePresentation` consumes one injected foreground fix, an optional trusted
same-fix area from a verified local source, and the device civil timezone. It returns the normal Nora
presentation plus scope, country, region, city, scene ID and hemisphere only. It does **not** acquire
a fix, request permission, start a service, fetch weather or change VPN state.

The packaged catalog is the same `design/nora-dynamic-themes/location-catalog.json` used by the portable
reference. Initial public places and administrative context are derived from [GeoNames][gn] under [CC BY 4.0][cc].
Nora rounded the public points and authored the selection radii and visual mappings. These circles
select art; they are not administrative borders. Outside a supported city, a verified same-fix area
can recommend a bundled regional scene. A missing, stale, denied or revoked fix means clock/calendar
and branded art, and must clear previously derived area context.

## WPF Home integration

`MainWindow.UpdateThemeClock` uses `WindowsThemeHomePresentation` for the inert Home artwork layer.
The public constructor supplies no location provider, so distributed instances remain permissionless
and show the clock/calendar, Nora artwork and a UTC-derived approximate lunar phase at night.
An internal constructor is a test seam for a fresh consented foreground fix. It never acquires
location itself, never runs while Home is inactive or High Contrast is enabled, and keeps only the
derived art state in memory while foregrounded. When the source returns null, location immediately
falls back to Nora artwork. A separately reviewed future adapter must notify the presentation tick
whenever the permission gate closes and must not reuse a fix after revocation.

The local silhouette paths are the project's authored `scenes.json` resource, drawn as frozen
native WPF geometry under the original orbit. No remote vector strings or web content enter this
path. Unavailable art leaves the existing native Nora motif. Reduced Motion and battery saver
preserve static art while stopping motion. Existing status colors and connection actions stay
untouched. Never infer area or hemisphere from the VPN, network address, subscriptions or locale;
do not log, persist or transmit the fix, area, or solar coarse cell.

## Verification entry point

```powershell
dotnet run --project desktop/windows/NoraProxy.Windows.Tests/NoraProxy.Windows.Tests.csproj -c Release -- --dynamic-theme
```

All input coordinates in these tests are synthetic or public city centers. The manifest rule interface
is typed: null means an absent target property; the manifest verifier rejects explicit JSON nulls.

[gn]: https://www.geonames.org/export/
[cc]: https://creativecommons.org/licenses/by/4.0/
