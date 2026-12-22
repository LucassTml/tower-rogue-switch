#!/usr/bin/env python3
"""Draws the home screen icon (256x256) from the game's own castle: icon.py <packaging/icon.png> <title font> <out.jpg>"""
import math
import random
import sys

from PIL import Image, ImageDraw, ImageFont

src, font, out = sys.argv[1:]
N = 128  # drawn small and doubled, like the game's pixel art
rnd = random.Random(7)
im = Image.new("RGB", (N, N))
px = im.load()
top, low = (30, 18, 48), (196, 92, 74)
for y in range(N):
    for x in range(N):
        t = min(1, y / 92)
        t = round(t * 9 + (0.25 if (x + y) % 2 else -0.25)) / 9  # a few bands, dithered
        px[x, y] = tuple(round(a + (b - a) * max(0, min(1, t)) ** 1.5) for a, b in zip(top, low))
d = ImageDraw.Draw(im)
for _ in range(26):
    x, y = rnd.randrange(N), rnd.randrange(52)
    px[x, y] = rnd.choice([(255, 236, 190), (190, 160, 210), (130, 100, 160)])
d.ellipse((94, 9, 113, 28), fill=(255, 232, 178))
d.ellipse((89, 6, 108, 25), fill=px[84, 14])
for base, amp, colour, step in ((84, 9, (92, 44, 76), 0.09), (92, 6, (58, 32, 62), 0.13)):
    for x in range(N):
        h = base - amp * math.sin(x * step + base) - amp * 0.5 * math.sin(x * step * 2.3)
        d.line((x, round(h), x, N), fill=colour)
for x in range(N):
    d.line((x, 101, x, N), fill=(52, 84, 54))
    d.line((x, 101, x, 101 + rnd.randrange(1, 4)), fill=(96, 142, 72))
for _ in range(90):
    x, y = rnd.randrange(N), rnd.randrange(105, N)
    px[x, y] = rnd.choice([(68, 104, 62), (40, 68, 48)])

castle = Image.open(src).convert("RGBA")
n = round(castle.width / 2.5)
small = Image.new("RGBA", (n, n))
for y in range(n):
    for x in range(n):
        p = castle.getpixel((min(255, int((x + 0.5) * 2.5)), min(255, int((y + 0.5) * 2.5))))
        small.putpixel((x, y), p if p[3] > 200 else (0, 0, 0, 0))
box = small.getbbox()
small = small.crop(box)
im.paste(small, ((N - small.width) // 2, 105 - small.height), small)
im = im.resize((256, 256), Image.NEAREST)

# The name, on the grass below the castle
d = ImageDraw.Draw(im)
name, size = "TWICE CURSED", 60
while True:
    f = ImageFont.truetype(font, size)
    l, t, r, b = d.textbbox((0, 0), name, font=f)
    if r - l <= 236:
        break
    size -= 1
x, y = (256 - (r - l)) // 2 - l, 230 - (b - t) // 2 - t
for dx in range(-3, 4):
    for dy in range(-3, 6):
        if abs(dx) + abs(dy) < 7:
            d.text((x + dx, y + dy), name, font=f, fill=(27, 14, 26))
d.text((x, y + 2), name, font=f, fill=(176, 104, 34))
d.text((x, y), name, font=f, fill=(250, 200, 84))
im.save(out, "JPEG", quality=97, subsampling=2)  # the console only shows 4:2:0
