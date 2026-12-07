#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
"""Paint shell elevations at two texels per model unit and separate slope masks."""
import argparse
from math import ceil, radians, sqrt, tan
from random import Random

from PIL import Image, ImageDraw

from generate_shell_models import ASSETS, MATERIALS, PROFILES, TALL_SHELLS, slope_courses

OUT = ASSETS / "textures/block"
# In swatch order: foot, casing, collar, nose, edge, fin, fuze, recess.
PALETTES = {
    "cluster_bomb": ("#33393e", "#40454b", "#c3a339", "#b49a39", "#717a7f", "#464d53", "#c39c64", "#202329"),
    "airburst_shell": ("#bd9654", "#a7aaa6", "#eac341", "#d87228", "#c8ceca", "#796c54", "#cfaa60", "#302c28"),
    "railcannon_apfsds": ("#434853", "#707980", "#ff4838", "#c1cbd0", "#d3d9d8", "#515965", "#a68f73", "#34373c"),
    "heavy_he_shell": ("#c29752", "#acafa9", "#6b6960", "#4f5d3b", "#c3c6bb", "#686c61", "#ce9652", "#393b36"),
    "super_heavy_bomb": ("#383e44", "#41464c", "#51565c", "#393e45", "#60676d", "#44494e", "#b99466", "#292e33"),
    "fission_shell": ("#62676b", "#40454a", "#f1c82f", "#959c9c", "#b5baba", "#33383e", "#d6aa53", "#292d32"),
    "fusion_shell": ("#495158", "#606970", "#41484e", "#dce0dd", "#b5c0c1", "#667177", "#b89b64", "#31373d"),
}


def tint(color, shift):
    return tuple(max(0, min(255, int(color[i:i+2], 16) + shift)) for i in (1, 3, 5))


def stamp(pen, x, y, rows, ink):
    for j, row in enumerate(rows):
        for i, mark in enumerate(row):
            if mark == "#":
                pen.point((x+i, y+j), fill=ink)


def groove(pen, y, shadow, lip):
    pen.line((0, y, 31, y), fill=shadow)
    pen.line((0, y+1, 31, y+1), fill=lip)


def heavy(image, pen):
    # A few discontinuous mill marks follow the horizontal grain.
    rng = Random(380)
    for _ in range(22):
        x, y = rng.randrange(6, 26), rng.randrange(36, 55)
        pen.line((x, y, x+rng.choice((1, 2, 3)), y), fill=tint("#acafa9", rng.choice((-13, -8, 9, 14))))
    for x in range(0, 32, 3):
        pen.point((x, 33), fill="#9f9c8f")
        pen.point((x+1, 34), fill="#484941")
    groove(pen, 60, "#a78243", "#e2bd76")
    # Separate front elevation carries the cartridge label and the small case notch.
    image.paste(image.crop((0, 35, 32, 64)), (32, 35))
    pen.rectangle((43, 56, 52, 59), fill="#e7e3d5")
    stamp(pen, 44, 56, (".#.", "###", "#.#"), "#73634f")
    pen.line((48, 57, 51, 57), fill="#9c9381")
    pen.line((48, 58, 50, 58), fill="#9c9381")
    pen.rectangle((52, 52, 54, 53), fill="#51554f")
    pen.line((52, 54, 54, 54), fill="#bdbdb1")


def eagle(image, pen):
    for y in (21, 24, 58, 61, 73, 80, 86):
        groove(pen, y, "#292d33", "#555b61")
    image.paste(image.crop((0, 19, 32, 81)), (32, 19))
    # Winged skull stencil, cut through with the underlying gunmetal.
    stamp(pen, 42, 35, ("....#####....", "...#######...", "#.#########.#", "###..###..###",
                          ".##..###..##.", "...###.###...", "....#####....", "....#.#.#...."), "#e1e1d9")


