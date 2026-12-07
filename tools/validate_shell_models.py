#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
"""Check local block/item model geometry, materials, inheritance, overrides and blockstates."""
import argparse
import json
from functools import lru_cache
from hashlib import sha256
from io import BytesIO
from itertools import product
from math import ceil, cos, floor, isclose, radians, sin, sqrt
from pathlib import Path
from zipfile import ZipFile

from PIL import Image
from generate_shell_models import rotated, vertices

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "src/main/resources/assets"
MOD = "cbc_stratagems"
# Height, head seat, permitted body count and flight scale per design.
SHELLS = {
    "cluster_bomb": (28, 28, (19, 19), (1.2, 1.2)),
    "airburst_shell": (28, 28, (19, 19), (1.2, 1.2)),
    "railcannon_apfsds": (28, 28, (18, 18), (1.2, 1.2)),
    "heavy_he_shell": (28, 28, (14, 28), (1.15, 1.25)),
    "super_heavy_bomb": (48, 46.5, (14, 28), (1.1, 1.1)),
    "fission_shell": (37.5, 37.5, (20, 20), (1.25, 1.25)),
    "fusion_shell": (48, 46.5, (14, 22), (1.1, 1.1)),
}
VIEWS = {"gui", "ground", "fixed", "firstperson_righthand", "firstperson_lefthand",
         "thirdperson_righthand", "thirdperson_lefthand"}
# R4 reference for each unchanged shell's blockstates, models and atlases.
R4_HASHES = {
    "fission_shell": "c566e570da69ac8785aee15287fdff28f90020771927ff4ad2db52d2fd169f66",  # R6 pedestal baseline
    "heavy_he_shell": "7fb1ad1c257c92045997eb390066e36fa6912ab71c7900b54599f95296287496",
    "super_heavy_bomb": "0505b9bf150bb4289bd6239941c74c3aaffd49d7b8e51345db5b0c3473607cb4",
    "fusion_shell": "ebdeb6b2d9da84f299056673f4413838f955e9d6e5a7471983cb5f8e3292e130",
}


def check(condition, message):
    if not condition:
        raise ValueError(message)


def vector(values, count, low, high, where):
    check(len(values) == count and all(type(n) in (int, float) and low <= n <= high for n in values),
          f"{where}: {values} outside [{low}, {high}]")


def implicit_uv(direction, start, end):
    x, y, z = start
    X, Y, Z = end
    return {"down": (x, 16-Z, X, 16-z), "up": (x, z, X, Z),
            "north": (16-X, 16-Y, 16-x, 16-y), "south": (x, 16-Y, X, 16-y),
            "west": (z, 16-Y, Z, 16-y), "east": (16-Z, 16-Y, 16-z, 16-y)}[direction]


def targets(node):
    if isinstance(node, list):
        for child in node:
            yield from targets(child)
    elif isinstance(node, dict):
        if "model" in node:
            yield node["model"]
        else:
            for child in node.values():
                yield from targets(child)


def separated(points, low, high):
    return any(max(coords) <= a or min(coords) >= b for coords, a, b in zip(zip(*points), low, high))


def check_mount(shell, mount, mount_parts, offset, body):
    for part in mount_parts:
        a = part["from"].copy()
        b = part["to"].copy()
        a[1] += offset
        b[1] += offset
        support = 0
        for casing in body:
            c, d = casing["from"], casing["to"]
            if "rotation" in casing:
                # The element rotates about one cardinal axis. Its local axes and
                # world axes cover all separating axes for these two boxes.
                rot = casing["rotation"]
                origin = rot["origin"]
                angles = [-rot["angle"] if axis == rot["axis"] else 0 for axis in "xyz"]
                corners = []
                for corner in product(*zip(a, b)):
                    local = rotated([v-o for v, o in zip(corner, origin)], angles)
                    corners.append([v+o for v, o in zip(local, origin)])
                check(separated(vertices([casing]), a, b) or separated(corners, c, d),
                      f"{shell} {mount} intersects {casing['name']}")
                continue
            dx, dy, dz = (min(B, D)-max(A, C) for A, B, C, D in zip(a, b, c, d))
            check(min(dx, dy, dz) <= 0, f"{shell} {mount} intersects {casing['name']}")
            if (mount == "head" and d[1] == a[1]) or (mount == "base" and c[1] == b[1]):
                support += max(0, dx)*max(0, dz)
        if (mount == "head" and a[1] == offset) or (mount == "base" and b[1] == offset+1.5):
            check(abs(support-(b[0]-a[0])*(b[2]-a[2])) < .0001, f"{shell} unsupported {mount} fuze")


