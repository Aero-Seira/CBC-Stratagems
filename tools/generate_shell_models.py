#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
"""Build four original strike-shell meshes, mountings and item views in Minecraft units."""
import json
import re
from itertools import product
from math import cos, radians, sin, sqrt
from pathlib import Path

ASSETS = Path(__file__).resolve().parents[1] / "src/main/resources/assets/cbc_stratagems"
SIDES = ("north", "east", "south", "west")
DIRECTIONS = (*SIDES, "up", "down")
EDGE, SCREEN, DARK, BRASS = (32, 32, 48, 48), (48, 32, 64, 48), (48, 48, 56, 64), (56, 48, 64, 64)
LID, SOCKET = (32, 0, 64, 32), (32, 48, 48, 64)


def face(pixels, light=0):
    value = {"uv": [round(n / 4, 4) for n in pixels], "texture": "#casing"}
    if light:
        value["neoforge_data"] = {"block_light": light, "sky_light": light, "ambient_occlusion": False}
    return value


def element(name, start, end, faces, rotation=None):
    part = {"name": name, "from": [round(n, 5) for n in start], "to": [round(n, 5) for n in end], "faces": faces}
    if rotation:
        part["rotation"] = rotation
    return part


def box(name, x1, y1, z1, x2, y2, z2, tile=EDGE, sides=DIRECTIONS):
    return element(name, (x1, y1, z1), (x2, y2, z2), {d: face(tile) for d in sides})


def turn(part, quarter):
    """Rotate a fin, bracket or rail without using unsupported 90-degree element angles."""
    def point(x, y, z):
        for _ in range(quarter):
            x, z = 16 - z, x
        return [x, y, z]

    a, b = point(*part["from"]), point(*part["to"])
    faces = {}
    for direction, material in part["faces"].items():
        if direction in SIDES:
            direction = SIDES[(SIDES.index(direction) + quarter) % 4]
        faces[direction] = material
    rot = part.get("rotation")
    if rot:
        # The canonical inclined fin edge rotates about +Z.
        rot = {"origin": point(*rot["origin"]), "axis": ("z", "x")[quarter % 2],
               "angle": rot["angle"] * (1, -1, -1, 1)[quarter]}
    return element(part["name"], map(min, zip(a, b)), map(max, zip(a, b)), faces, rot)


def hull(sections):
    """Eight true flats per course, plus only the exposed shoulder at each joint."""
    parts = []
    for i, (name, low, high, r) in enumerate(sections):
        a = r * (sqrt(2) - 1)
        light = 11 if name in ("vent drum", "containment I", "containment II") else 0
        for diagonal in (False, True):
            rot = {"origin": [8, 8, 8], "axis": "y", "angle": 45} if diagonal else None
            u = 16 if diagonal else 0
            side = face((u, 64 - 2 * high, u + 16, 64 - 2 * low), light)
            for rx, rz, pair in [(a, r, ("north", "south")), (r, a, ("east", "west"))]:
                parts.append(element(name, (8-rx, low, 8-rz), (8+rx, high, 8+rz),
                                     {d: side for d in pair}, rot))
        caps = {}
        if i == 0 or r > sections[i-1][3]:
            caps["down"] = face(SOCKET if i == 0 else LID)
        if i + 1 == len(sections) or r > sections[i+1][3]:
            caps["up"] = face(LID)
        if caps:
            parts.append(element(name + " rim", (8-r, low, 8-r), (8+r, high, 8+r), caps))

    # The open end plate surrounds a dark inset with four inward-facing walls.
    half = sections[0][3] / 2
    wall = box("socket liner", 8+half, 0, 8-half, 8+half+.1, 1.5, 8+half, DARK, ("west",))
    parts.extend(turn(wall, n) for n in range(4))
    parts.append(box("socket back", 8-half, 1.5, 8-half, 8+half, 1.5, 8+half, DARK, ("down",)))
    # All courses have the same octagonal cross-section factor. It cancels
    # when computing the axial centroid of the filled casing.
    weights = [(high-low)*r*r for _, low, high, r in sections]
    balance = sum(w*(low+high)/2 for w, (_, low, high, _) in zip(weights, sections)) / sum(weights)
    return parts, balance


