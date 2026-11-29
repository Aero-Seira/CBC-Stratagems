#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
"""Draw the calling panel glyphs and equipment textures at their native resolution."""
from pathlib import Path

from PIL import Image, ImageDraw

TEXTURES = Path(__file__).resolve().parents[1] / "src/main/resources/assets/cbc_stratagems/textures"
INK, EARTH, RUST, CORAL = "#190301", "#4a1b16", "#7b342b", "#dc6455"
STEEL, IVORY = "#8c8178", "#ffffee"


def badge():
    image = Image.new("RGB", (32, 32), CORAL)
    pen = ImageDraw.Draw(image)
    pen.rectangle((1, 1, 30, 30), fill="#ab4c40")
    pen.line((1, 2, 1, 29), fill="#ac4c40")
    pen.line((30, 2, 30, 29), fill="#ac4c40")
    for y in (1, 30):
        pen.point((1, y), fill="#d05e50")
        pen.point((30, y), fill="#d15e50")
    pen.rectangle((2, 2, 29, 29), fill=INK)
    # A curved planetary grid anchors the silhouette, as on the two original badges.
    pen.polygon([(4, 28), (5, 24), (9, 20), (13, 18), (19, 18),
                 (23, 20), (27, 24), (28, 28)], fill=RUST)
    pen.polygon([(5, 27), (6, 24), (10, 21), (14, 19), (18, 19),
                 (22, 21), (26, 24), (27, 27)], fill=CORAL)
    pen.line([(9, 28), (10, 24), (12, 21), (15, 18)], fill=EARTH, width=2)
    pen.line([(23, 28), (22, 24), (20, 21), (17, 18)], fill=EARTH, width=2)
    pen.line((6, 23, 26, 23), fill=EARTH, width=2)
    return image


def flare(pen, x, y, radius):
    pen.polygon([(x, y-radius), (x+1, y-1), (x+radius, y), (x+1, y+1),
                 (x, y+radius), (x-1, y+1), (x-radius, y), (x-1, y-1)], fill=IVORY)