def check_slope_mask(part, side, alpha):
    # Reconstruct the ideal ridge from the mesh, independently of atlas generation.
    a, b = part["from"], part["to"]
    axis = 0 if side in ("east", "west") else 2
    width = b[2-axis]-a[2-axis]
    check(isclose(a[2-axis]+b[2-axis], 16) and isclose(abs(a[axis]-8)*2, width),
          "slope bottom edges do not meet")
    inward = (b[1]-a[1])*sin(radians(abs(part["rotation"]["angle"])))
    u, v, U, V = [n*alpha.width/16 for n in part["faces"][side]["uv"]]
    check(U > u and V > v, "inverted slope mask")
    alpha_values = set()
    for y in range(floor(v), ceil(V)):
        t = max(0, (V-y-1)/(V-v))
        inset = (U-u)*inward*t/width
        for x in range(floor(u), ceil(U)):
            # Permit rounding in exported fractional UVs at exact texel boundaries.
            margin = min(x+1-u-inset, U-inset-x)
            if abs(margin) > .0001:
                expected = 255 if margin > 0 else 0
                alpha_values.add(expected)
                check(alpha.getpixel((x, y)) == expected,
                      f"{side} slope mask at ({x},{y}) must have alpha {expected}")
    check(alpha_values == {0, 255}, f"{side} slope UV lacks a usable cutout")


def check_shell_panels(shell, body, load_alpha):
    panels = {}
    for part in body["elements"]:
        name = part["name"]
        a, b = part["from"], part["to"]
        flat = [i for i in range(3) if a[i] == b[i]]
        rot = part.get("rotation")
        if rot:
            check(rot["axis"] in ("x", "z") and abs(rot["angle"]) in (22.5, 45)
                  and not rot.get("rescale", False), f"{shell} invalid rotation {rot}")
            vector(rot["origin"], 3, -16, 32, f"{shell} rotation origin")
        if not flat:
            if rot:
                check(name == "swept stabilizer" or (name == "flap bevel" and shell == "fission_shell"),
                      f"{shell} unexpected rotation on {name}")
            check(name != "sloped armor", f"{shell} expected planar {name}")
            continue
        faces = part["faces"]
        check(body.get("render_type") == "minecraft:cutout" and len(flat) == 1
              and len(faces) == 1 and rot, f"{shell} invalid panel {name}")
        side, face = next(iter(faces.items()))
        axis = 0 if side in ("east", "west") else 2
        sign = 1 if side in ("east", "south") else -1
        check(side in ("east", "west", "south", "north") and flat == [axis]
              and rot["axis"] == ("z" if axis == 0 else "x") and (a[axis]-8)*sign > 0
              and rot["origin"][axis] == a[axis] and rot["origin"][1] == a[1],
              f"{shell} invalid panel normal or pivot")
        pitch = rot["angle"]*sign*(1 if axis == 0 else -1)
        check(name == "sloped armor" and pitch > 0, f"{shell} invalid nose panel")
        check_slope_mask(part, side, load_alpha(body["textures"][face["texture"][1:]]))
        levels = panels.setdefault((a[1], b[1], pitch), [])
        levels.append(side)
    check(len(panels) == (2 if shell in ("heavy_he_shell", "airburst_shell") else 0 if shell == "fission_shell" else 1), f"{shell} slope courses")
    for sides in panels.values():
        check(sorted(sides) == ["east", "north", "south", "west"], f"{shell} open course")


def octagon(width):
    r = width/2
    a = r*(sqrt(2)-1)
    return [(a,r),(-a,r),(-r,a),(-r,-a),(-a,-r),(a,-r),(r,-a),(r,a)]


