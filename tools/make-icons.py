#!/usr/bin/env python3
"""生成模块图标（各密度 PNG）。一次性脚本，可重复跑。"""
from PIL import Image, ImageDraw
import os

S = 1024
BG_TOP = (47, 107, 255)
BG_BOT = (109, 59, 255)
INK = (72, 84, 214)

out_dir = os.path.join(os.path.dirname(__file__), "..", "src", "main", "res")

img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
d = ImageDraw.Draw(img)
for y in range(S):
    t = y / (S - 1)
    d.line([(0, y), (S, y)], fill=(
        int(BG_TOP[0] + (BG_BOT[0] - BG_TOP[0]) * t),
        int(BG_TOP[1] + (BG_BOT[1] - BG_TOP[1]) * t),
        int(BG_TOP[2] + (BG_BOT[2] - BG_TOP[2]) * t),
        255))

mask = Image.new("L", (S, S), 0)
ImageDraw.Draw(mask).rounded_rectangle([0, 0, S - 1, S - 1], radius=228, fill=255)
img.putalpha(mask)

d = ImageDraw.Draw(img)
d.rounded_rectangle([250, 216, 774, 840], radius=76, fill=(255, 255, 255, 255))
d.rounded_rectangle([396, 164, 628, 296], radius=52, fill=(255, 255, 255, 255))
d.rounded_rectangle([452, 216, 572, 262], radius=22, fill=INK + (255,))
for y in (404, 512, 620):
    d.rounded_rectangle([330, y, 694, y + 40], radius=20, fill=INK + (255,))
d.rounded_rectangle([330, 620, 560, 660], radius=20, fill=INK + (255,))

sizes = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
for name, px in sizes.items():
    p = os.path.join(out_dir, "mipmap-" + name)
    os.makedirs(p, exist_ok=True)
    img.resize((px, px), Image.LANCZOS).save(os.path.join(p, "ic_launcher.png"))
print("icons written")
