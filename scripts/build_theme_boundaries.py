"""Rebuild packaged offline polygons from Natural Earth public domain GeoJSON.
Use ne_50m_admin_0_countries.geojson and ne_10m_admin_1_states_provinces.geojson.
No network access or third-party library is needed.
"""
import gzip
import json
import re
import sys
from pathlib import Path

def simplify(points, eps):
    if len(points) <= 2:
        return points
    ax, ay = points[0]
    dx, dy = points[-1][0]-ax, points[-1][1]-ay
    den = max(dx*dx+dy*dy, 1e-20)
    far, index = eps**2, 0
    for i, (x, y) in enumerate(points[1:-1], 1):
        t = min(1, max(0, ((x-ax)*dx+(y-ay)*dy)/den))
        distance = (x-ax-t*dx)**2 + (y-ay-t*dy)**2
        if distance > far:
            far, index = distance, i
    if not index:
        return [points[0], points[-1]]
    return simplify(points[:index+1], eps)[:-1] + simplify(points[index:], eps)

def rows(file, provincial):
    aliases = {'Kordestan':'kurdistan', 'East Azarbaijan':'east-azerbaijan',
               'West Azarbaijan':'west-azerbaijan', 'Esfahan':'isfahan'}
    for feature in json.loads(Path(file).read_text())['features']:
        p, geometry = feature['properties'], feature['geometry']
        code = 'IR' if provincial else p['ISO_A2_EH']
        if not re.fullmatch('[A-Z]{2}', code) or (provincial and p['admin'] != 'Iran'):
            continue
        region = aliases.get(p['name'], p['name'].lower().replace(' ', '-')) if provincial else '-'
        for shape in ([geometry['coordinates']] if geometry['type']=='Polygon' else geometry['coordinates']):
            rings = []
            for index, ring in enumerate(shape):
                r = simplify(ring, .013 if provincial else .048)
                if len(r) < 4:
                    if index == 0:
                        break
                    continue
                rings.append(','.join(str(round(c*100)) for pt in r[:-1] for c in pt))
            if rings:
                yield f"{code} {region} {' '.join(rings)}\n"

if __name__ == '__main__':
    data = ''.join(rows(sys.argv[1],False)) + ''.join(rows(sys.argv[2],True))
    out = Path(__file__).resolve().parents[1]/'design/nora-dynamic-themes/runtime/areas.gz'
    out.write_bytes(gzip.compress(data.encode('ascii'),mtime=0))
