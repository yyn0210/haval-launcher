#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""Process the provided 简洛桌面 design into production app icons.

Source: src/source.png (a 1536px render with a dark presentation backdrop).
The artwork (cream tile, navy bar + two lens circles, grey screen with a cyan
glow) is kept exactly; only the backdrop, the outer shadow/bevel rim and the
noise at the silhouette are removed.

Pipeline:
  1. crop the tile (measured bounds), losing the 12px bevel/shadow rim
  2. upscale to 1024 and apply a light unsharp mask
  3. clean rounded-rect alpha (4x supersampled), 170px corner radius
  4. premultiplied-alpha downscale to every mipmap density

Usage:
    python process_icon.py --out out
"""
import argparse
import os

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

SRC = os.path.join(os.path.dirname(__file__), 'src', 'source.png')
# measured tile bounds in the source (1536x1536)
BBOX = (298, 284, 1239, 1246)
INSET = 12          # cut the render's bevel / outer shadow
RADIUS = 170        # corner radius at 1024
SIZES = (1024, 192, 144, 96, 72, 48)


def tile_rgba(src_path=SRC):
    src = Image.open(src_path).convert('RGB')
    x0, y0, x1, y1 = BBOX
    crop = src.crop((x0 + INSET, y0 + INSET, x1 - INSET, y1 - INSET))
    crop = crop.resize((1024, 1024), Image.LANCZOS)
    crop = crop.filter(ImageFilter.UnsharpMask(radius=1.1, percent=35, threshold=3))

    k = 4
    m = Image.new('L', (1024 * k, 1024 * k), 0)
    d = ImageDraw.Draw(m)
    e = k
    d.rounded_rectangle([e, e, 1024 * k - 1 - e, 1024 * k - 1 - e],
                        radius=RADIUS * k, fill=255)
    mask = m.resize((1024, 1024), Image.LANCZOS)

    rgba = crop.convert('RGBA')
    rgba.putalpha(mask)
    return rgba


def save(rgba, out_dir):
    os.makedirs(out_dir, exist_ok=True)
    rgba.save(os.path.join(out_dir, 'ic_launcher_1024.png'))
    arr = np.asarray(rgba).astype(np.float32) / 255.0
    # premultiplied base so downscaling never fringes at the alpha edge
    pm = np.dstack([arr[..., :3] * arr[..., 3:4], arr[..., 3:4]])
    base = Image.fromarray((np.clip(pm, 0, 1) * 255 + 0.5).astype(np.uint8), 'RGBA')
    for px in SIZES[1:]:
        im = base.resize((px, px), Image.LANCZOS)
        b = np.asarray(im).astype(np.float32) / 255.0
        a = b[..., 3:4]
        rgb = np.where(a > 1e-4, b[..., :3] / np.maximum(a, 1e-4), 0)
        Image.fromarray((np.dstack([np.clip(rgb, 0, 1), a]) * 255 + 0.5)
                        .astype(np.uint8), 'RGBA') \
            .save(os.path.join(out_dir, f'ic_launcher_{px}.png'))

    # previews on dark / light backgrounds
    for bg, name in (((12, 14, 20), 'dark'), ((240, 242, 246), 'light')):
        card = Image.new('RGB', (1024, 1024), bg)
        card.paste(rgba, (0, 0), rgba)
        card.save(os.path.join(out_dir, f'preview_{name}.png'))

    # size sheet
    pad, top = 18, 20
    sheet = Image.new('RGB', (sum(s + pad for s in SIZES[1:]) + 20,
                        max(SIZES[1:]) + top * 2), (12, 14, 20))
    x = 20
    for px in SIZES[1:]:
        im = Image.open(os.path.join(out_dir, f'ic_launcher_{px}.png')).convert('RGBA')
        sheet.paste(im, (x, top), im)
        x += px + pad
    sheet.save(os.path.join(out_dir, 'sizes.png'))


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--src', default=SRC)
    ap.add_argument('--out', default='out')
    args = ap.parse_args()
    save(tile_rgba(args.src), args.out)
    print(f'written to {args.out}')


if __name__ == '__main__':
    main()
