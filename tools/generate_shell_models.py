#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
"""Build original strike-shell meshes, mountings and item views in Minecraft units."""
import argparse
import json
import re
from itertools import product
from math import cos, radians, sin, tan
from pathlib import Path

from hellbomb_mesh import pedestal_faces, write_pedestal

ASSETS = Path(__file__).resolve().parents[1] / "src/main/resources/assets/cbc_stratagems"
SIDES = ("north", "east", "south", "west")
DIRECTIONS = (*SIDES, "up", "down")
# Side elevations use two texels per model unit. Material swatches occupy
# the same normalized UVs on both atlas sizes so fuze partials can share them.
TALL_SHELLS = {"super_heavy_bomb", "fusion_shell"}
HELLBOMB_GROUND = 32  # Placed +Y coordinate that meets the floor after inversion.
MATERIALS = ("base", "body", "shoulder", "nose", "edge", "fin", "brass", "recess")
# Each course gives its upper Y, full width and material. The first course
# is a square frame around the 3x3 base-fuze well, exactly 1.5 units deep.
PROFILES = {
    "cluster_bomb": [
        ("tail socket", 1.5, 4.75, "brass"), ("boat tail", 6, 5, "base"),
        ("aft shoulder", 8, 6.25, "base"), ("dispenser casing", 18, 7, "body"),
        ("identification band", 19, 7, "shoulder"), ("forward casing", 20.5, 7, "body"),
        ("ogive skirt", 21, 7, "nose"),
    ],
    "airburst_shell": [
        ("rolled brass foot", 1.5, 9.25, "base"), ("cartridge heel", 4, 9, "base"),
        ("brushed steel case", 14.5, 8.25, "body"), ("driving band", 15.5, 8.75, "fin"),
        ("swaged shoulder", 17.5, 7.75, "body"), ("proximity collar", 18.5, 7.75, "shoulder"),
        ("orange nose skirt", 21, 7.75, "nose"),
    ],
    "railcannon_apfsds": [
        ("tail socket", 1.5, 4, "edge"), ("tungsten shaft", 14.5, 3, "body"),
        ("sabot collar", 16, 6, "base"), ("crimson band", 17, 6, "shoulder"),
        ("sabot lip", 18, 5, "edge"), ("penetrator", 25.5, 3.25, "nose"),
    ],
    "heavy_he_shell": [
        ("rolled brass foot", 1.5, 10.5, "base"), ("flared cartridge heel", 4, 11, "base"),
        ("brushed steel case", 14.5, 9.75, "body"), ("knurled driving band", 15.5, 10.25, "shoulder"),
        ("swaged shoulder", 17, 9, "body"), ("silver neck lip", 17.5, 9.25, "edge"),
        ("olive nose skirt", 20.5, 9, "nose"),
    ],
    "super_heavy_bomb": [
        ("tail plate", 1.5, 4.75, "base"), ("boat tail", 7.5, 5.5, "base"),
        ("gunmetal casing", 38.5, 7.5, "body"),
    ],
    "fission_shell": [
        ("tail socket", 1.5, 4.5, "edge"), ("tail button", 3, 5.25, "nose"),
        ("tail cap skirt", 5, 6.5, "nose"), ("yellow collar", 7, 7.5, "shoulder"),
        ("ribbed chamber", 18.5, 9.75, "body"), ("shoulder flange", 19.25, 13, "base"),
        ("armor ledge", 20, 15.75, "base"), ("armored shoulder", 30, 18, "body"),
        ("warning band", 31.5, 18, "shoulder"), ("steel foot lip", HELLBOMB_GROUND, 18, "recess"),
    ],
    "fusion_shell": [
        ("nozzle rim", 1.5, 4.75, "base"), ("nozzle throat", 4, 3.75, "recess"),
        ("booster casing", 26.5, 6, "body"), ("interstage coupling", 28.5, 6.125, "shoulder"),
        ("silver forebody", 40, 6, "nose"),
    ],
}