def hellbomb(image, pen):
    # A single elevation wraps all four chamber walls. Rivets bracket inset panels.
    for x in (15, 21, 27, 32):
        pen.line((x, 25, x, 48), fill="#252b30")
        pen.line((x+1, 26, x+1, 47), fill="#656c70")
    for x in (18, 24, 30):
        for y in (26, 46):
            pen.point((x, y+1), fill="#252b30")
            pen.point((x, y), fill="#979b93")
    # One 15-texel facet. Three full stripe periods meet at every octagon edge.
    for x in range(15):
        for y in range(24):
            if y == 0:
                ink = "#30383c"
            elif y < 4:
                ink = "#f4c631" if (x+y) % 5 < 3 else "#303439"
            elif y in (4, 23) or x in (0, 7, 14):
                ink = "#686e70" if y == 4 or x == 0 else "#292f33"
            elif x in (1, 8):
                ink = "#5c6468"
            else:
                ink = tint("#41494d", (x//2+y//3)%4)
            pen.point((16+x, y), fill=ink)
    for x in (19, 27):
        for y in (7, 20):
            pen.point((x,y+1), fill="#292d31")
            pen.point((x,y), fill="#9b9f99")

    groove(pen, 52, "#c09928", "#ffd950")
    groove(pen, 59, "#666e70", "#a5aaab")

    # Both sides of each flap use this 14x37 tile. The last six model units
    # retreat toward the root. The narrow outer face ends at the bevel joint.
    clear = (0, 0, 0, 0)
    for row in range(37):
        y = (36.5-row)/2
        edge = min(14, 9 + 2*(y-.25)*tan(radians(22.5)))
        for col in range(14):
            color = "#42484d"
            if col+1 > edge:
                color = clear
            elif col+1 >= edge-1:
                color = "#ffcf31"
            elif col+1 >= edge-2:
                color = "#af8a26"
            elif col in (1, 2):
                color = ("#262c30", "#596066")[col-1]
            elif row in (1, 2, 31) or (row == 15 and 3 <= col <= 9):
                color = "#646b6d" if row in (2, 31) else "#2e3439"
            elif row in (4, 13, 17, 29) and col in (3, 9):
                color = "#969a90"
            elif row in (0, 36):
                color = "#d9b131"
            pen.point((64+col, 34+row), fill=color)
        pen.line((80, 34+row, 82, 34+row), fill="#f4c52c" if y >= 6 else clear)
    # End grain for the two possible UV orientations on the underside.
    for col in range(14):
        color = "#e8b82d" if col < 9 else clear
        pen.line((64+col, 73, 64+col, 75), fill=color)
        pen.line((85, 48+col, 87, 48+col), fill=color)


def shredder(image, pen):
    for y in (40, 45, 60, 76, 86):
        groove(pen, y, "#434b51", "#788288")
    pen.line((11, 35, 20, 35), fill="#c6ceca")
    pen.line((10, 57, 13, 57), fill="#beaa68")
    pen.line((18, 57, 21, 57), fill="#beaa68")
    stamp(pen, 12, 48, (".##..##.", ".##..##.", "..#..#..", "...##...",
                          "...##...", "..####..", ".######."), "#baa663")


def paint(shell):
    colors = dict(zip(MATERIALS, PALETTES[shell]))
    size = 64 if shell == "heavy_he_shell" else 128
    baseline = 96 if shell in TALL_SHELLS else 64
    image = Image.new("RGBA", (size, size), colors["recess"])
    pen = ImageDraw.Draw(image)
    for i, color in enumerate(PALETTES[shell]):
        tile = size//8
        u, v = size//2+(i % 4)*tile, (i // 4)*tile
        for y in range(tile):
            for x in range(tile):
                pen.point((u+x, v+y), fill=tint(color, (x*8//tile//3)*2-y*8//tile//3))
    for y in range(baseline):
        level = (baseline-.5-y)/2
        course = next((c for c in PROFILES[shell] if level < c[1]), PROFILES[shell][-1])
        _, top, width, material = course
        for x in range(48 if shell == "fission_shell" else 32):
            # Broad facets of light, sparse grain and a single edge glint.
            # Keep the contrast below the contrast of seams and insignia.
            u = (x+.5-(24 if shell == "fission_shell" else 16)+width)/(2*width)
            shine = 9 if .12 < u < .28 else -7 if u > .78 else 0
            grain = ((x//3 + y*5 + x*y//7) % 5)-2
            lip = 7 if 0 < top-level < .5 else 0
            pen.point((x, y), fill=tint(colors[material], shine+grain+lip))
    painters = {"heavy_he_shell": heavy, "super_heavy_bomb": eagle,
                "fission_shell": hellbomb, "fusion_shell": shredder}
    if shell == "cluster_bomb":
        # Two long dispenser doors, with a recessed join and a single latch each.
        pen.line((10, 45, 10, 32, 12, 30, 20, 30, 21, 31, 21, 45), fill="#31363b")
        pen.line((15, 31, 15, 45), fill="#30353b")
        for x in (12, 18):
            pen.point((x, 43), fill="#89908b")
        groove(pen, 49, "#30353b", "#4c5256")
    elif shell == "airburst_shell":
        rng = Random(110)
        for _ in range(35):
            x, y = rng.randrange(8, 24), rng.randrange(36, 55)
            pen.line((x, y, x+rng.randrange(1, 5), y), fill=tint("#a7aaa6", rng.choice((-11, 8, 12))))
        pen.line((8, 43, 24, 43), fill="#626660")
        stamp(pen, 10, 45, ("#.##.##", "#.#.#.#", "#.##.##"), "#575c58")
        groove(pen, 60, "#957140", "#dfba74")
        for x in range(0, 32, 3):
            pen.point((x, 33), fill="#b5a180")
            pen.point((x+1, 34), fill="#494a44")
    elif shell == "railcannon_apfsds":
        pen.line((14, 13, 14, 26), fill="#d4dddd")
        pen.line((14, 36, 14, 59), fill="#98a2aa")
    else:
        painters[shell](image, pen)
    return image


def paint_slopes(shell):
    size = 128 if shell == "fission_shell" else 64
    image = Image.new("RGBA", (size, size))
    if shell == "fission_shell":
        # True trapezoids carry their own outline. UVs select opaque steel on each facet.
        pen = ImageDraw.Draw(image)
        for y in range(23):
            for x in range(18):
                pen.point((x,y), fill=tint("#62696c", (x//2+y//2)%5 + (8 if y in (2,19) else 0)))
        for y in range(29,127):
            for x in range(15,113):
                dx, dz = abs(x+.5-64), abs(y+.5-78)
                depth = 48-max(dx,dz,(dx+dz)/sqrt(2))
                shade = 15 if int(depth) in (0,3,12) else -18 if int(depth) in (1,4,13) else (x//3+y//2)%5
                pen.point((x,y), fill=tint("#63696c", shade))
        return image
    color = PALETTES[shell][MATERIALS.index("nose")]
    for _, _, _, width, top, length, (u, v, U, V) in slope_courses(shell):
        for y in range(v, ceil(V)):
            # Keep every texel touched by the mathematical face, including both ridges.
            bottom = min(1, (y+1-v)/(V-v))
            inset = (U-u)*(1-top/width)*(1-bottom)/2
            for x in range(u, ceil(U)):
                if x+1 <= u+inset or x >= U-inset:
                    continue
                across = (x+.5-u)/(U-u)
                i, j = int(across*width*2), int((y+.5-v)/(V-v)*length*2)
                grain = ((i//2+j*3+i*j//5) % 5)-2
                shine = 5 if .2 < across < .36 else -5 if across > .76 else 0
                image.putpixel((x, y), (*tint(color, grain+shine), 255))
    return image


if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--shell", choices=PROFILES)
    only = parser.parse_args().shell
    for name in ([only] if only else PROFILES):
        paint(name).save(OUT / f"{name}.png")
        paint_slopes(name).save(OUT / f"{name}_slope.png")
