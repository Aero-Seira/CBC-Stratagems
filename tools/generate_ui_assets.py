#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
"""Draw the calling panel glyphs and equipment textures at their native resolution."""
from math import cos, pi, sin
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter

TEXTURES = Path(__file__).resolve().parents[1] / "src/main/resources/assets/cbc_stratagems/textures"
INK, CORAL, IVORY = "#190301", "#dc6455", "#ffffee"
OLIVE, GOLD = "#2b271c", "#c4af66"


def frame(hellbomb=False):
    # Paint the native two-pixel rim separately to keep its bevel pixel-exact.
    image = Image.new("RGB", (32, 32), GOLD if hellbomb else CORAL)
    pen = ImageDraw.Draw(image)
    pen.rectangle((1, 1, 30, 30), fill="#9c8a4d" if hellbomb else "#ab4c40")
    if not hellbomb:
        for x, corner in ((1, "#d05e50"), (30, "#d15e50")):
            pen.line((x, 2, x, 29), fill="#ac4c40")
            for y in (1, 30):
                pen.point((x, y), fill=corner)
    return image


def globe(pen):
    # The equator is the flat base. The nearer parallel splits the visible
    # hemisphere into two tiers, bounded by a pair of elliptical meridians.
    pen.pieslice((32, 136, 224, 320), 180, 360, fill=CORAL)
    pen.arc((64, 132, 192, 324), 180, 360, fill=INK, width=9)
    pen.rectangle((120, 132, 131, 229), fill=INK)
    pen.rectangle((32, 170, 224, 179), fill=INK)


def eagle(pen):
    pen.polygon([(36, 99), (84, 83), (100, 36), (112, 48),
                 (112, 112), (48, 112)], fill=CORAL)
    pen.polygon([(36, 157), (121, 121), (157, 36), (184, 51),
                 (184, 163), (213, 192), (220, 220), (192, 213),
                 (163, 184), (51, 184)], fill=CORAL)


def wing_pair(pen, vertices, offset):
    for dx, dy in ((0, 0), (-offset, offset)):
        pen.polygon([(x+dx, y+dy) for x, y in vertices], fill=255)


def smoke(pen, eagle_cloud):
    # Stepped lobes leave a small pointed notch where each tier meets the next.
    # Sample a single quadrant and reflect it to keep the lobes symmetrical.
    quarter = [(136, 72)]
    def curve(control1, control2, end):
        start = quarter[-1]
        for i in range(1, 13):
            t = i / 12
            s = 1 - t
            quarter.append(tuple(s**3*a + 3*s*s*t*b + 3*s*t*t*c + t**3*d
                                 for a, b, c, d in zip(start, control1, control2, end)))
    curve((146, 72), (155, 77), (160, 85))
    curve((154, 87), (148, 91), (145, 95))
    quarter.append((168, 94))
    curve((178, 94), (186, 101), (186, 110))
    curve((178, 111), (172, 115), (167, 119))
    quarter.append((192, 118))
    curve((201, 116), (208, 123), (208, 132))
    right = quarter + [(x, 264-y) for x, y in reversed(quarter)]
    cloud = right + [(272-x, y) for x, y in reversed(right)]
    if eagle_cloud:
        pen.polygon(cloud, fill=255)
    else:
        pen.polygon([(128 + (x-136)*1.12, 64 + (y-72)*1.14) for x, y in cloud], fill=255)
        pen.ellipse((23, 128, 233, 325), fill=0)


def air_support(pen, kind):
    if kind == "strafing_run":
        for x, y in [(140, 39), (171, 70), (146, 72), (177, 103),
                     (50, 129), (83, 135), (81, 160), (114, 166)]:
            pen.polygon([(x, y), (x+25, y+25), (x+17, y+33), (x-8, y+8)], fill=255)
    elif kind == "airstrike":
        wing_pair(pen, [(171, 78), (182, 88), (181, 98), (184, 100), (192, 97),
                        (207, 113), (207, 131), (189, 131), (173, 115), (176, 106),
                        (174, 103), (163, 105), (154, 95), (166, 90)], 74)
    elif kind == "cluster_bomb":
        for x, y in [(188, 60), (188, 92), (188, 124), (60, 188), (92, 188), (124, 188)]:
            pen.ellipse((x-11, y-11, x+11, y+11), fill=255)
    elif kind == "500kg_bomb":
        pen.polygon([(92, 60), (110, 76), (108, 96), (112, 100), (129, 96),
                     (160, 127), (160, 160), (128, 160), (96, 128), (100, 112),
                     (96, 108), (76, 110), (60, 93), (84, 84)], fill=255)
    elif kind == "napalm_airstrike":
        wing_pair(pen, [(132, 72), (160, 72), (176, 88), (168, 72), (192, 83),
                        (192, 112), (184, 104), (184, 96), (173, 96), (164, 87),
                        (164, 112), (176, 112), (184, 120), (160, 120), (148, 108),
                        (148, 88)], 72)
    elif kind == "smoke_strike":
        smoke(pen, eagle_cloud=True)
    elif kind == "110mm_rocket_pods":
        wing_pair(pen, [(168, 76), (184, 92), (184, 104), (204, 124), (204, 140),
                        (188, 140), (168, 120), (156, 120), (140, 104), (168, 104)], 64)
        wing_pair(pen, [(148, 64), (160, 76), (160, 91), (148, 79)], 64)
        wing_pair(pen, [(128, 84), (143, 84), (155, 96), (140, 96)], 64)


