#!/usr/bin/env python3
"""Replaces the site's placeholder tiles with the real Minecraft 1.12.2 textures, from YOUR OWN game jar.

    python tools/extract_mc_textures.py [path/to/1.12.2.jar]

Writes docs/assets/tex/{dirt,stone,grass_top,cobblestone,options_background,widgets}.png and
cuts the hotbar frame (hotbar.png) and the button sprites (button.png, button_hover.png) out of widgets.png. The site tints them with the mod's own
theme colours (reflibquests/theme/Tok.java), so no other change is needed. The textures belong to Mojang.
"""
import os, sys, zipfile

WANTED = {
    "assets/minecraft/textures/blocks/dirt.png": "dirt.png",
    "assets/minecraft/textures/blocks/stone.png": "stone.png",
    "assets/minecraft/textures/blocks/grass_top.png": "grass_top.png",
    "assets/minecraft/textures/blocks/cobblestone.png": "cobblestone.png",
    "assets/minecraft/textures/gui/options_background.png": "options_background.png",
    "assets/minecraft/textures/gui/widgets.png": "widgets.png",
}
home = os.path.expanduser("~")
candidates = [sys.argv[1]] if len(sys.argv) > 1 else [
    os.path.join(os.environ.get("APPDATA", ""), ".minecraft", "versions", "1.12.2", "1.12.2.jar"),
    os.path.join(home, ".minecraft", "versions", "1.12.2", "1.12.2.jar"),
    os.path.join(home, "Library", "Application Support", "minecraft", "versions", "1.12.2", "1.12.2.jar"),
]
jar = next((c for c in candidates if os.path.isfile(c)), None)
if not jar:
    sys.exit("Could not find 1.12.2.jar; pass its path as the first argument.")
out = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "docs", "assets", "tex")
os.makedirs(out, exist_ok=True)
with zipfile.ZipFile(jar) as z:
    for src, dst in WANTED.items():
        with z.open(src) as f, open(os.path.join(out, dst), "wb") as g:
            g.write(f.read())
        print("wrote", dst)

try:
    from PIL import Image
    Image.open(os.path.join(out, "widgets.png")).convert("RGBA").crop((0, 0, 182, 22)).save(os.path.join(out, "hotbar.png"))
    w = Image.open(os.path.join(out, "widgets.png")).convert("RGBA")
    w.crop((0, 66, 200, 86)).save(os.path.join(out, "button.png"))
    w.crop((0, 86, 200, 106)).save(os.path.join(out, "button_hover.png"))
    print("wrote hotbar.png, button.png, button_hover.png")
except ImportError:
    print("Pillow missing: pip install pillow to cut hotbar.png")