# Top elevation, inward pitch, mask atlas origin (pixels), mask texels per unit.
# The mask is finer than the pigment pattern so diagonal edges stay close to the ridge.
SLOPES = {
    "cluster_bomb": [(27.25, 22.5, (1, 1), 7)],
    "airburst_shell": [(26, 22.5, (1, 1), 7), (27.25, 45, (1, 42), 8)],
    "railcannon_apfsds": [(27.75, 22.5, (1, 1), 12)],
    "heavy_he_shell": [(25.5, 22.5, (1, 1), 6.75), (27.25, 45, (1, 41), 8)],
    "super_heavy_bomb": [(46.5, 22.5, (1, 1), 7)],
    "fusion_shell": [(46.5, 22.5, (1, 1), 8.75)],
}


def slope_courses(shell):
    _, low, width, _ = PROFILES[shell][-1]
    for high, angle, (u, v), density in SLOPES[shell]:
        length = (high-low)/cos(radians(angle))
        top = width - 2*(high-low)*tan(radians(angle))
        pixels = (u, v, u+width*density, v+length*density)
        yield low, high, angle, width, top, length, pixels
        low, width = high, top


def face(pixels, texture="#casing", size=64):
    return {"uv": [round(n * 16 / size, 5) for n in pixels], "texture": texture}