def gas_mask(pen):
    pen.ellipse((88, 48, 168, 128), fill=255)
    pen.polygon([(76, 88), (180, 88), (180, 124), (149, 154), (156, 161),
                 (168, 148), (177, 156), (145, 187), (137, 179), (149, 167),
                 (143, 161), (135, 167), (121, 167), (113, 161), (107, 167),
                 (119, 179), (111, 187), (79, 156), (88, 148), (100, 161),
                 (107, 154), (76, 124)], fill=255)
    pen.polygon([(96, 87), (160, 87), (160, 112), (148, 127),
                 (128, 109), (108, 127), (96, 112)], fill=0)
    for x, y in [(128, 124), (113, 132), (143, 132), (128, 140),
                 (113, 148), (143, 148), (128, 156)]:
        pen.ellipse((x-5, y-5, x+5, y+5), fill=0)


def orbital(pen, kind):
    if kind == "gatling_barrage":
        for x, spans in [(100, [(53, 78), (96, 117), (134, 156)]),
                         (124, [(42, 64), (80, 99), (115, 135), (151, 174)]),
                         (156, [(53, 78), (96, 117), (134, 156)])]:
            for top, bottom in spans:
                pen.rectangle((x-7, top, x+6, bottom), fill=255)
    elif kind == "airburst_strike":
        pen.rectangle((120, 36, 132, 77), fill=255)
        star = []
        for i in range(16):
            angle = i * pi / 8 - pi / 2
            radius = 29 if i % 2 == 0 else 10
            star.append((128 + radius*cos(angle), 75 + radius*sin(angle)))
        pen.polygon(star, fill=255)
        for y in (102, 121, 145, 169):
            pen.rectangle((120, y, 132, y+10), fill=255)
        for direction in (-1, 1):
            for step in range(3):
                x, y = 128 + direction*(19+9*step), 107 + 23*step
                pen.regular_polygon(((x, y), 9), 4, rotation=direction*20, fill=255)
    elif kind == "120mm_he_barrage":
        for x in (80, 128, 176):
            pen.rectangle((x-12, 56, x+12, 67), fill=255)
            pen.polygon([(x-12, 81), (x+12, 81), (x+12, 116), (x+8, 120),
                         (x+8, 148), (x, 160), (x-8, 148), (x-8, 120),
                         (x-12, 116)], fill=255)
    elif kind == "walking_barrage":
        pen.rectangle((121, 40, 131, 128), fill=255)
        for y in (40, 63, 88, 117):
            pen.rectangle((151, y, 162, y+10), fill=255)
        for x, y, angle in [(108, 124, 12), (88, 131, 20), (69, 141, 28), (50, 153, 36)]:
            pen.regular_polygon(((x, y), 8.5), 4, rotation=angle, fill=255)
    elif kind == "railcannon_strike":
        for side in (-1, 1):
            pen.line([(128 + side*16*cos(pi*i/38), 36+i) for i in range(77)],
                     fill=255, width=9)
        pen.polygon([(112, 121), (144, 121), (144, 156), (136, 164),
                     (136, 189), (128, 200), (120, 189), (120, 164),
                     (112, 156)], fill=255)
    elif kind == "smoke_strike":
        smoke(pen, eagle_cloud=False)
    elif kind == "gas_strike":
        gas_mask(pen)
    elif kind == "napalm_barrage":
        flame = [(0, 0), (25, 24), (25, 52), (33, 32), (43, 64), (26, 81),
                 (17, 81), (17, 73), (25, 65), (14, 55), (14, 41), (-7, 62),
                 (4, 73), (4, 81), (-5, 81), (-18, 68), (-18, 46), (0, 28)]
        for x, y, scale in [(115, 63, 1), (65, 108, 0.70), (173, 108, 0.70)]:
            pen.polygon([(x+dx*scale, y+dy*scale) for dx, dy in flame], fill=255)


