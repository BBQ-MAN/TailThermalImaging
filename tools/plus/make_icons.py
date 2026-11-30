#!/usr/bin/env python3
# Copyright (C) 2026 BBQ-MAN (Kelvinscope+ changes)
# SPDX-License-Identifier: GPL-3.0-or-later
"""
Builds the launcher icons from docs/plus/images/icon-1024.png (a full-bleed 1024 px
picture on a flat dark navy): adaptive foreground and monochrome layers, the legacy
square and round mipmaps, the notification glyph, and the 512 px icon (docs/plus/images/icon-512.png).

    python3 tools/plus/make_icons.py          # needs Pillow only
"""
import os
from PIL import Image, ImageChops, ImageDraw, ImageFilter

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..")
SRC = os.path.join(ROOT, "docs/plus/images/icon-1024.png")
RES = os.path.join(ROOT, "app/src/main/res")
BG = (19, 25, 45)  # the flat navy of the source; also the adaptive background colour
DENS = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}
SAFE = 66 / 108  # the adaptive icon's always-visible circle, as a share of the 108 dp canvas

src = Image.open(SRC).convert("RGB")
# Silhouette: whatever differs from the navy, holes closed, the screen cut out again
# with only the flame left in it, so the one-colour icon still reads as camera + tail.
diff = ImageChops.difference(src, Image.new("RGB", src.size, BG)).convert("L")
mask = diff.point(lambda v: 255 if v > 9 else 0).filter(ImageFilter.MaxFilter(9)).filter(ImageFilter.MinFilter(9))
filled = mask.copy()
ImageDraw.floodfill(filled, (0, 0), 128)
solid = filled.point(lambda v: 0 if v == 128 else 255)
ImageDraw.Draw(solid).rectangle((0, 924, src.size[0], src.size[1]), fill=0)  # the soft floor shadow
screen = Image.new("L", src.size, 0)
ImageDraw.Draw(screen).rounded_rectangle((392, 182, 796, 460), 26, fill=255)
flame = src.convert("L").point(lambda v: 255 if v > 110 else 0)
flame = flame.filter(ImageFilter.MinFilter(7)).filter(ImageFilter.MaxFilter(7)).filter(ImageFilter.MaxFilter(15)).filter(ImageFilter.MinFilter(15))
mono = ImageChops.subtract(solid, ImageChops.subtract(screen, ImageChops.multiply(screen, flame)))
bbox = solid.getbbox()


def save(img, path):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    img.save(path, optimize=True)


for name, d in DENS.items():
    canvas = round(108 * d)
    for kind in ("foreground", "monochrome"):
        crop_src = src.convert("RGBA") if kind == "foreground" else Image.merge("RGBA", (Image.new("L", src.size, 255),) * 3 + (mono,))
        if kind == "foreground":
            crop_src.putalpha(255)
        x0, y0, x1, y1 = bbox
        piece = crop_src.crop((x0, y0, x1, y1))
        side = max(x1 - x0, y1 - y0)
        k = canvas * SAFE / side
        piece = piece.resize((round((x1 - x0) * k), round((y1 - y0) * k)), Image.LANCZOS)
        out = Image.new("RGBA", (canvas, canvas), BG + (255,) if kind == "foreground" else (0, 0, 0, 0))
        out.alpha_composite(piece, ((canvas - piece.width) // 2, (canvas - piece.height) // 2))
        save(out, f"{RES}/mipmap-{name}/ic_launcher_{kind}.png")

    # Legacy (pre-26) icons: the whole picture, square with softened corners, and a circle.
    px = round(48 * d)
    sq = src.resize((px, px), Image.LANCZOS).convert("RGBA")
    big = Image.new("L", (px * 4, px * 4), 0)
    ImageDraw.Draw(big).rounded_rectangle((0, 0, px * 4 - 1, px * 4 - 1), px * 4 // 6, fill=255)
    sq.putalpha(big.resize((px, px), Image.LANCZOS))
    save(sq, f"{RES}/mipmap-{name}/ic_launcher.png")
    rd = src.resize((px, px), Image.LANCZOS).convert("RGBA")
    big = Image.new("L", (px * 4, px * 4), 0)
    ImageDraw.Draw(big).ellipse((0, 0, px * 4 - 1, px * 4 - 1), fill=255)
    rd.putalpha(big.resize((px, px), Image.LANCZOS))
    save(rd, f"{RES}/mipmap-{name}/ic_launcher_round.png")

    # Notification glyph: 24 dp, the silhouette tight in its box, white on transparent.
    g = round(24 * d)
    x0, y0, x1, y1 = bbox
    side = max(x1 - x0, y1 - y0)
    k = (g - 2 * d) / side
    a = mono.crop((x0, y0, x1, y1))
    a = a.resize((round((x1 - x0) * k), round((y1 - y0) * k)), Image.LANCZOS)
    glyph = Image.new("RGBA", (g, g), (255, 255, 255, 0))
    white = Image.new("RGBA", a.size, (255, 255, 255, 255))
    white.putalpha(a)
    glyph.alpha_composite(white, ((g - a.width) // 2, (g - a.height) // 2))
    save(glyph, f"{RES}/drawable-{name}/ic_stat_lan.png")

store = src.resize((512, 512), Image.LANCZOS)
store.save(f"{ROOT}/docs/plus/images/icon-512.png")
