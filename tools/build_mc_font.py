#!/usr/bin/env python3
"""Builds docs/assets/minecraft.woff and minecraft-bold.woff from Minecraft 1.12.2's own bitmap font (font/ascii.png).
1 font pixel = 100 units, em = 8 px. usage: python tools/build_mc_font.py path/to/1.12.2.jar [outdir]
Needs: pip install fonttools pillow"""
import sys, os
from PIL import Image
from fontTools.fontBuilder import FontBuilder
from fontTools.pens.ttGlyphPen import TTGlyphPen

import io, zipfile
out = sys.argv[2] if len(sys.argv) > 2 else os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "docs", "assets")
with zipfile.ZipFile(sys.argv[1]) as z:
    im = Image.open(io.BytesIO(z.read("assets/minecraft/textures/font/ascii.png"))).convert("RGBA")
PX = 100
HI = "ÀÁÂÈÊËÍÓÔÕÚßãõğİıŒœŞşŴŵžȇ"  # first 32 cells are not used for ASCII; skipped

def cell(c):
    cx, cy = (c % 16) * 8, (c // 16) * 8
    return [[im.getpixel((cx + x, cy + y))[3] > 0 for x in range(8)] for y in range(8)]

# character -> cell index. ASCII 0x20..0x7E sit at their own code; the upper half follows the game's table.
upper = "ÇüéâäàåçêëèïîìÄÅÉæÆôöòûùÿÖÜø£Ø×ƒáíóúñÑªº¿®¬½¼¡«»" # 128..175
upper2 = "░▒▓│┤╡╢╖╕╣║╗╝╜╛┐└┴┬├─┼╞╟╚╔╩╦╠═╬╧╨╤╥╙╘╒╓╫╪┘┌█▄▌▐▀"  # 176..223
upper3 = "αβΓπΣσμτΦΘΩδ∞∅∈∩≡±≥≤⌠⌡÷≈°∙·√ⁿ²■"  # 224..255
cmap_cells = {chr(c): c for c in range(0x20, 0x7F)}
for base, s in ((128, upper), (176, upper2), (224, upper3)):
    for i, ch in enumerate(s):
        cmap_cells[ch] = base + i

def rows_from(strs):
    return [[ch == "#" for ch in r.ljust(8, ".")] for r in strs]

CUSTOM = {  # glyphs the game font does not have: drawn here in the same style
    "—": rows_from(["", "", "", "#######", "", "", "", ""]),
    "–": rows_from(["", "", "", "#####", "", "", "", ""]),
    "→": rows_from(["", "...#", "....#", "#######", "....#", "...#", "", ""]),
    "↗": rows_from(["", "..####", "....##", "...#.#", "..#...#", ".#", "", ""]),
    "…": rows_from(["", "", "", "", "", "", "#.#.#", ""]),
    "’": rows_from(["", "#", "#", "", "", "", "", ""]),
    "‘": rows_from(["", "#", "#", "", "", "", "", ""]),
    "“": rows_from(["", "#.#", "#.#", "", "", "", "", ""]),
    "”": rows_from(["", "#.#", "#.#", "", "", "", "", ""]),
    "·": None,  # comes from the table
}

def bitmap(ch):
    if ch in CUSTOM and CUSTOM[ch] is not None:
        return CUSTOM[ch]
    return cell(cmap_cells[ch])

def build(bold):
    chars = sorted(set(cmap_cells) | {c for c, v in CUSTOM.items() if v})
    glyphs, hmtx, cmap = {".notdef": None}, {}, {}
    order = [".notdef"]
    def draw(b, adv_extra):
        pen = TTGlyphPen(None)
        # merge horizontal runs; y: row 0 is the top of the cell, baseline is below row 6 (ascent 7)
        for y, row in enumerate(b):
            x = 0
            while x < 8:
                if row[x]:
                    x0 = x
                    while x < 8 and row[x]:
                        x += 1
                    w = (x - x0) + (1 if bold else 0)
                    l, r = x0 * PX, (x0 + w) * PX + 3
                    top, bot = (7 - y) * PX, (6 - y) * PX - 3
                    pen.moveTo((l, bot)); pen.lineTo((l, top)); pen.lineTo((r, top)); pen.lineTo((r, bot)); pen.closePath()
                else:
                    x += 1
        return pen.glyph()
    for ch in chars:
        b = bitmap(ch)
        lit = [x for row in b for x in range(8) if row[x]]
        if ch == " ":
            adv = 4
        elif not lit:
            adv = 4
        else:
            adv = max(lit) + 1 + 1
        if bold and lit:
            adv += 1
        name = "uni%04X" % ord(ch)
        order.append(name)
        glyphs[name] = draw(b, 0) if lit else TTGlyphPen(None).glyph()
        hmtx[name] = (adv * PX, 0)
        cmap[ord(ch)] = name
    pen = TTGlyphPen(None)
    for (l, bt, r, t) in ((0, -100, 600, 700),):
        pen.moveTo((l, bt)); pen.lineTo((l, t)); pen.lineTo((r, t)); pen.lineTo((r, bt)); pen.closePath()
        pen.moveTo((l + 100, bt + 100)); pen.lineTo((r - 100, bt + 100)); pen.lineTo((r - 100, t - 100)); pen.lineTo((l + 100, t - 100)); pen.closePath()
    glyphs[".notdef"] = pen.glyph(); hmtx[".notdef"] = (700, 0)
    fb = FontBuilder(800, isTTF=True)
    fb.setupGlyphOrder(order)
    fb.setupCharacterMap(cmap)
    fb.setupGlyf(glyphs)
    fb.setupHorizontalMetrics(hmtx)
    fb.setupHorizontalHeader(ascent=700, descent=-100, lineGap=0)
    fam = "Minecraft"
    fb.setupNameTable({"familyName": fam, "styleName": "Bold" if bold else "Regular"})
    fb.setupOS2(sTypoAscender=700, sTypoDescender=-100, sTypoLineGap=0, usWinAscent=700, usWinDescent=100,
                usWeightClass=700 if bold else 400, fsType=0)
    fb.setupPost()
    f = fb.font
    f.flavor = "woff"
    name = "minecraft-bold" if bold else "minecraft"
    f.save(os.path.join(out, name + ".woff"))
    print("wrote", name, len(chars), "glyphs")

build(False); build(True)