def check_horizontal(y, faces, lower, upper):
    # Slice every convex face and the expected solid footprints between vertex
    # events. Endpoints vary linearly within a slab; two slices check both ends.
    def interval(poly, x):
        hits = [a[1]+(b[1]-a[1])*(x-a[0])/(b[0]-a[0]) for a,b in zip(poly,poly[1:]+poly[:1])
                if min(a[0],b[0]) < x < max(a[0],b[0])]
        return (min(hits),max(hits)) if hits else (0,0)

    faces2d = [[(x-8,z-8) for x,_,z in points] for points in faces]
    # An upward-facing face winds clockwise in the X/Z plane.
    signs = [1 if sum(a*d-b*c for (a,b),(c,d) in zip(p,p[1:]+p[:1])) < 0 else -1 for p in faces2d]
    polys = faces2d + lower + upper
    xs = sorted({round(x,7) for poly in polys for x,_ in poly})
    for x0,x1 in zip(xs,xs[1:]):
        for t in (.25,.75):
            spans = [interval(p,x0+(x1-x0)*t) for p in polys]
            zs = sorted({round(z,7) for span in spans for z in span})
            for z0,z1 in zip(zs,zs[1:]):
                if z1-z0 < 1e-6:
                    continue
                inside = [a < (z0+z1)/2 < b for a,b in spans]
                drawn = [s for s,hit in zip(signs,inside) if hit]
                n = len(signs)
                expected = int(any(inside[n:n+len(lower)]))-int(any(inside[n+len(lower):]))
                check(drawn == ([expected] if expected else []), f"Hellbomb horizontal gap/overlap at Y={y}")


def check_pedestal(body, tail, load_alpha):
    children = body["children"]
    check(body["loader"] == "neoforge:composite" and
          all(c.get("ambientocclusion") is False for c in children.values()), "Hellbomb composite AO")
    faces = []
    for child_name in ("cardinal","diagonal"):
        child = children[child_name]
        check(child["loader"] == "neoforge:obj" and child["automatic_culling"] is False, "pedestal loader")
        tf = child.get("transform", {})
        angle = tf.get("rotation",{}).get("y",0)
        check((not tf) if child_name == "cardinal" else tf == {"origin":"corner","rotation":{"y":45}},
              "pedestal orientation")
        obj = (ASSETS/MOD)/child["model"].split(":")[1]
        positions, texcoords, materials = [], [], {}
        for line in obj.read_text().splitlines():
            key, value = line.split(" ",1)
            if key == "mtllib":
                for record in (obj.parent/value).read_text().splitlines():
                    kind, param = record.split(" ",1)
                    if kind == "newmtl":
                        material = param
                    elif kind == "map_Kd":
                        materials[material] = load_alpha(param)
            elif key == "v":
                x,y,z = [16*float(v) for v in value.split()]
                X,Y,Z = rotated((x-8,y-8,z-8),(0,angle,0))
                positions.append((X+8,Y+8,Z+8))
            elif key == "vt":
                texcoords.append(tuple(map(float,value.split())))
            elif key == "#":
                label = value
            elif key == "g":
                group = value
            elif key == "usemtl":
                alpha = materials[value]
            elif key == "f" and child.get("visibility",{}).get(group,True):
                pts = []
                for pair in value.split():
                    i,j = (int(v)-1 for v in pair.split("/"))
                    pts.append(positions[i])
                    u,v = texcoords[j]
                    check(0 <= u < 1 and 0 <= v < 1 and alpha.getpixel((int(u*alpha.width),int(v*alpha.height))) == 255,
                          "Hellbomb facet UV")
                check(len(pts) in (3,4), "OBJ baker accepts triangles or quads")
                faces.append((label,pts))

    courses = [("shoulder flange",18.5,19.25,13,13),("armor ledge",19.25,20,15.75,15.75),
               ("armored shoulder",20,30,18,18),("warning band",30,31.5,18,18),
               ("steel foot lip",31.5,32,18,18),("sloped armor",32,36.5,18,9),("blunt cap",36.5,37.5,9,9)]
    for name,low,high,width,top in courses:
        walls = [p for key,p in faces if key == name]
        check(len(walls) == 8, f"{name} face count")
        lower, upper = octagon(width), octagon(top)
        edges = set()
        for wall in walls:
            check(len(wall) == 4, f"{name} quad")
            indices = []
            for (x,y,z),level,ring in zip(wall,(low,low,high,high),(lower,lower,upper,upper)):
                check(abs(y+8-level) < 1e-6, f"{name} elevation")
                indices.append(next((i for i,(X,Z) in enumerate(ring) if abs(X+8-x)+abs(Z+8-z)<1e-6),-1))
            a,b,c,d = indices
            check(-1 not in indices and a==d and b==c and b==(a-1)%8, f"{name} edge or winding")
            edges.add(a)
        check(len(edges)==8, f"{name} repeated side")
        if name == "armored shoulder":
            for angle,expected in ((0,18),(45,18),(90,18),(22.5,18/cos(radians(22.5)))):
                extent = [x*cos(radians(angle))+z*sin(radians(angle)) for wall in walls for x,_,z in wall]
                check(abs(max(extent)-min(extent)-expected)<1e-6, f"Hellbomb {angle}° projection")

    def rect(x,z):
        return [(-x,-z),(x,-z),(x,z),(-x,z)]
    chamber = [rect(4.875,4.875),rect(11.25,.75),rect(.75,11.25)]
    sections = {18.5:(chamber,[octagon(13)]),19.25:([octagon(13)],[octagon(15.75)]),
                20:([octagon(15.75)],[octagon(18)]),37.5:([octagon(9)],[])}
    for p in tail:
        if p["name"] in ("ribbed chamber","radial flap"):
            check("up" not in p["faces"], "duplicate tail top at Y=18.5")
    plates = [(round(points[0][1]+8,6),points) for _,points in faces if len({y for _,y,_ in points})==1]
    check(len(faces)-len(plates) == len(courses)*8, "unexpected internal pedestal wall")
    check(set(y for y,_ in plates)==sections.keys(), "unexpected horizontal interface")
    for y,(lower,upper) in sections.items():
        check_horizontal(y,[p for level,p in plates if level==y],lower,upper)
    return faces


