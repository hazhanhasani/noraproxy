"""Generate a fixed, decorative orthographic globe from public-domain Natural Earth land.
No runtime geography, IP lookup, route markers, telemetry or network access.
Requires numpy and Pillow only for regenerating the checked-in raster, not at app build/runtime.
"""
from pathlib import Path
import hashlib
import json
import numpy as np
from PIL import Image, ImageDraw, ImageFilter

HERE=Path(__file__).resolve().parent
SOURCE_SHA256='9e0729ee253ca7d7a5c4ae9395fb1902264c5377c52e224d13dd85010e2835d9'
raw=(HERE/'land.geojson').read_bytes()
assert hashlib.sha256(raw).hexdigest()==SOURCE_SHA256
features=json.loads(raw)['features']
# Rasterize the public land polygons into an offline texture. No borders or labels.
W,H=2880,1440
texture=Image.new('L',(W,H),0)
d=ImageDraw.Draw(texture)
def point(coord):
    lon,lat=coord[:2]
    return ((lon+180)/360*(W-1),(90-lat)/180*(H-1))
for feature in features:
    geom=feature['geometry']; assert geom['type']=='Polygon'
    for i,ring in enumerate(geom['coordinates']):
        d.polygon([point(p) for p in ring],fill=255 if i==0 else 0)
# Deterministic three-dimensional value noise. It is sampled on the sphere,
# so colour detail stays attached to the map and never slides across the seam.
rng=np.random.default_rng(2027)
noise_field=rng.uniform(-1,1,(64,64,64)).astype(np.float32)
def sphere_noise(x,y,z,scale,shift=0):
    q=[(v+1)*scale+shift for v in (x,y,z)]
    idx=[np.floor(v).astype(np.int32) for v in q]
    f=[v-i for v,i in zip(q,idx)]
    f=[v*v*(3-2*v) for v in f]
    result=np.zeros_like(x)
    for dx in (0,1):
        for dy in (0,1):
            for dz in (0,1):
                w=(f[0] if dx else 1-f[0])*(f[1] if dy else 1-f[1])*(f[2] if dz else 1-f[2])
                result+=w*noise_field[(idx[0]+dx)%64,(idx[1]+dy)%64,(idx[2]+dz)%64]
    return result

