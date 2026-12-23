"""Generate Nora's cohesive, Persian-first GitHub motion artwork.
Uses the application's own icon and repository's licensed Vazirmatn fonts.
Requires Pillow with RAQM; all core documentation also remains Markdown.
"""
from pathlib import Path
import math
from PIL import Image, ImageDraw, ImageFont, ImageFilter, features

ROOT=Path(__file__).resolve().parents[1]
ASSETS=ROOT/"assets/readme"
WIDTH=1200
FRAMES=40
NAVY=(6,15,28)
ICE=(226,246,255)
CYAN=(87,222,252)
BLUE=(113,164,255)
MUTED=(166,189,213)
FONTS=ROOT/"site/fonts"

def font(size,bold=True):
    return ImageFont.truetype(str(FONTS/("vazirmatn-bold.woff2" if bold else "vazirmatn-regular.woff2")),size)

def fa(d,x,y,s,size,col=ICE,bold=True,anchor="rt"):
    d.text((x,y),s,font=font(size,bold),fill=col,anchor=anchor,direction="rtl",language="fa")

def plate(h):
    im=Image.new("RGB",(WIDTH,h));p=im.load()
    for y in range(h):
        for x in range(WIDTH):
            a=math.exp(-((x-280)/480)**2-((y-h*.48)/(h*.65))**2)
            b=math.exp(-((x-1080)/520)**2-((y-h*.72)/(h*.85))**2)
            p[x,y]=(int(6+3*a+5*b),int(15+19*a+3*b),int(28+30*a+13*b))
    d=ImageDraw.Draw(im);d.rounded_rectangle((1,1,WIDTH-2,h-2),radius=29,outline=(40,65,88),width=2)
    return im