def validate(vanilla):
    texture_ids = set()

    def resource(kind, ref, suffix):
        namespace, path = ref.split(":", 1) if ":" in ref else ("minecraft", ref)
        entry = f"{namespace}/{kind}/{path}.{suffix}"
        if namespace == "minecraft":
            return vanilla.read("assets/"+entry)
        return (ASSETS / entry).read_bytes()

    @lru_cache(None)
    def model(ref):
        if ref in ("minecraft:builtin/generated", "builtin/generated", "builtin/entity"):
            return {}
        return json.loads(resource("models", ref, "json"))

    def resolved(data):
        parents = set()
        textures = {}
        elements = None
        while True:
            textures = {**data.get("textures", {}), **textures}
            if elements is None:
                elements = data.get("elements")
            parent = data.get("parent")
            if not parent:
                return textures, elements or []
            check(parent not in parents, f"cyclic model parent {parent}")
            parents.add(parent)
            data = model(parent)

    def texture(ref, slots):
        seen = set()
        while ref.startswith("#"):
            check(ref not in seen and ref[1:] in slots, f"unresolved texture {ref}")
            seen.add(ref)
            ref = slots[ref[1:]]
        if ref in texture_ids:
            return
        with Image.open(BytesIO(resource("textures", ref, "png"))) as png:
            size = shell_textures.get(ref, 16)
            check(png.format == "PNG" and png.size == (size, size), f"{ref}: expected {size}px PNG, got {png.size}")
            png.verify()
        texture_ids.add(ref)

    def inspect(data):
        slots, elements = resolved(data)
        for value in slots.values():
            texture(value, slots)
        for part in elements:
            a, b = part["from"], part["to"]
            vector(a, 3, -16, 32, "from")
            vector(b, 3, -16, 32, "to")
            check(all(i <= j for i, j in zip(a, b)), f"reversed element {a}..{b}")
            for side, face in part["faces"].items():
                vector(face.get("uv", implicit_uv(side, a, b)), 4, 0, 16, side+" UV")
                texture(face["texture"], slots)
        for child in data.get("children", {}).values():
            inspect(child)
        for override in data.get("overrides", []):
            model(override["model"])

    @lru_cache(None)
    def load_alpha(ref):
        with Image.open(BytesIO(resource("textures", ref, "png"))) as png:
            return png.convert("RGBA").getchannel("A")

    def root(data):
        while "transform" not in data and "parent" in data:
            data = model(data["parent"])
        return data.get("transform", {})

    def lift(data):
        tf = root(data)
        shift = tf.get("translation", [0, 0, 0])
        check(set(tf) <= {"translation"} and shift[0] == shift[2] == 0, f"unexpected placed transform {tf}")
        return 16 * shift[1]

    shell_textures = {f"{MOD}:block/{s}{suffix}": 128 if s == "fission_shell" or (s != "heavy_he_shell" and not suffix) else 64
                      for s, (h, *_) in SHELLS.items() for suffix in ("", "_slope")}
    local = ASSETS / MOD
    for shell, expected in R4_HASHES.items():
        digest = sha256()
        for path in sorted(local.rglob("*")):
            name = path.relative_to(local).as_posix()
            if shell in name and path.is_file():
                digest.update(name.encode()+b"\0"+sha256(path.read_bytes()).digest())
        check(digest.hexdigest() == expected, f"{shell} R4 asset hash changed")
    paths = sorted(path for group in ("block", "item") for path in (local/"models"/group).rglob("*.json"))
    for path in paths:
        try:
            inspect(json.loads(path.read_bytes()))
        except (KeyError, ValueError, OSError) as exc:
            raise ValueError(f"{path.relative_to(ROOT)}: {exc}") from exc
    states = sorted((local/"blockstates").rglob("*.json"))
    for path in states:
        for target in targets(json.loads(path.read_bytes())):
            model(target)

    for shell, (h, seat, count_range, scale_range) in SHELLS.items():
        ref = f"{MOD}:block/{shell}"
        body = model(ref)
        check(body.get("ambientocclusion") is False, f"{shell} must disable ambientocclusion to avoid Y>16 tip blackening")
        check(VIEWS <= body["display"].keys(), f"missing display context on {shell}")
        tail = body["children"]["tail"] if shell == "fission_shell" else body
        parts = tail["elements"]
        facets = check_pedestal(body, parts, load_alpha) if shell == "fission_shell" else []
        check(count_range[0] <= len(parts) <= count_range[1], f"{shell} element count {len(parts)}")
        check_shell_panels(shell, tail, load_alpha)
        for part in parts:
            for side, surface in part["faces"].items():
                u, v, U, V = surface["uv"]
                if shell == "fission_shell" and part["name"] == "radial flap":
                    check(u != U and v != V, f"{shell} {side} empty flap UV")
                else:
                    check(u < U and v < V, f"{shell} {side} UV winding")
                x, y, z = (b-a for a, b in zip(part["from"], part["to"]))
                w, ht = (x, z) if side in ("up", "down") else (x if side in ("north", "south") else z, y)
                check(abs(abs(U-u)*ht - abs(V-v)*w) < .001, f"{shell} {part['name']} {side} stretched UV")
        raw = [*vertices(parts), *(p for _, wall in facets for p in wall)]
        dy = lift(body)
        check(dy == (16 if h == 48 else 8 if shell == "fission_shell" else 0), f"{shell} placed lift")
        mesh = [(x, y+dy, z) for x, y, z in raw]
        bounds = [(round(min(col), 4), round(max(col), 4)) for col in zip(*mesh)]
        if shell == "fission_shell":
            check(bounds[0] == bounds[2] == (-3.25, 19.25), "Hellbomb flap span")
            check(sum(p["name"] == "radial flap" for p in parts) == 4, "Hellbomb flap count")
        check(bounds[1] == (0, h), f"{shell} height {bounds[1]}")
        flight_model = model(ref+"/flight")
        check(flight_model["parent"] == ref, f"{shell} flight parent")
        flight = flight_model["transform"]
        check(flight["origin"] == "center" and scale_range[0] <= flight["scale"] <= scale_range[1],
              f"{shell} flight transform")
        variants = json.loads((local/"blockstates"/(shell+".json")).read_bytes())["variants"]
        check(variants.get("in_flight=true") == {"model": ref+"/flight", "x": 90}, f"{shell} flight blockstate")
        for facing, pitch, yaw in (("up", 0, 0), ("down", 180, 0), ("north", 90, 0), ("east", 90, 90),
                                   ("south", 90, 180), ("west", 90, 270)):
            variant = variants[f"facing={facing},in_flight=false"]
            down = shell == "fission_shell" and facing == "down"
            target = ref+"/down" if down else ref
            check((variant["model"], variant.get("x", 0), variant.get("y", 0)) == (target, pitch, yaw),
                  f"{shell} {facing} blockstate")
            if down:
                child = model(target)
                check(child.get("parent") == ref and lift(child) == -8, "Hellbomb down transform")
                for name, expected in (("steel foot lip", (0, .5)), ("warning band", (.5, 2)),
                                       ("armored shoulder", (2, 12)), ("armor ledge", (12, 12.75)),
                                       ("shoulder flange", (12.75, 13.5)), ("radial flap", (13.5, 32)),
                                       ("tail socket", (30.5, 32)), ("sloped armor", (-4.5, 0)),
                                       ("blunt cap", (-5.5, -4.5))):
                    ys = [16-y-lift(child) for _, y, _ in vertices([p for p in parts if p["name"] == name])]
                    ys.extend(16-y-lift(child) for label,wall in facets if label == name for _,y,_ in wall)
                    check(isclose(min(ys), expected[0]) and isclose(max(ys), expected[1]),
                          f"inverted {name} elevation")
        flight_mesh = [[(v-8)*flight["scale"]+8+16*t for v, t in zip(point, flight["translation"])]
                       for point in raw]
        flight_y = [y for _, y, _ in flight_mesh]
        check(flight["translation"][0] == flight["translation"][2] == 0
              and isclose((min(flight_y)+max(flight_y))/2, 8, abs_tol=.00001)
              and isclose(max(flight_y)-min(flight_y), h*flight["scale"]), f"{shell} flight bounds")
        for x, y, z in flight_mesh:
            vector([x, z], 2, -16.00001, 32.00001, shell+" flight span")
            if h != 48:
                vector([y], 1, -16.00001, 32.00001, shell+" flight height")
        item = model(f"{MOD}:item/{shell}")
        check(item["parent"] == ref and lift(item) == dy, f"{shell} bare item lift")
        for state, mount in enumerate(("head", "base"), 1):
            override = item["overrides"][state-1]
            check(override["predicate"] == {"createbigcannons:fuze_state": state}, f"{shell} {mount} predicate")
            check(override["model"] == f"{MOD}:item/{shell}_{mount}_fuze", f"{shell} {mount} item ID")
            composite = model(override["model"])
            check(composite["loader"] == "neoforge:composite" and composite["parent"] == ref,
                  f"{shell} {mount} composite")
            children = composite["children"]
            check(lift(composite)+lift(children["shell"]) == dy, f"{shell} composite casing lift")
            check(children["shell"]["parent"] == ref, f"{shell} missing casing")
            check(children["fuze"]["parent"] == ref+"/"+mount+"_fuze", f"{shell} {mount} partial")
            fuze = model(children["fuze"]["parent"])
            shift = fuze.get("transform", {}).get("translation", [0, 0, 0])
            check(shift == [0, seat/16 if mount == "head" else 0, 0], f"{shell} {mount} translation")
            offset = 16 * shift[1]
            check(lift(composite)+lift(children["fuze"]) == offset, f"{shell} composite {mount} lift")
            check(fuze["parent"] == f"{MOD}:item/strike_fuze_{mount}", f"{shell} {mount} fuze parent")
            _, mount_parts = resolved(fuze)
            mount_bounds = (offset + min(e["from"][1] for e in mount_parts), offset + max(e["to"][1] for e in mount_parts))
            check(mount_bounds == ((seat, seat+1.5) if mount == "head" else (0, 1.5)), f"{shell} {mount} {mount_bounds}")
            # Compare in the casing's raw coordinates, including rotated part origins.
            if facets and mount == "head":
                for x,y,z in vertices(mount_parts):
                    check(max(abs(x-8),abs(z-8),(abs(x-8)+abs(z-8))/sqrt(2)) <= 4.5 and y >= 0,
                          "unsupported Hellbomb cap contact")
            else:
                check_mount(shell, mount, mount_parts, offset-dy, parts)
            for x, y, z in vertices(mount_parts):
                mesh.append((x, y+offset, z))
        for context in VIEWS:
            view = body["display"][context]
            rx, ry, rz = view["rotation"]
            tx, ty, tz = view["translation"]
            if context.endswith("lefthand"):
                ry, rz, tx = -ry, -rz, -tx
            for point in mesh:
                offset = rotated([(v-8)*s for v, s in zip(point, view["scale"])], (rx, ry, rz))
                position = [v+t for v, t in zip(offset, (tx, ty, tz))]
                if context == "ground":
                    vector([position[0], position[2]], 2, -8, 8, shell+" ground footprint")
                    low, high = (0, 8.5) if facets else (-.001, 8.501)
                    vector([position[1]], 1, low, high, shell+" ground height")
                else:
                    vector(position, 3, -8, 8, shell+" "+context)
        print(f"{shell}: {len(parts)} elements, {len(facets)} polygon faces, head seat {seat}, X {bounds[0]}, Y {bounds[1]}, Z {bounds[2]}")
    print(f"Validated {len(paths)} models, {len(states)} blockstates and {len(texture_ids)} unique PNGs.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--minecraft-jar", type=Path, help="Minecraft 1.21.1 client resource JAR")
    args = parser.parse_args()
    candidates = sorted((ROOT/"build/moddev/artifacts").glob("*-minecraft-resources.jar"))
    archive = args.minecraft_jar or next(iter(candidates), Path.home()/".gradle/caches/neoformruntime/artifacts/minecraft_1.21.1_client.jar")
    with ZipFile(archive) as vanilla:
        validate(vanilla)
