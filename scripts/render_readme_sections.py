"""Generate compact accessible companion GIFs for the Persian README.
Requires Pillow with RAQM; fonts are the repository's licensed Vazirmatn.
The Markdown text remains the accessible and searchable source of truth.
"""
from pathlib import Path
import math
from PIL import Image, ImageDraw, ImageFont, ImageFilter, features

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "assets/readme"
WIDTH = 900
FRAMES = 36
FONT = ROOT / "site/fonts"
CYAN = (104, 221, 255)
PURPLE = (173, 156, 255)
WHITE = (232, 241, 255)
MUTED = (171, 190, 219)

def font(size, bold=True):
    return ImageFont.truetype(str(FONT / ("vazirmatn-bold.woff2" if bold else "vazirmatn-regular.woff2")),size)

def rtl(draw,x,y,value,size,color, bold=True):
    draw.text((x,y),value,font=font(size,bold),fill=color,anchor="rt",direction="rtl",language="fa")

def panel(height):
    im=Image.new("RGB",(WIDTH,height))
    px=im.load()
    for y in range(height):
        for x in range(WIDTH):
            t=x/(WIDTH-1)
            glow=max(0,1-math.hypot((x-100)/340,(y-height*.48)/(height*.9)))
            px[x,y]=(int(10+11*t+12*glow),int(18+9*t+27*glow),int(35+18*t+32*glow))
    d=ImageDraw.Draw(im)
    for x in range(18,WIDTH,34):
        d.line((x,8,x,height-8),fill=(22,36,55),width=1)
    for y in range(18,height,34):
        d.line((8,y,WIDTH-8,y),fill=(22,36,55),width=1)
    # Cover the text region with an unobtrusive flat surface.
    d.rounded_rectangle((190,12,WIDTH-12,height-12),radius=15,fill=(16,25,46))
    d.rounded_rectangle((1,1,WIDTH-2,height-2),radius=19,outline=(54,78,112),width=2)
    return im

def icon(draw, kind, x, y, color):
    if kind=="globe":
        draw.ellipse((x-21,y-21,x+21,y+21),outline=color,width=3)
        draw.ellipse((x-9,y-21,x+9,y+21),outline=color,width=2)
        draw.line((x-21,y,x+21,y),fill=color,width=2)
        draw.line((x-16,y-12,x+16,y-12),fill=color,width=2)
        draw.line((x-16,y+12,x+16,y+12),fill=color,width=2)
    elif kind=="stack":
        for dy in (-13,0,13):
            draw.rounded_rectangle((x-23,y+dy-5,x+23,y+dy+5),radius=4,outline=color,width=2)
    elif kind=="download":
        draw.line((x,y-24,x,y+12),fill=color,width=4)
        draw.line((x-12,y,x,y+12,x+12,y),fill=color,width=4,joint="curve")
        draw.line((x-22,y+17,x-22,y+23,x+22,y+23,x+22,y+17),fill=color,width=3,joint="curve")
    elif kind=="shield":
        draw.line((x,y-25,x+21,y-16,x+18,y+10,x,y+25,x-18,y+10,x-21,y-16,x,y-25),fill=color,width=3,joint="curve")
        draw.line((x-10,y,x-3,y+7,x+12,y-8),fill=color,width=3,joint="curve")
    else:
        draw.line((x-22,y+18,x-7,y+3,x+4,y+12,x+23,y-19),fill=color,width=3,joint="curve")
        for a,b in [(x-22,y+18),(x-7,y+3),(x+4,y+12),(x+23,y-19)]:
            draw.ellipse((a-3,b-3,a+3,b+3),fill=color)

def text_mask(size, x,y,text,fs):
    m=Image.new("L",size);rtl(ImageDraw.Draw(m),x,y,text,fs,255)
    return m

def title_strip(name, title, subtitle, kind, kicker):
    h=160; im=panel(h);d=ImageDraw.Draw(im)
    d.text((24,16),kicker,font=font(15),fill=MUTED)
    d.line((190,16,190,h-16),fill=(43,67,100),width=2)
    d.ellipse((45,46,141,142),outline=(57,99,148),width=2)
    d.ellipse((52,53,134,135),outline=(36,57,91),width=1)
    icon(d,kind,93,94,CYAN)
    rtl(d,WIDTH-37,25,title,45,WHITE)
    rtl(d,WIDTH-37,88,subtitle,25,MUTED,False)
    mask=text_mask(im.size,WIDTH-37,25,title,45)
    return im,mask,[(93,94,48)],[(220,139,WIDTH-37,139)]