def icon_on(im,x,y,side=172):
    icon=Image.open(ROOT/"native-vpn/assets/nora_icon.jpg").convert("RGB").resize((side,side),Image.Resampling.LANCZOS)
    mask=Image.new("L",icon.size);ImageDraw.Draw(mask).rounded_rectangle((0,0,side-1,side-1),radius=39,fill=255)
    im.paste(icon,(x-side//2,y-side//2),mask)

def hero():
    h=382;im=plate(h);d=ImageDraw.Draw(im);cx,cy=265,191
    for radius,col in [(137,(30,67,91)),(155,(35,71,100)),(174,(23,46,74))]:
        d.ellipse((cx-radius,cy-radius,cx+radius,cy+radius),outline=col,width=2)
    icon_on(im,cx,cy,176)
    d.text((1145,50),"N O R A P R O X Y",font=font(25),fill=CYAN,anchor="rt")
    fa(d,1145,111,"اتصال، به سبک نورا",72)
    fa(d,1145,210,"مدیریت هوشمند اشتراک‌ها و مسیرها",36,MUTED,False)
    fa(d,1145,267,"رایگان و متن‌باز  |  اندروید و ویندوز",27,MUTED,False)
    d.rounded_rectangle((1015,329,1145,333),radius=2,fill=CYAN)
    mask=Image.new("L",im.size);fa(ImageDraw.Draw(mask),1145,111,"اتصال، به سبک نورا",72,255)
    return im,mask,[(cx,cy,155),(cx,cy,137)],[(1015,331,1145,331)]

def features_panel():
    h=224; im=plate(h);d=ImageDraw.Draw(im)
    mask=Image.new("L",im.size); m=ImageDraw.Draw(mask)
    centers=[]; segments=[]
    # Right-to-left order. Three genuine product pillars, no repeated boxes.
    for j,(cx,label,subtitle,kind) in enumerate([(1000,"اشتراک‌ها","مدیریت یکپارچه","stack"),(600,"انتخاب مسیر","سنجش و انتخاب","globe"),(200,"تم‌های پویا","هماهنگ با محیط","spark")]):
        cy=63
        d.ellipse((cx-38,cy-38,cx+38,cy+38),outline=(57,106,139),width=2)
        col=CYAN if j!=1 else BLUE
        if kind=="stack":
            for y in (-10,0,10):d.rounded_rectangle((cx-17,cy+y-4,cx+17,cy+y+4),radius=3,outline=col,width=2)
        elif kind=="globe":
            d.ellipse((cx-17,cy-17,cx+17,cy+17),outline=col,width=2)
            d.ellipse((cx-7,cy-17,cx+7,cy+17),outline=col,width=2)
            d.line((cx-17,cy,cx+17,cy),fill=col,width=2)
        else:
            d.line((cx-19,cy+11,cx-7,cy-2,cx+3,cy+7,cx+18,cy-17),fill=col,width=3,joint="curve")
            d.ellipse((cx+14,cy-21,cx+22,cy-13),fill=col)
        fa(d,cx,112,label,42,anchor="mt")
        fa(m,cx,112,label,42,255,anchor="mt")
        fa(d,cx,170,subtitle,27,MUTED,False,anchor="mt")
        centers.append((cx,cy,38))
        if j<2: segments.append((cx-350,63,cx-50,63))
    for x1,y1,x2,y2 in segments: d.line((x1,y1,x2,y2),fill=(34,65,93),width=1)
    return im,mask,centers,segments

def make(name, art):
    base,mask,orbits,bars=art
    frames=[]
    for i in range(FRAMES):
        t=i/FRAMES;theta=t*math.tau
        glow=Image.new("RGBA",base.size);gd=ImageDraw.Draw(glow)
        crisp=Image.new("RGBA",base.size);d=ImageDraw.Draw(crisp)
        for j,(x,y,r) in enumerate(orbits):
            a=theta*(1 if j%2==0 else -1)+j*2.4
            px=x+math.cos(a)*r;py=y+math.sin(a)*r
            start=math.degrees(a)-45;end=math.degrees(a)
            col=CYAN if j%2==0 else BLUE
            d.arc((x-r,y-r,x+r,y+r),start,end,fill=(*col,230),width=4)
            gd.ellipse((px-11,py-11,px+11,py+11),fill=(*col,200))
            d.ellipse((px-4,py-4,px+4,py+4),fill=(*ICE,255))
        for j,(x1,y1,x2,y2) in enumerate(bars):
            p=(t+j*.37)%1;cx=x1+(x2-x1)*p
            a=int(175*math.sin(math.pi*p)**.5)
            d.line((max(x1,cx-18),y1,min(x2,cx+18),y2),fill=(*CYAN,a),width=2)
        shine=Image.new("RGBA",base.size);s=ImageDraw.Draw(shine)
        cx=WIDTH*(.5-.5*math.cos(theta))
        for x in range(max(0,int(cx-140)),min(WIDTH,int(cx+141))):
            a=int(205*max(0,1-abs(x-cx)/140)**1.6)
            s.line((x,0,x,base.height),fill=(*CYAN,a))
        glyphs=Image.composite(shine,Image.new("RGBA",base.size),mask)
        f=Image.alpha_composite(base.convert("RGBA"),glow.filter(ImageFilter.GaussianBlur(8)))
        frames.append(Image.alpha_composite(Image.alpha_composite(f,crisp),glyphs).convert("RGB"))
    # Shared colour palette with samples spanning the loop, avoiding colour flicker.
    sample=Image.new("RGB",(WIDTH,base.height*3))
    for j,k in enumerate((0,FRAMES//4,FRAMES//2)):sample.paste(frames[k],(0,j*base.height))
    palette=sample.quantize(colors=256)
    frames=[f.quantize(palette=palette,dither=Image.Dither.NONE) for f in frames]
    frames[0].save(ASSETS/name,save_all=True,append_images=frames[1:],duration=120,loop=0,optimize=True,disposal=1)
    if name=="noraproxy-motion.gif":base.save(ASSETS/"noraproxy-static.png",optimize=True)

if __name__=="__main__":
    if not features.check("raqm"):raise RuntimeError("Persian text requires RAQM")
    make("noraproxy-motion.gif",hero())
    make("nora-product-motion.gif",features_panel())
