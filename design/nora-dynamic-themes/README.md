# Nora Dynamic Themes · illustration kit

![Rendered illustration atlas; not native application screenshots](atlas.svg)

These are original, simplified landscape silhouettes, not claims about a live location or literal architectural drawings. They ship with NoraProxy under the repository's license. No map tiles, external images, fonts, datasets or network resources are fetched. The preview uses the local sans-serif fallback for its captions.

## Existing visual anchors

Shared native tokens were located in Android `NoraMainScreen.kt` (`noraTone`), `NoraVisuals.kt` (radial globe and orbit drawing), and Windows `Appearance.cs`, `HomeMotion.cs`, `MainWindow.xaml` (resource brushes, status-aware hero, connect control). The design preserves:
- Dark ink #08111F, light ink #F2F6FB; dark surface #111E2F, light surface #FFFFFF.
- Neural-orbit globe, clear status headline, consistent RTL navigation, and existing connection controls.
- Existing success, warning, danger, and progress semantics. No theme controls, decorative labels, or environment-dependent meanings in operational UI.

## Layer recipe

1. The device's light/dark/system setting selects the native surface, text and status brushes. Do not recolor these brushes via the theme catalog.
2. Tint only the background behind the Home hero; keep text, subscription summaries, nav, settings, prompts and blocking overlays on opaque native surfaces. If decoration extends elsewhere, apply it to inert headers only. Unavailable or unknown resolution falls back to `nora`.
3. Select one local silhouette: Sanandaj/Zagros, Rasht/Municipal Square, Tehran/Azadi and Milad, Isfahan/dome and bridge, Shiraz/pavilion and cypresses, Tabriz/brick vaults, Caspian hills, Gulf/palms, desert dunes, or the generic Nora horizon. Decorative artwork and directional patterns are not mirrored with RTL.
4. Set the atmosphere using the selected season and daypart. Dayparts are inputs from the resolver, not part of the artwork. Use a single accent on mesh highlights; do not use it to signal connected state. For spring: green/teal; summer: warmer daylight or cool night; autumn: copper/rose; winter: ice-blue. The atlas shows the colors on dark backplates; native light mode needs its own QA.
5. Where a curated occasion applies, tint the atmosphere and optionally add one motif to the globe: Nowruz blossom or Yalda pomegranate crown. Preserve the globe silhouette and its own connection-state semantics. Respect commemorative/mourning presets: muted colors and static geometry; no celebratory particles near those motifs.
6. Render at most one ambient weather layer, always under UI. Rain lines only, snow dots only, fog as a static opacity wash, thunder as static clouds (no flashing). Clamp the alpha or suppress weather when contrast or motion constraints conflict. Weather never recolors the status indicator.
7. Accessibility, battery and VPN state override animation design. Use a static pose when motion is reduced and no rendering callbacks offscreen or inactive. Maintain contrast with an opaque native text panel or a fixed backing scrim. RTL/keyboard/focus, font scaling and TalkBack/Narrator semantics stay native.

### Prototype performance budget

Illustrations are three or four closed fills per card; viewBox 320×180; no filters, animation, external links, or images. Draw/cache paths once per scene-size change; move/crossfade as a layer, not by reparsing. Start with no more than 12 weather marks and a restrained 250 ms crossfade. No particle timer in reduced-motion, power saving, background, or when the Home surface is covered. Native CPU, memory and power costs are not measured by this asset kit; measure before shipping. The printed PNG/illustration atlas is not evidence that an APK or EXE integrated the feature.

## Local artwork contract

`scenes.json`: schema 1; bounding viewBox `[0,0,320,180]`; ten pinned scene IDs; every scene has ordered `far`, `mid`, `near` and optional `glow` fills. Paths use uppercase explicit M, L, Q, C and Z commands with integer coordinates within the viewBox. The SVG viewport fits and clips this coordinate space. Parse only bundled, audited paths or generate native resources at build time. A remote manifest may name a supported bundled scene but must not supply raw vector data, remote resource links, or arbitrary colors to operational UI.

```sh
python3 design/nora-dynamic-themes/preview.py > /tmp/nora-theme-atlas.svg
cmp /tmp/nora-theme-atlas.svg design/nora-dynamic-themes/atlas.svg
python3 -B -m unittest discover -s design/nora-dynamic-themes -p 'test_*.py'
```

Atlas composition: Yalda snow in Sanandaj, Nowruz rain in Rasht, and a summer night in Tehran. These inputs are editorial fixtures, not live forecasts, permission flows, or production native screenshots.

## Immersive atmosphere backgrounds

Twelve original AI-generated editorial illustrations are bundled as 760 × 336 baseline JPEGs in `atmospheres/` (~521 KiB total): snow, rain, fog, spring, autumn, New Year, sun, clear winter, dust, Yalda, night and Nowruz. They are illustrative, not geolocated photography or live forecasts; no additional provider, API or download is required. Android copies the same source assets at build time as `drawable-nodpi`; Windows embeds them and decodes only one current bitmap. The geographic silhouette remains a low-opacity accent over the atmosphere. A directional scrim protects the Persian RTL text, and connection status/control colors are unchanged.

New Year uses the local clock from December 31 at 18:00 through January 1 inclusive; the New Year artwork stays visible even when the real weather layer is snow. Yalda and Nowruz feature cultural scenes; zero-intensity or `still` (remembrance) uses the restrained existing background. Snow has three apparent depths, rain has soft trails, and New Year uses slow golden sparks without flashing. Motion remains foreground-only and respects battery saver and the OS animation setting. Illustrations are static when motion is disabled. The particles use one bounded clock (at most 72 marks, ~15 fps), not network requests or animation resources per particle. Native Android/WPF builds and UI screenshots remain required for release acceptance.

The native orbit now uses a shared [orthographic globe](globe/README.md) with proportionate coastline, realistic lighting and correctly projected graticule. Only two geometric orbit markers and one finite status pulse remain. Signed wide remote PNGs are full-bleed backgrounds under the same accessibility scrim as bundled illustrations; square art remains a legacy overlay. Changing a remote wide image or existing theme rules requires no new app package once this renderer is installed.