def swatch(material, width, height):
    i = MATERIALS.index(material)
    x, y = 36 + 8*(i % 4), 4 + 8*(i // 4)
    density = min(2, 8/max(width, height))
    u, v = width*density/2, height*density/2
    return face((x-u, y-v, x+u, y+v))


def box(name, x, y, z, X, Y, Z, material):
    faces = {}
    for d in DIRECTIONS:
        width, height = (X-x, Z-z) if d in ("up", "down") else (X-x if d in ("north", "south") else Z-z, Y-y)
        faces[d] = swatch(material, width, height)
    return {"name": name, "from": [x, y, z], "to": [X, Y, Z], "faces": faces}


def frame(name, low, high, outer, inner, material):
    # Four nonoverlapping bars. The north and south bars span the full width.
    a, b, c, d = 8-outer, 8-inner, 8+inner, 8+outer
    return [box(name, x, low, z, X, high, Z, material) for x, z, X, Z in (
        (a, a, d, b), (a, c, d, d), (a, b, b, c), (c, b, d, c))]


def hull(shell):
    parts = []
    atlas_size = 64 if shell == "heavy_he_shell" else 128
    baseline = 96 if shell in TALL_SHELLS else 64
    low = 0
    for name, high, width, material in PROFILES[shell]:
        if shell == "fission_shell" and low >= 18.5:
            break
        r = width/2
        if low == 0:
            course = frame(name, low, high, r, 1.5, material)
        else:
            course = [box(name, 8-r, low, 8-r, 8+r, high, 8+r, material)]
        for part in course:
            x, _, z = part["from"]
            X, _, Z = part["to"]
            # Facing each side from outside: U grows viewer-right, V down.
            for side, outer, u, U in (("north", z == 8-r, 16-X, 16-x), ("south", Z == 8+r, x, X),
                                      ("west", x == 8-r, z, Z), ("east", X == 8+r, 16-Z, 16-z)):
                if outer:
                    marked = side == "north" and (
                        (shell == "super_heavy_bomb" and name == "gunmetal casing") or
                        (shell == "heavy_he_shell" and name in ("flared cartridge heel", "brushed steel case")))
                    shift = 8 if shell == "fission_shell" else 32 if marked else 0
                    part["faces"][side] = face((2*u+shift, baseline-2*high, 2*U+shift, baseline-2*low), size=atlas_size)
            if shell == "fission_shell" and name == "ribbed chamber":
                del part["faces"]["up"]  # The pedestal mesh closes the exposed chamber corners.
        if low == 1.5:
            course[0]["faces"]["down"] = swatch("recess", width, width)
        parts.extend(course)
        low = high
    return parts


def swept_fins(parts, angle, outer_radius, inner_radius, heel_y, top_y, thickness):
    # Pivot each solid blade about its outer heel. Tilting its long side toward
    # the casing gives a closed swept edge, even with texture filtering enabled.
    blade_width = (outer_radius-inner_radius)/cos(radians(angle))
    length = (top_y-heel_y)/cos(radians(angle))
    for axis, sign in (("x", 1), ("x", -1), ("z", 1), ("z", -1)):
        pivot = 8 + sign*outer_radius
        radial = sorted((pivot, round(pivot-sign*blade_width, 5)))
        cross = (8-thickness/2, 8+thickness/2)
        (x, X), (z, Z) = (radial, cross) if axis == "x" else (cross, radial)
        blade = box("swept stabilizer", x, heel_y, z, X, round(heel_y+length, 5), Z, "fin")
        blade["rotation"] = {"origin": [pivot, heel_y, 8] if axis == "x" else [8, heel_y, pivot],
                             "axis": "z" if axis == "x" else "x",
                             "angle": sign*angle if axis == "x" else -sign*angle}
        edge = ("east" if sign > 0 else "west") if axis == "x" else ("south" if sign > 0 else "north")
        blade["faces"][edge] = swatch("edge", thickness, length)
        parts.append(blade)


def eagle_details(parts):
    swept_fins(parts, 22.5, 7.25, 2.75, 2, 12.5, .875)
    for y in (24, 26.25):
        parts.append(box("lug foot", 11.75, y, 7.5, 12.625, y+.5, 8.5, "fin"))
    parts.append(box("suspension lug", 12.625, 24, 7.5, 13.125, 26.75, 8.5, "edge"))


def slope_panel(side, radius, low, length, width, angle, surface, name):
    # The bottom edge is the pivot. An upright quad has its normal along X or Z.
    axis = 0 if side in ("east", "west") else 2
    sign = 1 if side in ("east", "south") else -1
    origin = [8, low, 8]
    origin[axis] += sign*radius
    a, b = origin.copy(), origin.copy()
    b[1] += length
    a[2-axis] -= width/2
    b[2-axis] += width/2
    return {"name": name, "from": a, "to": b, "faces": {side: surface},
            "rotation": {"axis": "z" if axis == 0 else "x", "origin": origin,
                         "angle": sign*angle if axis == 0 else -sign*angle}}


def nose(parts, shell):
    for low, high, angle, width, top, length, pixels in slope_courses(shell):
        for side in SIDES:
            parts.append(slope_panel(side, width/2, low, length, width, angle,
                                     face(pixels, "#slope"), "sloped armor"))
    r = top/2
    if shell in TALL_SHELLS:
        # A small ferrule seals the cone and supports the full annular fuze foot.
        r = max(r, .46875)
        parts.append(box("point seat", 8-r, high-.25, 8-r, 8+r, high, 8+r, "nose"))
        parts.append(box("steel point", 7.5625, high, 7.5625, 8.4375, 48, 8.4375, "edge"))
    else:
        parts.append(box("blunt cap", 8-r, high, 8-r, 8+r, 28, 8+r, "edge" if shell in ("airburst_shell", "cluster_bomb") else "nose"))


def hellbomb_details(parts):
    inner, outer, height, heel = 4.25, 11.25, 18.5, 8.75
    thickness = 1.5
    for side in SIDES:
        along_x = side in ("east", "west")
        sign = 1 if side in ("east", "south") else -1

        def radial_box(name, r0, r1, y0, y1, thick, material):
            radial = sorted((8+sign*r0, 8+sign*r1))
            cross = [8-thick/2, 8+thick/2]
            (x, X), (z, Z) = (radial, cross) if along_x else (cross, radial)
            return box(name, x, y0, z, X, y1, Z, material)

        blade = radial_box("radial flap", inner, outer, 0, height, thickness, "fin")
        # The broad-face tile runs root to tip. Mirror U on the reverse face.
        broad_sides = ("south", "north") if along_x else ("west", "east")
        for i, d in enumerate(broad_sides):
            u, U = (32, 46) if (i == 0) == (sign > 0) else (46, 32)
            blade["faces"][d] = face((u+32, 34, U+32, 71), size=128)
        blade["faces"][side] = face((80, 34, 83, 71), size=128)
        del blade["faces"]["up"]  # Exact exposed tips are part of the flange junction.
        # The narrow end tile clips the underside at the same radius as the bevel.
        if along_x:
            u, U = (32, 46) if sign > 0 else (46, 32)
            blade["faces"]["down"] = face((u+32, 73, U+32, 76), size=128)
        else:
            v, V = (46, 32) if sign > 0 else (32, 46)
            blade["faces"]["down"] = face((85, v+16, 88, V+16), size=128)
        parts.append(blade)
        # A slightly proud, solid yellow rail covers the clipped texel boundary.
        length = (outer-heel)/sin(radians(22.5))
        rail = radial_box("flap bevel", heel-.875, heel, 0, length, thickness+1/32, "shoulder")
        pivot = [8, 0, 8]
        pivot[0 if along_x else 2] += sign*heel
        rail["rotation"] = {"origin": pivot, "axis": "z" if along_x else "x",
                            "angle": -22.5*sign if along_x else 22.5*sign}
        parts.append(rail)
        parts.append(radial_box("flap hinge", 4.75, 5.75, 8, 16, 2.25, "base"))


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


def display(points, hand_height=12):
    height = max(p[1] for p in points)
    # Center the tall model after XYZ rotation (the game's item origin is 8,8,8).
    def view(angles, scale, anchor=(0, 0, 0)):
        offset = rotated((0, height/2-8, 0), angles)
        return transform(angles, [v-scale*c for v, c in zip(anchor, offset)], scale)
    gui = [12, 211, -13]
    projected = [rotated([v-8 for v in p], gui) for p in points]
    limits = [(min(col), max(col)) for col in zip(*projected)]
    scale = 15 / max(high-low for low, high in limits[:2])
    center = [-scale*(high+low)/2 for low, high in limits]
    out = {"gui": transform(gui, center, scale), "fixed": view([0, 180, 0], 14.8/height),
           "ground": transform([0, 0, 0], [0, 8*8.5/height, 0], 8.5/height)}
    for hand in ("righthand", "lefthand"):
        out["thirdperson_"+hand] = view([60, 30, 0], hand_height/height, (0, 3, .75))
        out["firstperson_"+hand] = view([5, 32, -15], hand_height/height, (0, 1, -1))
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
    # Multi-block shells extend past Y=16; vanilla AO extrapolates (1 - y) < 0 and turns tips black.
    return {"parent": "minecraft:block/block", "ambientocclusion": False, "render_type": "minecraft:cutout",
            "textures": {"casing": "cbc_stratagems:block/"+name, "particle": "#casing"}, "elements": parts}


def generate(only=None):
    # The annular head fits around the narrow point on the three-block models.
    head = frame("seating lip", 0, .25, .46875, .445, "brass")
    head += frame("retaining nut", .25, .85, .8125, .445, "brass")
    head += frame("fuze crown", .85, 1.5, .64, .445, "brass")
    base = [box("inset primer", 6.6, 0, 6.6, 9.4, .55, 9.4, "brass"),
            box("base fuze stem", 7.1, .55, 7.1, 8.9, 1.5, 8.9, "recess")]
    for mount, parts in [("head", head), ("base", base)]:
        if not only:
            write("models/item/strike_fuze_"+mount, model("heavy_he_shell", parts))

    for shell, seat, scale in [
        ("cluster_bomb", 28, 1.2), ("airburst_shell", 28, 1.2), ("railcannon_apfsds", 28, 1.2),
        ("heavy_he_shell", 28, 1.2), ("super_heavy_bomb", 46.5, 1.1),
        ("fission_shell", 37.5, 1.25), ("fusion_shell", 46.5, 1.1),
    ]:
        if only and shell != only:
            continue
        path = "block/"+shell
        parent = "cbc_stratagems:"+path
        parts = hull(shell)
        if shell != "fission_shell":
            nose(parts, shell)
        if shell == "cluster_bomb":
            swept_fins(parts, 22.5, 6.75, 3, 2, 9, .875)
        elif shell == "railcannon_apfsds":
            swept_fins(parts, 22.5, 4.75, 1.5, 3, 8.5, .625)
        elif shell == "super_heavy_bomb":
            eagle_details(parts)
        elif shell == "fission_shell":
            hellbomb_details(parts)
        elif shell == "fusion_shell":
            swept_fins(parts, 45, 7, 4.25, 3.5, 9.5, 1)
        height = seat if shell == "fission_shell" else max(p[1] for p in vertices(parts))
        body = model(shell, parts)
        body["textures"]["slope"] = parent+"_slope"
        head_points = [(x, y+seat, z) for x, y, z in vertices(head)]
        points = [*vertices(parts), *head_points, *vertices(base)]
        if shell == "fission_shell":
            for _, _, _, face_points, _ in pedestal_faces(PROFILES[shell][5:]):
                points.extend((16*x, 16*y+8, 16*z) for x,y,z in face_points)
        body["display"] = display(points, hand_height=9 if shell == "fission_shell" else 12)
        if shell == "fission_shell":
            # A binary-exact scale keeps both ends inside the ground view after float parsing.
            ground_scale = int(4096*8.5/(seat+1.5))/4096
            body["display"]["ground"].update(scale=[ground_scale]*3, translation=[0,8*ground_scale,0])
        # Author in placed coordinates. Translate both the endpoints and the
        # local rotation pivots into the native [-16,32] element envelope.
        root_lift = 1 if shell in TALL_SHELLS else .5 if shell == "fission_shell" else 0
        lift = root_lift*16
        if lift:
            for part in parts:
                for point in (part["from"], part["to"]):
                    point[1] -= lift
                if "rotation" in part:
                    part["rotation"]["origin"][1] -= lift
            body["transform"] = {"translation": [0, root_lift, 0]}
        if shell == "fission_shell":
            write_pedestal(ASSETS/"models"/path, PROFILES[shell][5:])
            tail = model(shell, body.pop("elements"))
            facet = {"loader": "neoforge:obj", "model": "cbc_stratagems:models/"+path+"/pedestal.obj",
                     "automatic_culling": False, "emissive_ambient": False, "ambientocclusion": False,
                     "render_type": "minecraft:cutout", "textures": {"particle": parent}}
            # ObjModel applies its incoming rotation about the block center.
            diagonal = {**facet, "visibility": {"junction": False},
                        "transform": {"origin": "corner", "rotation": {"y": 45}}}
            body.update(loader="neoforge:composite", children={"tail": tail, "cardinal": facet, "diagonal": diagonal})
        write("models/"+path, body)
        # Only the entity selects this baked variant. CBC rotates it around (8,8,8)
        # and draws the camera-facing tracer in its own, unscaled pose.
        pivot = height/2-lift
        write("models/"+path+"/flight", {"parent": parent, "transform": {
            "origin": "center", "translation": [0, round((8-pivot)*scale/16, 8), 0], "scale": scale}})
        variants = {"in_flight=true": {"model": parent+"/flight", "x": 90}}
        for facing, x, y in [("up", 0, 0), ("down", 180, 0), ("north", 90, 0), ("east", 90, 90),
                             ("south", 90, 180), ("west", 90, 270)]:
            variant = {"model": parent}
            if shell == "fission_shell" and facing == "down":
                variant["model"] = parent+"/down"
                down_shift = (16+lift-HELLBOMB_GROUND)/16
                write("models/"+path+"/down", {"parent": parent, "transform": {"translation": [0, down_shift, 0]}})
            if x:
                variant["x"] = x
            if y:
                variant["y"] = y
            variants["facing="+facing+",in_flight=false"] = variant
        write("blockstates/"+shell, {"variants": variants})
        write("models/item/"+shell, {"parent": parent, "overrides": [
            {"predicate": {"createbigcannons:fuze_state": state}, "model": f"cbc_stratagems:item/{shell}_{mount}_fuze"}
            for state, mount in enumerate(("head", "base"), 1)]})
        for mount in ("head", "base"):
            partial = {"parent": "cbc_stratagems:item/strike_fuze_"+mount, "textures": {"casing": parent, "particle": "#casing"}}
            if mount == "head":
                partial["transform"] = {"translation": [0, seat/16, 0]}
            write("models/"+path+"/"+mount+"_fuze", partial)
            composite = {
                "parent": parent, "loader": "neoforge:composite", "render_type": "minecraft:cutout",
                "children": {"shell": {"parent": parent}, "fuze": {"parent": parent+"/"+mount+"_fuze"}}}
            if shell == "fission_shell":
                composite["ambientocclusion"] = False
            if lift:
                # CompositeModel passes its root to every child; the shell child already inherits the lift.
                composite["transform"] = {"translation": [0, 0, 0]}
            write("models/item/"+shell+"_"+mount+"_fuze", composite)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--shell", choices=PROFILES)
    generate(parser.parse_args().shell)