def shell(pen, x, y, width, length):
    pen.rectangle((x, y, x+width-1, y+length-2), fill=IVORY)
    pen.line((x, y, x+width-1, y), fill=STEEL)
    pen.point((x+width//2, y+length-1), fill=IVORY)


def eagle(pen):
    pen.polygon([(5, 12), (14, 6), (15, 3), (17, 3), (18, 6), (26, 12),
                 (26, 14), (18, 11), (18, 13), (20, 15), (16, 14),
                 (12, 15), (14, 13), (14, 11), (5, 14)], fill=IVORY)
    pen.line((6, 13, 13, 10), fill=STEEL)
    pen.line((19, 10, 25, 13), fill=STEEL)


def orbital(pen, kind):
    if kind == "gatling_barrage":
        for x, y in [(8, 5), (14, 4), (20, 6), (10, 12), (16, 11), (22, 13)]:
            shell(pen, x, y, 2, 5)
    elif kind == "airburst_strike":
        shell(pen, 15, 4, 3, 5)
        flare(pen, 16, 12, 5)
        for x, y in [(8, 15), (11, 18), (16, 19), (21, 18), (24, 15)]:
            pen.point((x, y), fill=IVORY)
    elif kind in ("smoke_strike", "gas_strike"):
        for x, y, r in [(9, 13, 4), (14, 10, 5), (20, 11, 4), (23, 14, 3)]:
            pen.ellipse((x-r, y-r, x+r, y+r), fill=STEEL)
            pen.ellipse((x-r, y-r, x+r-1, y+r-2), fill=IVORY)
        if kind == "gas_strike":
            pen.rectangle((12, 10, 14, 12), fill=INK)
            pen.rectangle((18, 10, 20, 12), fill=INK)
            pen.polygon([(16, 12), (14, 15), (18, 15)], fill=INK)
            for x in (12, 16, 20):
                pen.line((x, 16, x, 18), fill=IVORY)
        else:
            pen.line((7, 18, 16, 18), fill=IVORY)
            pen.line((19, 19, 25, 19), fill=STEEL)
    elif kind == "120mm_he_barrage":
        for x, y in [(7, 7), (14, 4), (21, 9)]:
            shell(pen, x, y, 3, 9)
    elif kind == "napalm_barrage":
        pen.polygon([(8, 18), (7, 12), (10, 14), (11, 7), (14, 11),
                     (17, 3), (18, 11), (22, 6), (21, 14), (25, 11),
                     (23, 17), (19, 20), (12, 20)], fill=IVORY)
        pen.polygon([(13, 19), (13, 15), (15, 16), (17, 11), (18, 16),
                     (20, 14), (18, 19)], fill=CORAL)
    elif kind == "walking_barrage":
        for x, y in [(7, 13), (14, 9), (21, 5)]:
            shell(pen, x, y, 3, 5)
            pen.line((x-1, y+6, x+3, y+6), fill=STEEL)
    elif kind == "railcannon_strike":
        pen.polygon([(20, 4), (24, 4), (14, 18), (10, 21)], fill=IVORY)
        pen.line((15, 5, 9, 15), fill=STEEL)
        pen.line((24, 10, 18, 18), fill=STEEL)
        flare(pen, 10, 20, 3)


def air_support(pen, kind):
    eagle(pen)
    if kind == "strafing_run":
        for x, y in [(9, 16), (14, 17), (19, 16)]:
            pen.line((x, y, x-3, y+5), fill=IVORY)
    elif kind == "airstrike":
        for x, y in [(9, 18), (15, 16), (21, 18)]:
            shell(pen, x, y, 2, 5)
    elif kind == "cluster_bomb":
        for x, y in [(11, 17), (16, 17), (21, 17), (8, 21), (13, 21), (19, 21), (24, 21)]:
            pen.rectangle((x-1, y, x, y+1), fill=IVORY)
    elif kind == "500kg_bomb":
        pen.polygon([(12, 16), (16, 17), (20, 16), (19, 19), (19, 22),
                     (17, 24), (15, 24), (13, 22), (13, 19)], fill=IVORY)
        pen.line((14, 19, 18, 19), fill=STEEL)


def nuclear_strike(pen, kind):
    if kind == "experimental_hellbomb":
        # A squat warning canister with a carry handle and ribbed side guards.
        pen.rectangle((13, 4, 18, 8), outline=STEEL, width=2)
        pen.polygon([(12, 7), (19, 7), (22, 10), (22, 18), (19, 21),
                     (12, 21), (9, 18), (9, 10)], fill=IVORY)
        for x in (8, 22):
            pen.rectangle((x, 11, x+1, 17), fill=STEEL)
        pen.line((11, 9, 20, 9), fill=STEEL)
        pen.polygon([(15, 10), (18, 10), (16, 13), (19, 13),
                     (14, 19), (15, 15), (12, 15)], fill=INK)
    elif kind == "shredder_nuke":
        # A wide mushroom cap and narrow stem above a ground-level shock ring.
        pen.ellipse((7, 21, 24, 25), outline=IVORY)
        pen.polygon([(13, 13), (19, 13), (17, 16), (17, 19), (20, 22),
                     (12, 22), (15, 19), (15, 16)], fill=IVORY)
        pen.polygon([(5, 12), (7, 8), (10, 8), (12, 5), (15, 5), (17, 4),
                     (20, 5), (22, 8), (25, 9), (27, 12), (25, 14),
                     (21, 14), (19, 16), (12, 16), (10, 14), (7, 14)], fill=IVORY)
        pen.line([(9, 11), (12, 13), (19, 13), (22, 11)], fill=STEEL)


def beacon_orbs():
    # Curved armor plates with a recessed lens and a light band that wraps away at the sides.
    shell = (
        ".....######.....",
        "...##ssslmm##...",
        "..#slhhlsmmdd#..",
        ".#slhhlssdmmds#.",
        ".#lhhlsssmdmmd#.",
        "#slhlssmmmdmmds#",
        "#mslssmm####mdm#",
        "#rmmssm#rCCr#mr#",
        "#Rrrmm#rCWWCrRr#",
        "#dRRRRRCCWWCRrd#",
        "#smrrRrrrCCrddm#",
        ".#slmmdm####dm#.",
        ".#mssmmdmmdddm#.",
        "..#mssmdmdddm#..",
        "...##smmddm##...",
        ".....######.....",
    )
    metal = {"#": "#151a21", "d": "#28303b", "m": "#424d58", "s": "#6d808b",
             "l": "#a5bbc1", "h": "#d9e5de"}
    # Charging successively lights the ring contacts, then saturates the lens.
    for stage, (ring, core, hot) in enumerate([
        ("#cb2443", "#fb3649", "#ffadb0"),
        ("#e22c50", "#ff4d59", "#ffd2c9"),
        ("#ff495c", "#ff7a76", "#fff4db"),
    ]):
        colors = dict(metal, r="#791c36", R=ring, C=core, W=hot)
        orb = Image.new("RGBA", (16, 16))
        pen = ImageDraw.Draw(orb)
        for y, row in enumerate(shell):
            for x, material in enumerate(row):
                if material != ".":
                    pen.point((x, y), fill=colors[material])
        if stage >= 1:
            pen.line((2, 8, 4, 9), fill=core)
            pen.point((13, 8), fill=core)
        if stage == 2:
            pen.line((4, 10, 7, 10), fill=hot)
            pen.point((12, 9), fill=hot)
            pen.line((8, 7, 9, 7), fill=core)
        suffix = ("", "_charging", "_charged")[stage]
        orb.save(TEXTURES / f"item/stratagem_device_beacon{suffix}.png")
        # Only the powered contacts bypass world lighting; preserve the shading on the shell.
        glow = Image.new("RGBA", orb.size)
        for y in range(orb.height):
            for x in range(orb.width):
                pixel = orb.getpixel((x, y))
                if pixel[0] > pixel[1] and pixel[3]:
                    glow.putpixel((x, y), pixel)
        glow.save(TEXTURES / f"item/stratagem_device_beacon{suffix}_glow.png")


def equipment():
    beacon_orbs()
    card = Image.new("RGBA", (16, 16))
    pen = ImageDraw.Draw(card)
    pen.polygon([(1, 3), (12, 3), (15, 6), (15, 12), (14, 13), (1, 13), (0, 12), (0, 4)], fill="#242a30")
    pen.polygon([(1, 4), (12, 4), (14, 6), (14, 11), (1, 11)], fill="#626e73")
    pen.rectangle((2, 5, 7, 10), fill="#263138")
    pen.polygon([(3, 8), (5, 6), (6, 7), (6, 9), (5, 8), (4, 9)], fill="#ffd04d")
    for x in (9, 11, 13):
        pen.line((x, 9, x, 11), fill="#cfb877")
    pen.line((9, 6, 12, 6), fill="#d1d8d5")
    card.save(TEXTURES / "item/stratagem_license.png")

    # Opaque control surface for both halves of the solid field terminal.
    terminal = Image.new("RGB", (16, 16), "#252b2d")
    pen = ImageDraw.Draw(terminal)
    pen.rectangle((1, 1, 14, 14), outline="#4c5253")
    pen.rectangle((3, 3, 12, 10), fill="#101718", outline="#707676")
    pen.line([(4, 8), (6, 8), (7, 6), (8, 8), (9, 5), (10, 6), (11, 6)], fill="#dcc77b")
    for x in (3, 5, 7, 9):
        pen.line((x, 12, x, 13), fill="#777976")
    pen.rectangle((11, 12, 12, 13), fill="#dc6455")
    (TEXTURES / "block").mkdir(exist_ok=True)
    terminal.save(TEXTURES / "block/stratagem_terminal_top.png")


def main():
    for prefix, painter, kinds in [
        ("orbital_", orbital, ("gatling_barrage", "airburst_strike", "smoke_strike", "120mm_he_barrage",
                              "napalm_barrage", "walking_barrage", "railcannon_strike", "gas_strike")),
        ("eagle_", air_support, ("strafing_run", "airstrike", "cluster_bomb", "500kg_bomb")),
        ("", nuclear_strike, ("experimental_hellbomb", "shredder_nuke")),
    ]:
        for kind in kinds:
            image = badge()
            painter(ImageDraw.Draw(image), kind)
            image.save(TEXTURES / f"icon/{prefix}{kind}.png")
    (TEXTURES / "ui").mkdir(exist_ok=True)
    arrow = Image.new("RGBA", (9, 9))
    ImageDraw.Draw(arrow).polygon([(4, 0), (8, 4), (8, 5), (5, 5), (5, 8),
                                  (3, 8), (3, 5), (0, 5), (0, 4)], fill="white")
    for i, direction in enumerate(("up", "left", "down", "right")):
        arrow.rotate(90*i).save(TEXTURES / f"ui/arrow_{direction}.png")
    equipment()


if __name__ == "__main__":
    main()
