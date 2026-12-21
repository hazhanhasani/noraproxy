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

## Future WPF integration

The existing `MainWindow.UpdateThemeClock` is still permissionless and uses `WindowsDynamicThemePolicy.Resolve`.
A separately reviewed foreground location adapter can supply a fresh consented fix to `ResolvePresentation`,
immediately discard the fix and keep only the current derived presentation in memory. Never infer
the area or hemisphere from the VPN server, subscriptions, network address or locale. Do not log,
persist or transmit the fix, the location context, or the solar coarse cell from this method.
A scene ID is an art recommendation: WPF must fall back to Nora artwork if it has no authored local asset.
Don't call the location picker in operational connection controls.

## Verification entry point

```powershell
dotnet run --project desktop/windows/NoraProxy.Windows.Tests/NoraProxy.Windows.Tests.csproj -c Release -- --dynamic-theme
```

All input coordinates in these tests are synthetic or public city centers. The manifest rule interface
is typed: null means an absent target property; the manifest verifier rejects explicit JSON nulls.

[gn]: https://www.geonames.org/export/
[cc]: https://creativecommons.org/licenses/by/4.0/