# A fixed camera observes the earth turning around its geographic polar axis.
# Full globe render for reduced motion and a bounded sprite atlas for the rotating depiction.
def render_frame(size, longitude, supersample=2):
    # Inverse orthographic projection centred on 40°E, 27°N. The camera is editorial, not personal.
    S=size*supersample; axis=(np.arange(S,dtype=np.float32)+.5-S/2)/(S/2-3*S/768)
    x,y=np.meshgrid(axis,-axis); r2=x*x+y*y
    inside=r2<=1; z=np.sqrt(np.clip(1-r2,0,1)); lat0=np.deg2rad(27); lon0=np.deg2rad(longitude)
    lat=np.arcsin(np.clip(y*np.cos(lat0)+z*np.sin(lat0),-1,1)); lon=lon0+np.arctan2(x,z*np.cos(lat0)-y*np.sin(lat0)); lon=(lon+np.pi)%(2*np.pi)-np.pi
    ix=np.clip(np.rint((lon+np.pi)/(2*np.pi)*(W-1)).astype(int),0,W-1); iy=np.clip(np.rint((np.pi/2-lat)/np.pi*(H-1)).astype(int),0,H-1)
    land=(np.array(texture)[iy,ix]/255).astype(np.float32)
    # A softly directional studio light, a restrained blue atmosphere and
    # a shadow terminator give the sphere physical depth. The colours and
    # atmospheric wisps are editorial, not live terrain or weather data.
    direct=np.clip(-.46*x+.56*y+.69*z,0,1)
    shade=.20+.80*np.power(direct,.68)
    limb=np.power(z,.42)
    # Organic, multiscale colour relief, anchored to Earth coordinates.
    sx=np.cos(lat)*np.cos(lon); sy=np.sin(lat); sz=np.cos(lat)*np.sin(lon)
    broad=sphere_noise(sx,sy,sz,4.0)
    medium=sphere_noise(sx,sy,sz,12.0,13)
    fine=sphere_noise(sx,sy,sz,28.0,29)
    detail=.4*medium+.6*fine
    dry=np.clip(.65*(1-np.abs(np.abs(lat)-.40)/.42)+.45*broad,.0,1.)
    green=np.array([30,111,100]); sandstone=np.array([179,158,105])
    ground=green*(1-dry[...,None])+sandstone*dry[...,None]
    ground+=detail[...,None]*np.array([38,44,37])
    ice=np.clip((np.abs(lat)-np.deg2rad(60))/np.deg2rad(22),0,1)*land
    ground=ground*(1-ice[...,None]*.86)+np.array([186,214,224])*ice[...,None]*.86
    spec=np.power(np.clip(-.28*x+.30*y+.91*z,0,1),24)
    ocean=np.array([9,43,86])+broad[...,None]*np.array([7,13,22])
    ocean+=spec[...,None]*np.array([18,37,48])
    # Thin coastal glow is taken from the projected land shape itself.
    coast=np.asarray(Image.fromarray((land*255).astype('uint8')).filter(ImageFilter.GaussianBlur(2.2)))/255
    ocean+=np.clip(coast-land,0,1)[...,None]*np.array([21,61,65])
    rgb=ocean*(1-land[...,None])+ground*land[...,None]
    # Atmospheric filaments are subtle, geographic-rotation coherent
    # and non-meteorological; no artificial route markers or glowing cities.
    flow=.72*medium+.40*fine+.66*broad
    cloud=np.clip((flow-.13)/.72,0,1)**1.35
    alpha=cloud[...,None]*.44
    rgb=rgb*(1-alpha)+np.array([191,219,229])*alpha
    rgb*=shade[...,None]*(.60+.40*limb[...,None])
    # Subtle aerial perspective, with a bright thin limb and soft inner scatter.
    air=(1-z)**2 * (0.25+.75*direct)
    rgb+=air[...,None]*np.array([11,36,64])
    edge_glow=np.exp(-((np.sqrt(r2)-.982)/.025)**2)*inside
    rgb+=edge_glow[...,None]*np.array([19,64,101])*(.55+.45*direct[...,None])
    rgba=np.concatenate([np.clip(rgb,0,255).astype('uint8'),(inside*255).astype('uint8')[...,None]],axis=-1)
    return Image.fromarray(rgba,'RGBA').resize((size,size),Image.Resampling.LANCZOS)

if __name__ == '__main__':
    render_frame(768,40).save(HERE/'nora_globe.png',optimize=True)
    frames, cell, cols = 180, 144, 14
    atlas=Image.new('RGBA',(cols*cell,((frames+cols-1)//cols)*cell))
    for i in range(frames):
        frame=render_frame(cell,40+360*i/frames)
        atlas.paste(frame,((i%cols)*cell,(i//cols)*cell))
    # Photographic JPEG avoids palette banding; clients clip to a perfect circle.
    atlas.convert('RGB').save(HERE/'nora_globe_spin.jpg',quality=89,subsampling=0,optimize=True,progressive=False)

    # High-DPI atlas pages: same 180 projections with 240 detail pixels per
    # cell; bounded under 2048² per texture. The low-memory atlas remains.
    for page in range(3):
        hd=Image.new('RGB',(1920,1920))
        for j in range(60):
            i=page*60+j
            frame=render_frame(240,40+360*i/180)
            hd.paste(frame.convert('RGB'),((j%8)*240,(j//8)*240))
        hd.save(HERE/f'nora_globe_hd_{page}.jpg',quality=90,subsampling=0,optimize=True,progressive=False)
