"""Generate bounded owner-dashboard artwork from the native theme source art."""
from pathlib import Path
import base64
import io
import json
from PIL import Image, ImageOps
from preview import validate, PALETTES, ROLES

HERE = Path(__file__).resolve().parent
DEST = HERE.parent.parent / 'services/theme-worker/scene-art.mjs'
PHOTO = {'yalda': 'yalda', 'nowruz': 'nowruz', 'new-year': 'new_year',
         'spring': 'spring', 'summer': 'sun', 'autumn': 'autumn', 'winter': 'winter_clear'}

def generate():
    assets = {}
    for id_, source in PHOTO.items():
        image = ImageOps.fit(Image.open(HERE/'atmospheres'/f'{source}.jpg').convert('RGB'), (320,180))
        data = io.BytesIO()
        image.save(data, format='JPEG', quality=56, optimize=True)
        assets[id_] = ['image/jpeg', base64.b64encode(data.getvalue()).decode('ascii')]
    catalog = validate(json.loads((HERE/'scenes.json').read_text(encoding='utf-8')))
    palette_by_scene = {'sanandaj': 'winter', 'rasht': 'spring', 'tehran': 'summer', 'isfahan': 'summer',
                         'shiraz': 'spring', 'tabriz': 'winter', 'caspian': 'spring', 'gulf': 'summer', 'desert': 'autumn'}
    for id_, scene in catalog.items():
        sky, far, mid, near, glow = PALETTES[palette_by_scene.get(id_, 'nora')]
        colors = dict(zip(ROLES, (far, mid, near, glow)))
        paths = ''.join(f'<path d="{layer["d"]}" fill="#{colors[layer["role"]]}"/>' for layer in scene['layers'])
        svg = f'<svg xmlns="http://www.w3.org/2000/svg" width="320" height="180" viewBox="0 0 320 180"><rect width="320" height="180" fill="#{sky}"/><circle cx="258" cy="42" r="24" fill="#{glow}" opacity=".55"/>{paths}</svg>'
        assets[id_] = ['image/svg+xml', base64.b64encode(svg.encode()).decode('ascii')]
    return '// Generated from existing Nora source artwork by design/nora-dynamic-themes/export_dashboard_art.py.\nexport const sceneArt=Object.freeze('+json.dumps(assets,separators=(',',':'),ensure_ascii=True)+');\n'

if __name__ == '__main__':
    DEST.write_text(generate(), encoding='utf-8')
