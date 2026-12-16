#!/usr/bin/env python3
"""Builds AARC's launcher icons from tools/icon-source.png. Run from the repo root:  python3 tools/make_icons.py
Needs: pip install pillow numpy scipy.  Output: app/src/main/res/mipmap-*/ic_launcher_{foreground,monochrome}.png"""
import os
import numpy as np
from PIL import Image, ImageDraw
import scipy.ndimage as ndi

LEFT_BLUE = None        # None keeps the original indigo; set e.g. "#6379c2" to recolour the left foot of the "A" and the left eye
BACKGROUND = "#FFFFFF"  # adaptive-icon background layer (also written to values/ic_launcher_background.xml)
SAFE_RADIUS = 0.30      # artwork radius as a fraction of the adaptive canvas (0.30 ~ the 66dp safe zone)

res = 'app/src/main/res'
im = Image.open('tools/icon-source.png').convert('RGBA')
a = np.array(im)
alpha = a[..., 3]
rgb = a[..., :3].astype(int)
r, g, b = rgb[..., 0], rgb[..., 1], rgb[..., 2]
op = alpha > 128
green = op & (g > r + 60) & (g > b + 30)
red = op & (r > 200) & (g < 140)

# ---- optionally recolour the indigo parts ----
if LEFT_BLUE:
    cand = op & (b > 110) & (r < 100) & (g < 80)
    ref = np.median(rgb[cand], axis=0) if cand.any() else np.array([35, 0, 170])
    dist = np.sqrt(((rgb - ref) ** 2).sum(axis=2))
    indigo = (alpha > 0) & (dist < 110) & ~green & ~red
    target = [int(LEFT_BLUE[i:i + 2], 16) for i in (1, 3, 5)]
    a[indigo, :3] = target
    print("recoloured", int(indigo.sum()), "pixels from", ref.round().tolist(), "to", target)
im = Image.fromarray(a, 'RGBA')

# ---- artwork placement ----
ys, xs = np.where(alpha > 8)
bcx, bcy = (xs.min() + xs.max()) / 2, (ys.min() + ys.max()) / 2
rmax = np.sqrt((xs - bcx) ** 2 + (ys - bcy) ** 2).max()

# ---- monochrome (themed icon): head solid, the "A" ~60%, eyes cut out; Android only uses the alpha ----
eyes = ndi.binary_fill_holes(green) & ~green & op
factor = np.where(green, 1.0, 0.6)
factor = np.where(eyes, 0.0, factor)
mono = np.zeros_like(a)
mono[..., 3] = np.clip(alpha * factor, 0, 255).astype(np.uint8)
mono_im = Image.fromarray(mono, 'RGBA')
fg_im = im.convert('RGBa')  # premultiplied so resizing leaves no dark halos


def render(src, C, premult):
    s = (SAFE_RADIUS * C) / rmax
    scaled = src.resize((int(round(src.width * s)), int(round(src.height * s))), Image.LANCZOS)
    if premult:
        scaled = scaled.convert('RGBA')
    canvas = Image.new('RGBA', (C, C), (0, 0, 0, 0))
    canvas.paste(scaled, (int(round(C / 2 - bcx * s)), int(round(C / 2 - bcy * s))), scaled)
    return canvas


for d, c in {'mdpi': 108, 'hdpi': 162, 'xhdpi': 216, 'xxhdpi': 324, 'xxxhdpi': 432}.items():
    p = f'{res}/mipmap-{d}'
    os.makedirs(p, exist_ok=True)
    render(fg_im, c, True).save(f'{p}/ic_launcher_foreground.png')
    render(mono_im, c, False).save(f'{p}/ic_launcher_monochrome.png')

os.makedirs(f'{res}/mipmap-anydpi-v26', exist_ok=True)
xml = '''<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/ic_launcher_background" />
    <foreground android:drawable="@mipmap/ic_launcher_foreground" />
    <monochrome android:drawable="@mipmap/ic_launcher_monochrome" />
</adaptive-icon>
'''
for n in ('ic_launcher', 'ic_launcher_round'):
    open(f'{res}/mipmap-anydpi-v26/{n}.xml', 'w').write(xml)
os.makedirs(f'{res}/values', exist_ok=True)
open(f'{res}/values/ic_launcher_background.xml', 'w').write(
    f'<?xml version="1.0" encoding="utf-8"?>\n<resources>\n    <color name="ic_launcher_background">{BACKGROUND}</color>\n</resources>\n')

# ---- preview (circle mask + themed version) ----
if os.path.isdir('/mnt/user-data/outputs'):
    C = 432
    bg = tuple(int(BACKGROUND[i:i + 2], 16) for i in (1, 3, 5)) + (255,)

    def circle(bgcol, layer, tint=None):
        base = Image.new('RGBA', (C, C), bgcol)
        if tint:
            t = Image.new('RGBA', (C, C), tint)
            t.putalpha(layer.split()[3])
            layer = t
        base.alpha_composite(layer)
        m = Image.new('L', (C, C), 0)
        ImageDraw.Draw(m).ellipse((C * 0.083, C * 0.083, C * 0.917, C * 0.917), fill=255)
        out = Image.new('RGBA', (C, C), (235, 235, 235, 255))
        out.paste(base, (0, 0), m)
        return out

    p1 = circle(bg, Image.open(f'{res}/mipmap-xxxhdpi/ic_launcher_foreground.png'))
    p2 = circle((214, 226, 255, 255), Image.open(f'{res}/mipmap-xxxhdpi/ic_launcher_monochrome.png'), tint=(40, 52, 110, 255))
    prev = Image.new('RGBA', (C * 2 + 20, C), (235, 235, 235, 255))
    prev.paste(p1, (0, 0))
    prev.paste(p2, (C + 20, 0))
    prev.convert('RGB').save('/mnt/user-data/outputs/icon-preview.png')
