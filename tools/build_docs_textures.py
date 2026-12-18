"""Procedurally draws 16x16 grayscale-ish block-like tiles (original art, not Mojang assets).
The CSS tints them with background-blend-mode: multiply, the way the mod tints its textures."""
import random, sys
from PIL import Image
out = sys.argv[1]

def tile(name, fn, seed):
    r = random.Random(seed)
    im = Image.new("RGB", (16, 16))
    for y in range(16):
        for x in range(16):
            im.putpixel((x, y), fn(x, y, r))
    im.save(f"{out}/{name}.png")

def clamp(v): return max(0, min(255, int(v)))

def dirt(x, y, r):
    base = r.choice([(134, 96, 67), (121, 85, 58), (147, 109, 77), (110, 77, 52), (134, 96, 67), (100, 70, 48)])
    if r.random() < .08: base = (150, 150, 150)  # small stones
    return base

def stone(x, y, r):
    v = r.choice([125, 128, 131, 120, 134, 117, 128, 126])
    return (v, v, v)

def grass(x, y, r):
    v = r.choice([232, 244, 255, 224, 238, 250, 228, 255])
    return (v, v, v)

pts = None
def cobble(x, y, r):
    global pts
    if pts is None:
        pts = [(random.Random(9).randint(0, 15), random.Random(i).randint(0, 15)) for i in range(7)]
        rr = random.Random(5)
        pts = [(rr.randint(0, 15), rr.randint(0, 15)) for _ in range(7)]
    best = []
    for i, (px, py) in enumerate(pts):
        d = min(((x - px + dx) ** 2 + (y - py + dy) ** 2) for dx in (-16, 0, 16) for dy in (-16, 0, 16))
        best.append((d, i))
    best.sort()
    d1, i1 = best[0]; d2, _ = best[1]
    shade = 110 + (i1 * 23) % 45
    if (d2 ** .5 - d1 ** .5) < 1.1:
        shade = 62
    shade += r.randint(-6, 6)
    return (clamp(shade),) * 3

tile("dirt", dirt, 1); tile("stone", stone, 2); tile("grass_top", grass, 3); tile("cobblestone", cobble, 4)

import shutil; shutil.copy(f"{out}/dirt.png", f"{out}/options_background.png")
