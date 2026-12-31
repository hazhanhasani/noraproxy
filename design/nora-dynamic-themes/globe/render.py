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
# A fixed camera observes the earth turning around its geographic polar axis.
# Full globe render for reduced motion and a bounded sprite atlas for the rotating depiction.
def render_frame(size, longitude):
    # Inverse orthographic projection centred on 40°E, 27°N. The camera is editorial, not personal.
    S=size*2; axis=(np.arange(S,dtype=np.float32)+.5-S/2)/(S/2-3*S/768)
    x,y=np.meshgrid(axis,-axis); r2=x*x+y*y
    inside=r2<=1; z=np.sqrt(np.clip(1-r2,0,1)); lat0=np.deg2rad(27); lon0=np.deg2rad(longitude)
    lat=np.arcsin(np.clip(y*np.cos(lat0)+z*np.sin(lat0),-1,1)); lon=lon0+np.arctan2(x,z*np.cos(lat0)-y*np.sin(lat0)); lon=(lon+np.pi)%(2*np.pi)-np.pi
    ix=np.clip(np.rint((lon+np.pi)/(2*np.pi)*(W-1)).astype(int),0,W-1); iy=np.clip(np.rint((np.pi/2-lat)/np.pi*(H-1)).astype(int),0,H-1)
    land=(np.array(texture)[iy,ix]/255).astype(np.float32)
    # Diffuse key light and specular ocean sheen; dark limb makes the sphere read as solid.
    light=np.clip(-.52*x+.57*y+.64*z,0,1); limb=np.power(z,.58)
    noise=(np.sin(lon*45+np.sin(lat*17)*2.3)*np.cos(lat*37)+np.sin(lon*87+lat*62)*.45)*.5
    spec=np.power(np.clip(-.28*x+.30*y+.91*z,0,1),18)
    over=np.stack([8+24*light+18*spec,26+55*light+30*spec,53+76*light+33*spec],axis=-1)
    rock=np.stack([25+54*light+6*noise,73+83*light+9*noise,80+61*light+7*noise],axis=-1)
    # Higher latitude snow-tinted topography, with no attempt to portray current weather.
    ice=np.clip((np.abs(lat)-np.deg2rad(58))/np.deg2rad(25),0,1)*land
    rock=rock*(1-ice[...,None]*.32)+np.array([157,191,202])*ice[...,None]*.32
    rgb=over*(1-land[...,None])+rock*land[...,None]
    # Coastline is a subtle, analytic edge highlight rather than arbitrary network lines.
    edge=np.maximum(np.abs(np.roll(land,1,axis=0)-land),np.abs(np.roll(land,1,axis=1)-land))*inside
    edge=np.asarray(Image.fromarray((edge*255).astype('uint8')).filter(ImageFilter.GaussianBlur(.8)))/255
    rgb+=edge[...,None]*np.array([37,54,49])
    # Proper latitude/longitude graticule on the same projection, understated at 30-degree intervals.
    grid_lon=np.abs(((np.rad2deg(lon)+15)%30)-15); grid_lat=np.abs(((np.rad2deg(lat)+15)%30)-15)
    grid=np.exp(-np.minimum(grid_lon,grid_lat)**2/.22)*limb
    rgb+=grid[...,None]*np.array([12,23,29])
    rgb*= (.34+.66*limb)[...,None]
    # A thin blue atmospheric limb gives depth, not a neon wireframe.
    edge_glow=np.exp(-((np.sqrt(r2)-.982)/.025)**2)*inside
    rgb+=edge_glow[...,None]*np.array([20,62,81])*(.55+.45*light[...,None])
    rgba=np.concatenate([np.clip(rgb,0,255).astype('uint8'),(inside*255).astype('uint8')[...,None]],axis=-1)
    return Image.fromarray(rgba,'RGBA').resize((size,size),Image.Resampling.LANCZOS)

if __name__ == '__main__':
    render_frame(384,40).save(HERE/'nora_globe.png',optimize=True)
    frames, cell, cols = 120, 160, 10
    atlas=Image.new('RGBA',(cols*cell,(frames//cols)*cell))
    for i in range(frames):
        frame=render_frame(cell,40+360*i/frames)
        atlas.paste(frame,((i%cols)*cell,(i//cols)*cell))
    # Photographic JPEG avoids palette banding; clients clip to a perfect circle.
    atlas.convert('RGB').save(HERE/'nora_globe_spin.jpg',quality=91,subsampling=0,optimize=True,progressive=False)