def fins(inner, outer, foot, tip, thickness):
    """A solid trapezoidal fin, with two trimmed cheeks and a 45-degree leading edge."""
    x1, x2, z1, z2 = 8+inner, 8+outer, 8-thickness/2, 8+thickness/2
    run = outer-inner
    mid, y = (x1+x2)/2, tip+run/2
    web = element("swept fin web", (x1, tip, z1), (x2, tip+run, z2),
                  {"south": face(SCREEN), "north": face((64, 32, 48, 48))})
    lip = element("leading edge", (mid-run/sqrt(2), y, z1), (mid+run/sqrt(2), y, z2),
                  {"up": face(EDGE)}, {"angle": -45, "axis": "z", "origin": [mid, y, 8]})
    foot = box("fin heel", x1, foot, z1, x2, tip, z2, sides=("north", "south", "east", "down"))
    return [turn(part, n) for n in range(4) for part in (foot, web, lip)]


def hoop(name, y1, y2, outer, inner, tile):
    bar = box(name, 8+inner, y1, 8-outer, 8+outer, y2, 8+inner, tile)
    return [turn(bar, n) for n in range(4)]


def heavy():
    return hull([
        ("boat-tail heel", 0, 1.25, 4.35), ("boat-tail bevel", 1.25, 2, 4.9),
        ("lower copper band", 2, 3.5, 5.85), ("band channel", 3.5, 4, 5.5),
        ("upper copper band", 4, 5.5, 6), ("HE casing", 5.5, 15.75, 5.7),
        ("ogive heel", 15.75, 17.5, 5.35), ("ogive", 17.5, 19, 4.75),
        ("ogive", 19, 20.5, 3.85), ("ogive", 20.5, 21.75, 2.85),
        ("impact socket", 21.75, 22.5, 1.8), ("impact tip", 22.5, 23.3, .95),
        ("striker", 23.3, 24, .4),
    ])


def eagle():
    parts, balance = hull([
        ("tail spindle", 0, 3, 3.2), ("tail cone", 3, 6.5, 3.55),
        ("tail cone", 6.5, 8.5, 4.15), ("tail cone", 8.5, 10.5, 4.9),
        ("aft fairing", 10.5, 12, 5.55), ("bomb casing", 12, 20, 5.9),
        ("forward fairing", 20, 21.5, 5.45), ("arming collar", 21.5, 23.5, 4.9),
        ("penetrator", 23.5, 25, 3.95), ("penetrator", 25, 26.5, 3.05),
        ("penetrator", 26.5, 28, 2.15), ("probe", 28, 29.5, 1.25),
        ("probe", 29.5, 30.3, .75), ("striker", 30.3, 31, .4),
    ])
    parts.extend(fins(2.5, 6.8, .35, 3, .9))
    parts.extend(hoop("tail shroud", 0, 2, 7, 6.35, EDGE))
    for y in (12, 17.2):
        parts.extend([box("rack lug foot", 13.55, y, 7.25, 14.95, y+.5, 8.75),
                      box("rack lug foot", 13.55, y+1.65, 7.25, 14.95, y+2.15, 8.75),
                      box("rack lug bridge", 14.95, y, 7.25, 15.5, y+2.15, 8.75)])
    return parts, balance


