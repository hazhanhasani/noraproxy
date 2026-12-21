"""Generate a deterministic artwork atlas, not app screenshots.

Usage: python3 design/nora-dynamic-themes/preview.py > /tmp/nora-theme-atlas.svg
"""
import json
import re
from pathlib import Path
from xml.sax.saxutils import escape

HERE = Path(__file__).resolve().parent
IDS = "nora sanandaj rasht tehran isfahan shiraz tabriz caspian gulf desert".split()
ROLES = "far mid near glow".split()
COMMANDS = {"M": 2, "L": 2, "Q": 4, "C": 6, "Z": 0}
PALETTES = {
    "nora": ("081B32", "254766", "193C54", "122D46", "79B9D0"),
    "spring": ("0A2E36", "3F817A", "27605B", "194544", "93D6BF"),
    "summer": ("122547", "4C6389", "283D68", "16284D", "8DC8FF"),
    "autumn": ("2D2032", "704654", "533746", "3A2839", "E0A27A"),
    "winter": ("10213C", "435E80", "2B4568", "1A314F", "B2D8F4"),
    "yalda": ("290F2F", "72435C", "523147", "341F36", "EAC382"),
}
EXAMPLES = [
    ("sanandaj", "yalda", "YALDA / SNOW / SANANDAJ", "snow"),
    ("rasht", "spring", "NOWRUZ / RAIN / RASHT", "rain"),
    ("tehran", "summer", "SUMMER NIGHT / TEHRAN", "stars"),
]

def validate(catalog):
    if set(catalog) != {"schema", "viewBox", "scenes"} or catalog["schema"] != 1 or catalog["viewBox"] != [0, 0, 320, 180]:
        raise ValueError("unsupported catalog")
    if set(catalog["scenes"]) != set(IDS):
        raise ValueError("unexpected scene roster")
    for scene in catalog["scenes"].values():
        if set(scene) != {"label", "layers"} or not re.fullmatch(r"[A-Za-z ·]+", scene["label"]):
            raise ValueError("invalid scene metadata")
        if [layer["role"] for layer in scene["layers"]] not in (ROLES[:3], ROLES):
            raise ValueError("layer ordering")
        for layer in scene["layers"]:
            if set(layer) != {"role", "d"}:
                raise ValueError("invalid layer metadata")
            tokens = layer["d"].split()
            if len(tokens) > 280 or not tokens:
                raise ValueError("path budget")
            closed = True
            while tokens:
                cmd = tokens.pop(0)
                if cmd not in COMMANDS or (cmd == "M") != closed:
                    raise ValueError("unsupported command or contour state")
                n = COMMANDS[cmd]
                args, tokens = tokens[:n], tokens[n:]
                if len(args) != n or not all(re.fullmatch(r"0|[1-9][0-9]{0,2}", x) for x in args):
                    raise ValueError("invalid path argument")
                if any(int(arg) > (180 if i % 2 else 320) for i, arg in enumerate(args)):
                    raise ValueError("path exceeds viewBox")
                closed = cmd == "Z"
            if not closed:
                raise ValueError("unclosed contour")
    return catalog["scenes"]

def text(x, y, label, size=10, color="#C6D8EA"):
    return f'<text x="{x}" y="{y}" fill="{color}" font-family="sans-serif" font-size="{size}">{escape(label)}</text>'

def tile(scenes, scene, palette, x, y, scale, label, effect=""):
    sky, far, mid, near, glow = PALETTES[palette]
    pieces = [f'<g transform="translate({x},{y}) scale({scale})">',
              f'<rect width="320" height="180" rx="10" fill="#{sky}"/>',
              '<g clip-path="url(#tile-clip)">']
    colors = dict(zip(ROLES, (far, mid, near, glow)))
    for layer in scenes[scene]["layers"]:
        pieces += [f'<path d="{layer["d"]}" fill="#{colors[layer["role"]]}"/>']
    if effect:
        pieces += [f'<circle cx="160" cy="57" r="35" fill="none" stroke="#{glow}" stroke-opacity=".85"/>',
                   f'<ellipse cx="160" cy="57" rx="16" ry="35" fill="none" stroke="#{glow}" stroke-opacity=".46"/>',
                   f'<ellipse cx="160" cy="57" rx="35" ry="14" fill="none" stroke="#{glow}" stroke-opacity=".46"/>',
                   f'<ellipse cx="160" cy="57" rx="57" ry="19" transform="rotate(-19 160 57)" fill="none" stroke="#{glow}" stroke-opacity=".58"/>']
        if palette == "yalda":
            pieces += [f'<path d="M154 22 L153 15 L158 18 L160 13 L163 18 L167 15 L166 22 Z" fill="#{glow}"/>']
        for i in range(15):
            px, py = (19 + i * 53) % 311, 21 + (i * 29) % 120
            if effect == "rain":
                pieces += [f'<path d="M{px} {py} l-3 8" stroke="#{glow}" stroke-opacity=".35" stroke-linecap="round"/>']
            else:
                pieces += [f'<circle cx="{px}" cy="{py}" r="{1.25 if effect == "snow" else .85}" fill="#{glow}" opacity=".60"/>']
    pieces += ['</g>', text(0, 201, label, 10), '</g>']
    return pieces

def render(catalog):
    scenes = validate(catalog)
    chunks = [
        '<svg xmlns="http://www.w3.org/2000/svg" width="1110" height="1000" viewBox="0 0 1110 1000" role="img">',
        '<title>Nora Dynamic Themes — bundled illustration atlas</title>',
        '<desc>Three compositing examples, ten original region silhouettes, and four seasonal palette swatches. Design samples; not native screenshots.</desc>',
        '<defs><clipPath id="tile-clip"><rect width="320" height="180" rx="10"/></clipPath></defs>',
        '<rect width="1110" height="1000" rx="16" fill="#08111F"/>',
        text(28, 40, "NORA / DYNAMIC THEMES", 23, "#F3F8FF"),
        text(28, 65, "BUNDLED ILLUSTRATION ATLAS · STATIC DESIGN SAMPLES, NOT APP SCREENSHOTS", 12),
    ]
    for i, (scene, palette, label, effect) in enumerate(EXAMPLES):
        chunks += tile(scenes, scene, palette, 28 + i * 350, 90, 1, label, effect)
    chunks += [text(28, 340, "01 / REGION SILHOUETTES", 15, "#F3F8FF")]
    for i, scene in enumerate(IDS):
        chunks += tile(scenes, scene, "nora", 28 + i % 3 * 350, 360 + i // 3 * 140, .65, scenes[scene]["label"])
    chunks += [text(378, 798, "02 / SEASONAL PALETTES", 15, "#F3F8FF")]
    for i, name in enumerate(("spring", "summer", "autumn", "winter")):
        x, y = 378 + i % 2 * 300, 821 + i // 2 * 66
        chunks += [text(x, y, name.upper(), 10)]
        for j, color in enumerate(PALETTES[name]):
            chunks += [f'<rect x="{x+j*42}" y="{y+9}" width="35" height="19" rx="3" fill="#{color}"/>']
    chunks += [text(378, 975, "Decorative color only. VPN state and accessibility tokens are unchanged.", 11), "</svg>"]
    return "\n".join(chunks) + "\n"

if __name__ == "__main__":
    print(render(json.loads((HERE / "scenes.json").read_text(encoding="utf-8"))), end="")