def corners(pen, color):
    for x, y, dx, dy in [(24, 24, 1, 1), (232, 24, -1, 1),
                         (24, 232, 1, -1), (232, 232, -1, -1)]:
        pen.polygon([(x, y), (x+32*dx, y), (x, y+32*dy)], fill=color)


def nuclear_strike(pen, kind):
    if kind == "experimental_hellbomb":
        pen.ellipse((74, 105, 182, 145), fill=255)
        pen.ellipse((89, 118, 167, 132), fill=0)
        pen.polygon([(112, 94), (144, 94), (134, 114), (131, 136), (133, 162),
                     (136, 177), (160, 152), (160, 188), (180, 168), (180, 188),
                     (200, 188), (180, 209), (76, 209), (56, 188), (76, 188),
                     (76, 168), (96, 188), (96, 152), (120, 177), (123, 162),
                     (120, 136), (121, 114)], fill=255)
        for x, y in [(96, 82), (107, 72), (128, 59), (149, 72), (160, 82)]:
            pen.ellipse((x-14, y-14, x+14, y+14), fill=255)
        pen.rectangle((96, 74, 160, 95), fill=255)
    else:
        # HD1 Shredder: forked exhaust, stabilizers and a tapered re-entry nose.
        pen.polygon([(26, 27), (56, 39), (75, 60), (66, 27), (86, 45),
                     (96, 70), (72, 94), (51, 86), (25, 62), (58, 72), (43, 54)], fill=255)
        pen.polygon([(104, 79), (114, 78), (113, 90), (137, 92), (118, 105),
                     (163, 153), (170, 152), (191, 174), (221, 221), (174, 191),
                     (152, 170), (153, 163), (105, 118), (92, 137), (90, 113),
                     (78, 114), (79, 104)], fill=255)
        pen.line((152, 170, 170, 152), fill=0, width=7)


def stratagem_icons():
    # All artwork below the rim is drawn in a 256-unit square. Drawing the
    # payload on a separate mask gives the entire silhouette one dark keyline.
    for prefix, painter, kinds in [
        ("orbital_", orbital, ("gatling_barrage", "airburst_strike", "smoke_strike", "120mm_he_barrage",
                               "napalm_barrage", "walking_barrage", "railcannon_strike", "gas_strike")),
        ("eagle_", air_support, ("strafing_run", "airstrike", "cluster_bomb", "500kg_bomb",
                                 "napalm_airstrike", "smoke_strike", "110mm_rocket_pods")),
        ("", nuclear_strike, ("experimental_hellbomb", "shredder_nuke")),
    ]:
        for kind in kinds:
            hellbomb = kind == "experimental_hellbomb"
            dark = OLIVE if hellbomb else INK
            art = Image.new("RGB", (256, 256), dark)
            pen = ImageDraw.Draw(art)
            if prefix == "orbital_":
                globe(pen)
            elif prefix == "eagle_":
                eagle(pen)
            else:
                corners(pen, GOLD if hellbomb else "#7b342b")
            mask = Image.new("L", art.size)
            painter(ImageDraw.Draw(mask), kind)
            art.paste(dark, mask=mask.filter(ImageFilter.MaxFilter(17)))
            badge = art.resize((32, 32), Image.Resampling.BOX)
            # Steepen fractional edge coverage so narrow ivory strokes keep
            # their contrast after the GUI samples every other texel.
            coverage = mask.resize(badge.size, Image.Resampling.BOX)
            coverage = coverage.point(lambda v: max(0, min(255, (v-110)*1.65 + 128)))
            badge.paste(IVORY, mask=coverage)
            image = frame(hellbomb)
            image.paste(badge.crop((2, 2, 30, 30)), (2, 2))
            image.save(TEXTURES / f"icon/{prefix}{kind}.png")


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
    stratagem_icons()
    (TEXTURES / "ui").mkdir(exist_ok=True)
    arrow = Image.new("RGBA", (9, 9))
    ImageDraw.Draw(arrow).polygon([(4, 0), (8, 4), (8, 5), (5, 5), (5, 8),
                                  (3, 8), (3, 5), (0, 5), (0, 4)], fill="white")
    for i, direction in enumerate(("up", "left", "down", "right")):
        arrow.rotate(90*i).save(TEXTURES / f"ui/arrow_{direction}.png")
    equipment()


if __name__ == "__main__":
    main()