def hellbomb():
    parts, balance = hull([
        ("armored foot", 0, 1.5, 7.25), ("bolted flange", 1.5, 3, 7.9),
        ("base skirt", 3, 5, 7.55), ("lower hazard drum", 5, 10, 7.05),
        ("vent drum", 10, 14, 6.45), ("upper hazard drum", 14, 20.5, 7.05),
        ("shoulder flange", 20.5, 22.5, 7.75), ("crown", 22.5, 24, 6.75),
        ("reinforced dome", 24, 25.4, 5.45), ("dome crown", 25.4, 26.5, 3.7),
        ("service plug", 26.5, 27.3, 1), ("striker", 27.3, 28, .4),
    ])
    # The rails stand clear of the recessed hot waist between their bolted shoes.
    rail = [box("rail shoe", 14.45, y, 6.45, 16, y+2.4, 9.55) for y in (3, 18.4)]
    rail.append(box("shock rail", 15.05, 5.4, 6.95, 15.85, 18.4, 9.05))
    parts.extend(turn(p, n) for n in range(4) for p in rail)
    # Offset the terminal sideways on the forward face, beside the bumper.
    parts.append(box("terminal backplate", 2.25, 11.5, -.45, 6.55, 17.25, 3.65))
    panel = box("arming terminal", 2.5, 12, -1, 6.3, 16.8, -.45, DARK)
    panel["faces"]["north"] = face(SCREEN, 10)
    parts.append(panel)
    for x in (3.9, 10.9):
        for z in (6, 9):
            parts.append(box("lifting eye foot", x, 24.75, z, x+1.2, 27.35, z+.85))
        parts.append(box("lifting eye bridge", x, 27.35, 6, x+1.2, 28, 9.85))
    return parts, balance


def shredder():
    parts, balance = hull([
        ("nozzle bell", 0, 1, 4.15), ("nozzle throat", 1, 2.5, 3.7),
        ("aft thrust plate", 2.5, 4, 5.6), ("aft booster", 4, 6.5, 6.25),
        ("titanium booster", 6.5, 14, 6), ("stage coupling", 14, 16, 6.2),
        ("upper stage", 16, 17.5, 5.45), ("containment I", 17.5, 19, 5.75),
        ("reactor casing", 19, 21, 5.35), ("containment II", 21, 22.5, 5.65),
        ("reentry collar", 22.5, 23.5, 5.25), ("heat shield", 23.5, 25, 4.65),
        ("heat shield", 25, 26.5, 3.85), ("reentry cone", 26.5, 28, 3.0),
        ("reentry cone", 28, 29.5, 2.1), ("red tip", 29.5, 30.5, 1.35),
        ("tip ferrule", 30.5, 31.3, .8), ("striker", 31.3, 32, .4),
    ])
    return parts + fins(3.25, 10, 0, 2.75, 1.15), balance


def transform(angles, shift, scale):
    return {"rotation": angles, "translation": [round(v, 4) for v in shift], "scale": [round(scale, 5)] * 3}


def rotated(p, angles):
    x, y, z = p
    a, b, c = map(radians, angles)
    x, y = x*cos(c)-y*sin(c), x*sin(c)+y*cos(c)
    x, z = x*cos(b)+z*sin(b), -x*sin(b)+z*cos(b)
    return x, y*cos(a)-z*sin(a), y*sin(a)+z*cos(a)


def vertices(parts):
    for part in parts:
        rotation = part.get("rotation")
        for p in product(*zip(part["from"], part["to"])):
            if rotation:
                origin = rotation["origin"]
                angles = [rotation["angle"] if axis == rotation["axis"] else 0 for axis in "xyz"]
                local = rotated([v-o for v, o in zip(p, origin)], angles)
                p = tuple(o+v for o, v in zip(origin, local))
            yield p


def display(height, parts):
    # Center the tall model after XYZ rotation (the game's item origin is 8,8,8).
    def view(angles, scale, anchor=(0, 0, 0)):
        offset = rotated((0, height/2-8, 0), angles)
        return transform(angles, [v-scale*c for v, c in zip(anchor, offset)], scale)
    gui = [12, 211, -13]
    projected = [rotated([v-8 for v in p], gui) for p in vertices(parts)]
    limits = [(min(col), max(col)) for col in zip(*projected)]
    scale = 15 / max(high-low for low, high in limits[:2])
    center = [-scale*(high+low)/2 for low, high in limits]
    out = {"gui": transform(gui, center, scale), "fixed": view([0, 180, 0], 14.8/height),
           "ground": transform([0, 0, 0], [0, 8*8.5/height, 0], 8.5/height)}
    for hand in ("righthand", "lefthand"):
        out["thirdperson_"+hand] = view([60, 30, 0], 12/height, (0, 3, .75))
        out["firstperson_"+hand] = view([5, 32, -15], 12/height, (0, 1, -1))
    return out


