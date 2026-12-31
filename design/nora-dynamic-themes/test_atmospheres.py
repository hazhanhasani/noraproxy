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
            for id in IDS:
                self.assertIn(f'"{id}" -> R.drawable.nora_atmosphere_{id}', generated)
                self.assertEqual((ART / f'{id}.jpg').read_bytes(), (src / 'res/drawable-nodpi' / f'nora_atmosphere_{id}.jpg').read_bytes())

    def test_windows_embeds_same_assets(self):
        project = (ROOT / 'desktop/windows/NoraProxy.Windows/NoraProxy.Windows.csproj').read_text()
        self.assertIn('design/nora-dynamic-themes/atmospheres/*.jpg', project)
        self.assertIn('Nora.Atmosphere.%(Filename)%(Extension)', project)

if __name__ == '__main__':
    unittest.main()
