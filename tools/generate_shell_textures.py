#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
"""Paint original 64px strike-shell atlases. Run from any directory with Pillow."""
from math import hypot
from pathlib import Path

from PIL import Image, ImageDraw

OUT = Path(__file__).resolve().parents[1] / "src/main/resources/assets/cbc_stratagems/textures/block"
# Body, machined edges, painted identification marks.
PALETTES = {
    "heavy_he_shell": ("#677047", "#93714e", "#efc34a"),
    "super_heavy_bomb": ("#414c58", "#515c68", "#eeae27"),
    "fission_shell": ("#575e62", "#656d72", "#f1b62d"),
    "fusion_shell": ("#d0d9da", "#9ba8b3", "#deb44b"),
}
BRASS = "#ba8150"
RED = "#a63c48"
INK = "#272b32"
GLYPHS = {
    "0": ("111", "101", "101", "101", "111"), "3": ("111", "001", "011", "001", "111"),
    "5": ("111", "100", "111", "001", "111"), "8": ("111", "101", "111", "101", "111"),
    "I": ("111", "010", "010", "010", "111"), "V": ("101", "101", "101", "101", "010"),
}


def tint(color, amount):
    return tuple(max(0, min(255, int(color[i:i + 2], 16) + amount)) for i in (1, 3, 5))


def stencil(pen, x, y, label, color):
    for letter in label:
        for row, bits in enumerate(GLYPHS[letter]):
            for col, bit in enumerate(bits):
                if bit == "1":
                    pen.point((x + col, y + row), fill=color)
        x += 4


def paint(shell, body, edge, yellow):
    image = Image.new("RGBA", (64, 64))
    pen = ImageDraw.Draw(image)
    # Two adjacent 16x64 facet panels. Each model unit in height is two texels.
    def band(low, high, color, striped=False):
        top, end = 64 - round(high * 2), 64 - round(low * 2)
        for y in range(top, end):
            for x in range(32):
                base = INK if striped and (x + y) % 12 < 5 else color
                shine = 16 if y == top else -15 if y == end - 1 else 0
                pen.point((x, y), fill=tint(base, shine + (x % 16) // 4 - 2))

    for y in range(64):
        for x in range(32):
            u = x % 16
            mill = (x * 3 + y * 7 + (x * y) % 5) % 7 - 3
            value = (8 - abs(u - 6)) + mill - (9 if u == 15 else 0)
            pen.point((x, y), fill=tint(body, value))
    if shell == "heavy_he_shell":
        for low, high in [(0, 1), (2, 3.5), (4, 5.5)]:
            band(low, high, BRASS)
        band(12.5, 14.5, yellow)
        band(15, 15.75, yellow)
        band(21.5, 24, "#697079")
        stencil(pen, 2, 41, "380", "#e0d7aa")
        pen.line((19, 42, 27, 42), fill="#c1bd93")
        pen.line((19, 44, 23, 44), fill="#b0ac87")
    elif shell == "super_heavy_bomb":
        band(5.5, 6.5, "#79828a")
        band(13, 16, yellow, True)
        band(21.5, 23.5, RED)
        band(29, 31, "#939797")
        stencil(pen, 2, 42, "500", "#b9c4bd")
    elif shell == "fission_shell":
        band(1.5, 3, "#80878a")
        band(5, 7.5, yellow, True)
        band(17.5, 20, yellow, True)
        band(10, 14, INK)
        for x in range(1, 32, 4):
            pen.rectangle((x, 38, x + 1, 41), fill="#df6c22")
            pen.line((x, 39, x, 40), fill="#ffdf77")
        band(21, 22.5, "#81898c")
        for y in (19, 59):
            for x in (3, 12, 19, 28):
                pen.rectangle((x, y, x + 1, y + 1), fill="#373b40")
                pen.point((x, y), fill="#bec1b3")
    else:
        band(0, 4, INK)
        band(5, 6.5, yellow)
        band(11.5, 12.5, "#455665")
        band(14, 16, yellow, True)
        for low in (17.5, 21):
            band(low, low + 1.5, "#277998")
            pen.line((0, 63 - round(2 * low) - 1, 31, 63 - round(2 * low) - 1), fill="#91f5ff")
        band(29, 31, RED)
        band(31, 32, "#333946")
        stencil(pen, 3, 43, "IV", "#435565")
        pen.line((19, 43, 26, 43), fill="#6d7f8a")
        pen.line((19, 45, 23, 45), fill="#6d7f8a")

    # Octagonal shoulder lid and annular underside. The bore exposes the
    # recessed socket/nozzle behind the perimeter when viewed from below.
    for ox, oy, size, bore in [(32, 0, 32, False), (32, 48, 16, True)]:
        for v in range(size):
            for u in range(size):
                dx, dz = (2 * (i + .5) / size - 1 for i in (u, v))
                if abs(dx) + abs(dz) > 2 ** .5 or (bore and max(abs(dx), abs(dz)) < .49):
                    continue
                rim = max(abs(dx), abs(dz), (abs(dx) + abs(dz)) / 2 ** .5)
                spin = (int(hypot(dx, dz) * 32) % 3 - 1) * 2
                pen.point((ox + u, oy + v), fill=tint(body if not bore else edge,
                          spin + (12 if rim > .91 else -5) - round(4 * dz)))

    # 16px equipment tiles: fin/rail steel, terminal face, dark recess, fuze metal.
    for x in range(16):
        for y in range(16):
            bevel = (13 if x in (1, 2) else -13 if x in (0, 14, 15) else 0)
            pen.point((32 + x, 32 + y), fill=tint(edge, bevel + (x + 3 * y) % 5))
            pen.point((48 + x, 32 + y), fill=tint("#383e44", bevel))
            if x < 8:
                pen.point((48 + x, 48 + y), fill=tint("#323a40", (x + y) % 4 - 2))
            else:
                pen.point((48 + x, 48 + y), fill=tint("#c79350", bevel + (y % 4) * 5))
    # Edge flashes and discrete fasteners stay legible on the fin webs and rails.
    pen.line((34, 34, 44, 34), fill=tint(edge, 24))
    pen.line((34, 45, 44, 45), fill=tint(edge, -24))
    for x, y in [(34, 33), (44, 33), (34, 46), (44, 46)]:
        pen.point((x, y), fill="#b9c0ba")
    pen.rectangle((50, 34, 61, 40), fill="#141d26")
    pen.rectangle((51, 35, 60, 39), fill="#24515c")
    pen.line((52, 38, 54, 36, 56, 38, 59, 36), fill="#89ffef")
    for x in (51, 54, 57):
        pen.rectangle((x, 43, x + 1, 44), fill="#efaf4e")
    if shell in ("super_heavy_bomb", "fusion_shell"):
        # A triangular web with a separately modelled sloping metal edge.
        for y in range(16):
            for x in range(16):
                color = edge
                if x >= 12:
                    color = yellow if shell == "super_heavy_bomb" else RED
                if y == x or x == 1:
                    color = tint(color, 32)
                pen.point((48 + x, 32 + y), fill=color if x <= y else (0, 0, 0, 0))
    pen.line((57, 52, 62, 52), fill="#ecd096")
    pen.line((59, 56, 60, 56), fill="#80512e")
    return image


if __name__ == "__main__":
    OUT.mkdir(parents=True, exist_ok=True)
    for name, palette in PALETTES.items():
        paint(name, *palette).save(OUT / f"{name}.png")