def write(path, data):
    # Keep arrays and individual faces on one line for hand inspection.
    raw = json.dumps(data, indent=2)
    raw = re.sub(r'\[\s*([-\d.,\s]+?)\s*\]', lambda m: '[' + ' '.join(m[1].split()) + ']', raw)
    raw = re.sub(r'\{\s*"uv": (\[[^\]]+\]),\s*"texture": "#casing"\s*\}', r'{"uv": \1, "texture": "#casing"}', raw)
    target = ASSETS / (path + ".json")
    target.parent.mkdir(parents=True, exist_ok=True)
    target.write_text(raw + "\n")


def model(name, parts):
    return {"parent": "minecraft:block/block", "render_type": "minecraft:cutout",
            "textures": {"casing": "cbc_stratagems:block/"+name, "particle": "#casing"}, "elements": parts}


def generate():
    head = [box("retaining nut", 6.75, 0, 6.75, 9.25, .7, 9.25, BRASS)]
    head.extend(hoop("fuze crown", .7, 1.5, .98, .49, BRASS))
    base = [box("inset primer", 6.6, 0, 6.6, 9.4, .55, 9.4, BRASS),
            box("base fuze stem", 7.1, .55, 7.1, 8.9, 1.5, 8.9, DARK)]
    for mount, parts in [("head", head), ("base", base)]:
        write("models/item/strike_fuze_"+mount, model("heavy_he_shell", parts))

    for build, shell, height, scale in [
        (heavy, "heavy_he_shell", 24, 1), (eagle, "super_heavy_bomb", 31, 1.2),
        (hellbomb, "fission_shell", 28, 1.15), (shredder, "fusion_shell", 32, 1.35),
    ]:
        path = "block/"+shell
        parent = "cbc_stratagems:"+path
        parts, balance = build()
        body = model(shell, parts)
        body["display"] = display(height, parts)
        write("models/"+path, body)
        # Only the entity selects this baked variant. CBC rotates it around (8,8,8)
        # and draws the camera-facing tracer in its own, unscaled pose.
        # Keep the scaled tip inside the model envelope even on the two-block missile.
        pivot = max(balance, height - 24/scale)
        write("models/"+path+"/flight", {"parent": parent, "transform": {
            "origin": "center", "translation": [0, round((8-pivot)*scale/16, 8), 0], "scale": scale}})
        variants = {"in_flight=true": {"model": parent+"/flight", "x": 90}}
        for facing, x, y in [("up", 0, 0), ("down", 180, 0), ("north", 90, 0), ("east", 90, 90),
                             ("south", 90, 180), ("west", 90, 270)]:
            variant = {"model": parent}
            if x:
                variant["x"] = x
            if y:
                variant["y"] = y
            variants["facing="+facing+",in_flight=false"] = variant
        write("blockstates/"+shell, {"variants": variants})
        for mount in ("head", "base"):
            partial = {"parent": "cbc_stratagems:item/strike_fuze_"+mount, "textures": body["textures"]}
            if mount == "head":
                partial["transform"] = {"translation": [0, (height-1.5)/16, 0]}
            write("models/"+path+"/"+mount+"_fuze", partial)
            write("models/item/"+shell+"_"+mount+"_fuze", {
                "parent": parent, "loader": "neoforge:composite", "render_type": "minecraft:cutout",
                "children": {"shell": {"parent": parent}, "fuze": {"parent": parent+"/"+mount+"_fuze"}}})


if __name__ == "__main__":
    generate()
