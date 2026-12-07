"""Sculpt pixel flipbooks and optical emission maps on their native grids. SPDX-License-Identifier: MIT"""
import json
import math
from pathlib import Path
import random
import struct
import zlib

ASSETS = Path(__file__).resolve().parents[1] / 'src/main/resources/assets/cbc_stratagems'
COUNTS = {'fire': 10, 'fusion_fire': 10, 'bright_cloud': 12, 'smoke': 12,
          'ember_smoke': 10, 'dust': 12, 'spark': 4}
# Planar facets of overlapping pixel clusters, from side shadow to exposed face.
PALETTES = {
    'smoke': ('262936 454b57 717782 999ca0', '525b67 707986 929ca3 b4b9b6'),
    'dust': ('503d36 82624b b48f69 d9bd91', '696261 92877c b5aa95 d2c7ae'),
    'bright_cloud': ('929da9 c0c9cd e4e4d7 fffbed', 'adb7c1 cdd4d5 eceee6 fffff4'),
    'fire': ('ad4327 f48028 ffc45b fff1b3', '5a3837 8b4b3a cb693a f5a653'),
    'ember_smoke': ('483f4b 805044 b96d48 f0aa66', '535461 78717a 9d8c87 c3a99b'),
    'fusion_fire': ('ecc7ae ffdccb fff0d9 fffff7', 'c9bdb8 e3d4ca f4e3d9 fff5e8'),
}


def clamp(x):
    return max(0., min(1., x))


def smooth(x):
    x = clamp(x)
    return x*x*(3-2*x)


def mix(a, b, t):
    return tuple(round(x+(y-x)*t) for x, y in zip(a, b))


# Each stamp has stepped edges and contiguous highlight planes. Overlap order
# persists through the flipbook so a moving notch can be followed across frames.
STAMPS = [
    ('..22.', '.3222', '33221', '22211', '.110.'),
    ('.332..', '333222', '.22221', '.2111.', '..10..'),
    ('..32', '.332', '3221', '2211', '.100'),
    ('.3222', '33221', '2221.', '.110.'),
]


def cloud(kind, frame):
    count = COUNTS[kind]
    birth, late = [[bytes.fromhex(word) for word in key.split()] for key in PALETTES[kind]]
    palette = [(*mix(a,b,smooth(frame/(count-1))),255) for a,b in zip(birth,late)]
    rng = random.Random(713 + list(COUNTS).index(kind)*73)
    # Two offset ridges, with an open notch between the top and right shoulders.
    anchors = [(4,10),(8,11),(11,8),(4,6),(8,7),(6,3),(10,4),(2,8),(7,9)]
    tear = max(0, frame-(count-5))
    pixels = [(0,0,0,0)]*256
    for i, (cx,cy) in enumerate(anchors):
        stamp = rng.choice(STAMPS)
        dx,dy = rng.uniform(-1,1),rng.uniform(-1,1)
        u = frame/(count-1)
        x0 = round(cx - 2 + dx*1.8*u + .22*tear*dx)
        y0 = round(cy - 2 + dy*1.6*u - u)
        if tear and i in ((7,8),(1,7,8),(1,3,5,7,8),(0,1,3,5,6,7,8))[tear-1]:
            continue
        for y,row in enumerate(stamp):
            for x,ink in enumerate(row):
                if ink=='.' or not (0<=x0+x<16 and 0<=y0+y<16):
                    continue
                if tear and (x==0 or y==len(stamp)-1 or (tear>=3 and x+y>5)):
                    continue
                pixels[(y0+y)*16+x0+x] = palette[int(ink)]
    return pixels


SPARKS = [('..WW', '.YY.', '.G..', 'R...'), ('..W.', '.YY.', '.G..', 'R...'),
          ('..W.', '.YY.', '.G..', '....'), ('....', '..Y.', '.GR.', '....')]
SPARK_INK = {'.': (0,0,0,0), 'W': (255,252,224,255), 'Y': (255,208,95,255),
             'G': (251,131,43,255), 'R': (170,67,48,255)}


def optics(name, size):
    # Preserve the optical texture IDs used by existing resource packs.
    edge, heart = {
        'glare_warm': ((255,163,63), (255,251,244)),
        'glare_fusion_blue': ((255,226,205), (255,253,241)),
        'glare_fusion_violet': ((246,218,211), (255,244,227)),
    }[name]
    for y in range(size):
        for x in range(size):
            if name == 'glare_warm' and x in (size//2-1, size//2) and y in (size//2-1, size//2):
                yield (255, 255, 255, 255)
                continue
            u,v = (2*x+1)/size-1, (2*y+1)/size-1
            r = math.hypot(u,v)
            bloom = math.exp(-5.8*r*r)
            core = math.exp(-36*(u*u+1.34*v*v))
            power = (.51*bloom+.49*core)*smooth((1-r)/.27)
            # Restrict the white temperature peak to the inner heart of the solar corona.
            heat = core*core if name == 'glare_fusion_blue' else core
            yield (*mix(edge,heart,heat),round(255*power))


def png(path, size, pixels):
    def chunk(tag, data):
        return struct.pack('>I', len(data))+tag+data+struct.pack('>I', zlib.crc32(tag+data))

    rgba = b''.join(map(bytes, pixels))
    assert len(rgba) == size*size*4
    raw = b''.join(b'\0'+rgba[i:i+size*4] for i in range(0, len(rgba), size*4))
    header = struct.pack('>2I5B', size, size, 8, 6, 0, 0, 0)
    path.write_bytes(b'\x89PNG\r\n\x1a\n'+chunk(b'IHDR', header)+chunk(b'IDAT', zlib.compress(raw, 9))+chunk(b'IEND', b''))


if __name__ == '__main__':
    target = ASSETS / 'textures/particle'
    target.mkdir(parents=True, exist_ok=True)
    (ASSETS/'particles').mkdir(exist_ok=True)
    for kind, count in COUNTS.items():
        names = []
        for frame in range(count):
            name = f'impact_{kind}_{frame}'
            spark = kind == 'spark'
            pixels = (SPARK_INK[c] for row in SPARKS[frame] for c in row) if spark else cloud(kind, frame)
            png(target/(name+'.png'), 4 if spark else 16, pixels)
            names.append('cbc_stratagems:'+name)
        particle = 'underlit_smoke' if kind == 'ember_smoke' else kind
        (ASSETS/f'particles/impact_{particle}.json').write_text(json.dumps({'textures': names}, indent=2)+'\n')
    vfx = ASSETS/'textures/vfx'
    vfx.mkdir(exist_ok=True)
    for name in ['glare_warm', 'glare_fusion_blue', 'glare_fusion_violet']:
        png(vfx/(name+'.png'), 256, optics(name, 256))
