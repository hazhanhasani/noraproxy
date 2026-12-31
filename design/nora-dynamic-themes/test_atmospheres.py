"""The illustrated hero assets are bounded, local and identical across platforms."""
from pathlib import Path
import struct
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
ART = Path(__file__).resolve().parent / "atmospheres"
IDS = set("snow rain fog spring autumn new_year sun winter_clear dust yalda night nowruz".split())
sys.path.insert(0,str(ROOT / "scripts"))
from nora_theme_geo_overlay import prepare_nora_theme_geography


def jpeg_size(data):
    if data[:2] != b'\xff\xd8':
        raise ValueError('not JPEG')
    i = 2
    while i + 4 < len(data):
        if data[i] != 255:
            break
        marker = data[i + 1]
        if marker == 0xC0:
            h, w = struct.unpack_from('>HH', data, i + 5)
            return w, h
        if marker in (0xDA, 0xD9):
            break
        i += 2 + struct.unpack_from('>H', data, i + 2)[0]
    raise ValueError('missing baseline frame')


class AtmosphereAssets(unittest.TestCase):
    def test_exact_roster_dimensions_and_compressed_budget(self):
        paths = list(ART.glob('*.jpg'))
        self.assertEqual(IDS,{p.stem for p in paths})
        self.assertLess(sum(p.stat().st_size for p in paths), 650 * 1024)
        for p in paths:
            with self.subTest(p=p.name):
                self.assertEqual((760,336),jpeg_size(p.read_bytes()))
                self.assertLess(p.stat().st_size,96*1024)

    def test_android_preparer_copies_exact_bytes_and_drawable_ids(self):
        with tempfile.TemporaryDirectory() as d:
            src = Path(d)
            prepare_nora_theme_geography(src)
            generated = (src / 'java/com/v2ray/ang/ui/main/NoraAndroidThemeArt.kt').read_text()
            self.assertEqual((ART.parent / 'globe/nora_globe.png').read_bytes(), (src / 'res/drawable-nodpi/nora_globe.png').read_bytes())
            self.assertEqual((ART.parent / 'globe/nora_globe_spin.jpg').read_bytes(), (src / 'res/drawable-nodpi/nora_globe_spin.jpg').read_bytes())
            for id in IDS:
                self.assertIn(f'"{id}" -> R.drawable.nora_atmosphere_{id}', generated)
                self.assertEqual((ART / f'{id}.jpg').read_bytes(), (src / 'res/drawable-nodpi' / f'nora_atmosphere_{id}.jpg').read_bytes())

    def test_windows_embeds_same_assets(self):
        project = (ROOT / 'desktop/windows/NoraProxy.Windows/NoraProxy.Windows.csproj').read_text()
        self.assertIn('design/nora-dynamic-themes/atmospheres/*.jpg', project)
        self.assertIn('Nora.Atmosphere.%(Filename)%(Extension)', project)
        self.assertIn('Nora.Globe.png', project)
        self.assertIn('Nora.GlobeSpin.jpg', project)

    def test_globe_budget_projection_source_and_png(self):
        import hashlib
        globe = ART.parent / 'globe'
        self.assertEqual('9e0729ee253ca7d7a5c4ae9395fb1902264c5377c52e224d13dd85010e2835d9', hashlib.sha256((globe / 'land.geojson').read_bytes()).hexdigest())
        data = (globe / 'nora_globe.png').read_bytes()
        self.assertEqual(b'\x89PNG\r\n\x1a\n', data[:8])
        self.assertEqual((768,768),struct.unpack_from('>II',data,16))
        self.assertLess(len(data),650*1024)
        atlas = (globe / 'nora_globe_spin.jpg').read_bytes()
        self.assertEqual((2016,1872), jpeg_size(atlas))
        self.assertLess(len(atlas),1900*1024)

    def test_high_resolution_atlases_are_bounded_and_packaged(self):
        globe = ART.parent / 'globe'
        with tempfile.TemporaryDirectory() as d:
            src = Path(d)
            prepare_nora_theme_geography(src)
            for i in range(3):
                name=f'nora_globe_hd_{i}.jpg'
                path=globe/name
                self.assertEqual((1920,1920),jpeg_size(path.read_bytes()))
                self.assertLess(path.stat().st_size,1800*1024)
                self.assertEqual(path.read_bytes(),(src/'res/drawable-nodpi'/name).read_bytes())
        self.assertLess(sum((globe/f'nora_globe_hd_{i}.jpg').stat().st_size for i in range(3)),4800*1024)
        android=(ROOT/'native-vpn/NoraVisuals.kt').read_text()
        windows=(ROOT/'desktop/windows/NoraProxy.Windows/NoraOrbitGlyph.cs').read_text()
        project=(ROOT/'desktop/windows/NoraProxy.Windows/NoraProxy.Windows.csproj').read_text()
        self.assertIn('!manager.isLowRamDevice',android)
        self.assertIn('manager.memoryClass >= 256',android)
        self.assertIn('srcSize = IntSize(cell,cell)',android)
        self.assertIn('Nora.GlobeHD.',project)
        self.assertIn('VisualTreeHelper.GetDpi(this)',windows)
        self.assertIn('frame / 60',windows)

    def test_tilted_orbit_has_depth_and_a_seamless_comet(self):
        android=(ROOT/'native-vpn/NoraVisuals.kt').read_text()
        windows=(ROOT/'desktop/windows/NoraProxy.Windows/NoraOrbitGlyph.cs').read_text()
        # The same bounded 24s clock drives two 12s globe turns and a comet.
        self.assertIn('% 360L',android)
        self.assertIn('frame.intValue % 180',android)
        self.assertIn('DoubleAnimation(0,360,TimeSpan.FromSeconds(24))',windows)
        self.assertIn('frame = (int)cycleFrame % 180',windows)
        # Match the orthographic inclined ellipse in both clients.
        self.assertIn('orbitRadius = 62f * unit',android)
        self.assertIn('OrbitRadius = 62',windows)
        self.assertIn('sin(radians).toFloat() * .46f',android)
        self.assertIn('Math.Sin(radians) * .46',windows)
        self.assertIn('orbitTilt = -26',android)
        self.assertIn('OrbitTilt = -26',windows)
        # Occlude the rear half with the globe, and draw the front after it.
        self.assertLess(android.index('drawPath(backOrbit'),android.index('drawImage(page'))
        self.assertLess(android.index('drawImage(page'),android.index('drawPath(frontOrbit'))
        self.assertLess(windows.index('DrawGeometry(null, new Pen(Tint(Accent, .22)'),windows.index('dc.DrawImage(atlas'))
        self.assertLess(windows.index('dc.DrawImage(atlas'),windows.index('DrawGeometry(null, new Pen(Tint(Accent, .38)'))
        self.assertIn('drawComet(false)',android)
        self.assertIn('drawComet(true)',android)
        self.assertIn('DrawComet(dc, head, false)',windows)
        self.assertIn('DrawComet(dc, head, true)',windows)

    def test_static_globe_preserves_daypart_lighting_on_both_clients(self):
        # A fixed atlas must visibly respond to daypart even when decorative
        # motion is disabled and the same remote holiday backdrop is retained.
        android=(ROOT/'native-vpn/NoraVisuals.kt').read_text()
        windows=(ROOT/'desktop/windows/NoraProxy.Windows/NoraOrbitGlyph.cs').read_text()
        home=(ROOT/'desktop/windows/NoraProxy.Windows/HomeMotion.cs').read_text()
        self.assertIn('if (palette.isNight) drawCircle(Color(0xFF07152E).copy(alpha = .18f)', android)
        self.assertIn('if (NightLighting) dc.DrawEllipse(Tint(Color.FromRgb(7,21,46), .18)', windows)
        self.assertIn('HomeOrbit.NightLighting = theme?.Artwork.Scene.Daypart is', home)

    def test_rotation_budget_and_lifecycle_contract(self):
        android=(ROOT/'native-vpn/NoraVisuals.kt').read_text()
        self.assertIn('rotationEnabled = animate && onScreen',android)
        self.assertIn('withContext(Dispatchers.IO)',android)
        self.assertIn('delay(67L)',android)
        self.assertIn('srcSize = IntSize(cell,cell)',android)
        windows=(ROOT/'desktop/windows/NoraProxy.Windows/NoraOrbitGlyph.cs').read_text()
        self.assertIn('Timeline.SetDesiredFrameRate(spin,15)',windows)
        self.assertIn('TimeSpan.FromSeconds(24)',windows)
        lifecycle=(ROOT/'desktop/windows/NoraProxy.Windows/DynamicThemes.cs').read_text()
        self.assertIn('CanAnimateHome && IsHomeOrbitInViewport()',lifecycle)
        home=(ROOT/'desktop/windows/NoraProxy.Windows/HomeMotion.cs').read_text()
        self.assertIn('HomeOrbit.SetRotation(false)',home)

if __name__ == '__main__':
    unittest.main()
