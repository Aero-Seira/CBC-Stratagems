#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
"""Check local block/item model geometry, materials, inheritance, overrides and blockstates."""
import argparse
import json
from functools import lru_cache
from io import BytesIO
from pathlib import Path
from zipfile import ZipFile

from PIL import Image
from generate_shell_models import rotated, vertices

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "src/main/resources/assets"
MOD = "cbc_stratagems"
HEIGHTS = {"heavy_he_shell": 24, "super_heavy_bomb": 31, "fission_shell": 28, "fusion_shell": 32}
VIEWS = {"gui", "ground", "fixed", "firstperson_righthand", "firstperson_lefthand",
         "thirdperson_righthand", "thirdperson_lefthand"}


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
            size = 64 if ref in shell_textures else 16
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

    shell_textures = {f"{MOD}:block/{s}" for s in HEIGHTS}
    local = ASSETS / MOD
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

    for shell, h in HEIGHTS.items():
        ref = f"{MOD}:block/{shell}"
        body = model(ref)
        check(VIEWS <= body["display"].keys(), f"missing display context on {shell}")
        mesh = list(vertices(body["elements"]))
        bounds = [(round(min(col), 4), round(max(col), 4)) for col in zip(*mesh)]
        check(bounds[1] == (0, h), f"{shell} height {bounds[1]}")
        flight = model(ref+"/flight")["transform"]
        for point in mesh:
            baked = [(v-8)*flight["scale"]+8+t*16 for v, t in zip(point, flight["translation"])]
            vector(baked, 3, -16.00001, 32.00001, shell+" baked flight mesh")
        item = model(f"{MOD}:item/{shell}")
        check(item["parent"] == ref, f"{shell} bare item parent")
        for state, mount in enumerate(("head", "base"), 1):
            override = item["overrides"][state-1]
            check(override["predicate"] == {"createbigcannons:fuze_state": state}, f"{shell} {mount} predicate")
            children = model(override["model"])["children"]
            check(children["shell"]["parent"] == ref, f"{shell} missing casing")
            check(children["fuze"]["parent"] == ref+"/"+mount+"_fuze", f"{shell} {mount} partial")
            fuze = model(children["fuze"]["parent"])
            offset = 16 * fuze.get("transform", {}).get("translation", [0, 0, 0])[1]
            _, parts = resolved(fuze)
            mount_bounds = (offset + min(e["from"][1] for e in parts), offset + max(e["to"][1] for e in parts))
            check(mount_bounds == ((h-1.5, h) if mount == "head" else (0, 1.5)), f"{shell} {mount} {mount_bounds}")
            for x, y, z in vertices(parts):
                mesh.append((x, y+offset, z))
        for context in ("gui", "fixed"):
            view = body["display"][context]
            for point in mesh:
                offset = rotated([(v-8)*s for v, s in zip(point, view["scale"])], view["rotation"])
                xy = [v+t for v, t in zip(offset, view["translation"])][:2]
                vector(xy, 2, -8, 8, shell+" "+context)
        print(f"{shell}: X {bounds[0]}, Y {bounds[1]}, Z {bounds[2]}")
    print(f"Validated {len(paths)} models, {len(states)} blockstates and {len(texture_ids)} unique PNGs.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--minecraft-jar", type=Path, help="Minecraft 1.21.1 client resource JAR")
    args = parser.parse_args()
    candidates = sorted((ROOT/"build/moddev/artifacts").glob("*-minecraft-resources.jar"))
    archive = args.minecraft_jar or next(iter(candidates), Path.home()/".gradle/caches/neoformruntime/artifacts/minecraft_1.21.1_client.jar")
    with ZipFile(archive) as vanilla:
        validate(vanilla)