def feature_panel():
    h=336;im=panel(h);d=ImageDraw.Draw(im)
    d.text((24,18),"NORA / FEATURES",font=font(15),fill=MUTED)
    d.line((190,16,190,h-16),fill=(43,67,100),width=2)
    entries=[
        ("مدیریت اشتراک‌ها","دسته‌بندی، به‌روزرسانی و نمایش اعتبار","stack",CYAN),
        ("انتخاب مسیر","جست‌وجو، سنجش پاسخ و انتخاب خودکار در اندروید","globe",PURPLE),
        ("تم‌های پویا","ظاهر هماهنگ با زمان و فصل","chart",CYAN),
    ]
    mask=Image.new("L",im.size)
    centers=[]; bars=[]
    for i,(title,sub,kind,color) in enumerate(entries):
        y=17+i*105
        d.rounded_rectangle((209,y,WIDTH-22,y+91),radius=13,fill=(22,35,59),outline=(49,67,96),width=1)
        rtl(d,WIDTH-43,y+9,title,34,WHITE)
        rtl(d,WIDTH-43,y+52,sub,22,MUTED,False)
        rtl(ImageDraw.Draw(mask),WIDTH-43,y+9,title,34,255)
        cy=y+49
        d.ellipse((62,cy-30,122,cy+30),outline=(58,91,136),width=2)
        icon(d,kind,92,cy,color)
        centers.append((92,cy,30));bars.append((228,y+80,WIDTH-44,y+80))
    return im,mask,centers,bars

def render(name, design):
    base,mask,centers,bars=design
    frames=[]
    for i in range(FRAMES):
        t=i/FRAMES;theta=math.tau*t
        overlay=Image.new("RGBA",base.size);draw=ImageDraw.Draw(overlay)
        for j,(cx,cy,r) in enumerate(centers):
            angle=theta+j*math.tau/3
            x=cx+math.cos(angle)*r;y=cy+math.sin(angle)*r
            draw.arc((cx-r,cy-r,cx+r,cy+r),math.degrees(angle)-65,math.degrees(angle),fill=(*CYAN,220),width=3)
            draw.ellipse((x-3,y-3,x+3,y+3),fill=(*WHITE,255))
        for j,(x1,y1,x2,y2) in enumerate(bars):
            p=(t+j*.2)%1
            q=x1+(x2-x1)*p
            draw.line((x1,y1,x2,y2),fill=(60,86,125,110),width=1)
            draw.line((max(x1,q-32),y1,min(x2,q+32),y2),fill=(*CYAN,220),width=2)
        # A smooth colour wash passes through the actual Persian glyphs.
        shine=Image.new("RGBA",base.size)
        s=ImageDraw.Draw(shine)
        cx=200+(WIDTH-200)*(.5-.5*math.cos(theta))
        for x in range(max(0,int(cx-100)),min(WIDTH,int(cx+101))):
            a=int(175*max(0,1-abs(x-cx)/100)**1.4)
            s.line((x,0,x,base.height),fill=(*CYAN,a))
        glyph_shine=Image.composite(shine,Image.new("RGBA",base.size),mask)
        composed=Image.alpha_composite(base.convert("RGBA"),overlay)
        composed=Image.alpha_composite(composed,glyph_shine).convert("RGB")
        frames.append(composed)
    palette=frames[0].quantize(colors=256)
    frames=[f.quantize(palette=palette,dither=Image.Dither.NONE) for f in frames]
    frames[0].save(ASSETS/f"section-{name}.gif",save_all=True,append_images=frames[1:],
        duration=130,loop=0,optimize=True,disposal=1)

if __name__=="__main__":
    if not features.check("raqm"):
        raise RuntimeError("Pillow RAQM is required for correct Persian shaping")
    render("intro",title_strip("intro","مدیریت هوشمند اتصال","اشتراک، مسیر و اتصال در یک تجربهٔ یکپارچه","globe","NORA / ABOUT"))
    render("features",feature_panel())
    render("download",title_strip("download","دریافت و ارتقا","نسخه‌های رسمی اندروید و ویندوز از گیت‌هاب","download","NORA / RELEASES"))
    render("community",title_strip("community","حریم خصوصی و مشارکت","گزارش خطا، مستندات و توسعهٔ متن‌باز","shield","NORA / COMMUNITY"))
