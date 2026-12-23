"""Render the existing Nora banner as GitHub-compatible motion (Pillow + Inkscape)."""
from pathlib import Path
from tempfile import TemporaryDirectory
import math
import subprocess
from PIL import Image, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "assets/readme"
WIDTH = 990
SCALE = WIDTH / 1320
FRAMES = 48

def point(angle, radius):
    return ((993 + math.cos(angle) * radius) * SCALE,
            (200 + math.sin(angle) * radius) * SCALE)

def render(base, t):
    glow = Image.new("RGBA", base.size)
    line = Image.new("RGBA", base.size)
    gd, ld = ImageDraw.Draw(glow), ImageDraw.Draw(line)
    theta = t * math.tau
    # Two distinct orbit signals, with long visible tails and no flashing.
    for radius, direction, phase, colour in (
        (152, 1, 0, (91, 222, 255)),
        (173, -1, 2.1, (182, 149, 255)),
    ):
        a = theta * direction + phase
        for j in range(24):
            p = point(a - direction * j * .027, radius)
            q = point(a - direction * (j+1) * .027, radius)
            alpha = int(210 * (1-j/24)**1.4)
            ld.line((p,q), fill=(*colour,alpha), width=3)
            gd.line((p,q), fill=(*colour,alpha//2), width=9)
        x,y = point(a,radius)
        gd.ellipse((x-9,y-9,x+9,y+9),fill=(*colour,220))
        ld.ellipse((x-4,y-4,x+4,y+4),fill=(*colour,255))
        ld.ellipse((x-1.6,y-1.6,x+1.6,y+1.6),fill=(234,247,255,255))
    # Travelling signals along existing circuit traces.
    for coords, phase in (((711,82,821,82),0),((1138,80,1291,80),.33),
                          ((738,317,829,317),.66),((1175,317,1315,317),.5)):
        x1,y1,x2,y2 = coords
        k=(t+phase)%1
        x=(x1+(x2-x1)*k)*SCALE; y=(y1+(y2-y1)*k)*SCALE
        alpha=int(240*math.sin(math.pi*k)**.5)
        gd.ellipse((x-8,y-8,x+8,y+8),fill=(92,201,255,alpha))
        ld.ellipse((x-3,y-3,x+3,y+3),fill=(156,230,255,alpha))
    return Image.alpha_composite(Image.alpha_composite(base, glow.filter(ImageFilter.GaussianBlur(5))),line).convert("RGB")

def main():
    with TemporaryDirectory() as temp:
        png=Path(temp)/"base.png"
        subprocess.run(["inkscape", str(ASSETS/"noraproxy-public.svg"),
                        f"--export-filename={png}", f"--export-width={WIDTH}"],check=True)
        raster=Image.open(png).convert("RGBA")
        base=Image.alpha_composite(Image.new("RGBA",raster.size,(11,16,30,255)),raster)
        frames=[render(base,i/FRAMES) for i in range(FRAMES)]
        # Shared palette avoids colour flicker and enables small delta frames.
        palette=frames[0].quantize(colors=256)
        frames=[frame.quantize(palette=palette,dither=Image.Dither.NONE) for frame in frames]
        frames[0].save(ASSETS/"noraproxy-motion.gif",save_all=True,append_images=frames[1:],
                       duration=100,loop=0,optimize=True,disposal=1)

if __name__=="__main__":
    main()
