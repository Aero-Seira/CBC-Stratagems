"""Mono Vorbis I writer for the procedural stems. Original implementation, MIT.
One window size, a flat floor and a scalar companded residue keep sharp attacks.
Format reference: https://xiph.org/vorbis/doc/Vorbis_I_spec.html
"""
from array import array
from bisect import bisect_left
import cmath
import math
import struct
import zlib

BLOCK = 256
HOP = BLOCK // 2
WINDOW = [math.sin(math.pi/2*math.sin(math.pi*(n+.5)/BLOCK)**2) for n in range(BLOCK)]
PRE = [cmath.exp(-1j*math.pi*n/BLOCK) for n in range(BLOCK)]
POST = [cmath.exp(-2j*math.pi*(BLOCK/4+.5)*(k+.5)/BLOCK) for k in range(HOP)]
BIT_REVERSE = [int(f'{n:08b}'[::-1], 2) for n in range(256)]
# Lookup type 1: asymmetric endpoints, exact zero at index 128, dense quiet coefficients.
LEVELS = [round(32768+math.copysign(32767*(abs(i-128)/128)**2.6, i-128)) for i in range(256)]
CUTS = [(a+b)/2 for a, b in zip(LEVELS, LEVELS[1:])]


class Bits:
    def __init__(self):
        self.value = self.length = 0

    def put(self, *fields):
        for value, width in fields:
            self.value |= value << self.length
            self.length += width

    def bytes(self):
        return self.value.to_bytes((self.length+7)//8, 'little')


def setup():
    bits = Bits()
    bits.put((1, 8))  # two codebooks
    for entries, width, lookup in ((2, 1, 0), (256, 8, 1)):
        bits.put((0x564342, 24), (1, 16), (entries, 24), (1, 1),
                 (width-1, 5), (entries, entries.bit_length()), (lookup, 4))
        if lookup:
            # Vorbis packed floats use a signed mantissa and a biased binary exponent.
            negative_one = (1 << 31) | (768 << 21) | (1 << 20)
            quant_step = (753 << 21) | (1 << 20)
            bits.put((negative_one, 32), (quant_step, 32), (15, 4), (0, 1))
            bits.put(*[(v, 16) for v in LEVELS])
    bits.put((0, 6), (0, 16))  # one unused time transform
    bits.put((0, 6), (1, 16), (0, 5), (0, 2), (7, 4))  # floor 1, two endpoints
    bits.put((0, 6), (1, 16), (0, 24), (HOP, 24), (HOP-1, 24),
             (0, 6), (0, 8), (1, 3), (0, 1), (1, 8))  # residue 1, one partition
    bits.put((0, 6), (0, 16), (0, 1), (0, 1), (0, 2), (0, 8), (0, 8), (0, 8))
    bits.put((0, 6), (0, 1), (0, 16), (0, 16), (0, 8), (1, 1))  # mode and framing
    return b'\x05vorbis'+bits.bytes()


def fourier_transform(size):
    """Plan a radix-2 FFT once for either the lapped codec or the mastering window."""
    digits = size.bit_length()-1
    reverse = [int(f'{i:0{digits}b}'[::-1], 2) for i in range(size)]
    roots = [[cmath.exp(-2j*math.pi*i/width) for i in range(width//2)]
             for width in (1 << n for n in range(1, digits+1))]

    def transform(values):
        data = [values[i] for i in reverse]
        for twiddles in roots:
            half = len(twiddles)
            for start in range(0, size, half*2):
                for k, w in enumerate(twiddles, start):
                    even, odd = data[k], data[k+half]*w
                    data[k], data[k+half] = even+odd, even-odd
        return data
    return transform


fft = fourier_transform(BLOCK)


def packet(samples):
    spectrum = fft([x*w*phase for x, w, phase in zip(samples, WINDOW, PRE)])
    bits = Bits()
    bits.put((0, 1), (1, 1), (255, 8), (255, 8), (0, 1))
    for z, phase in zip(spectrum, POST):
        coefficient = (z*phase).real * (4/BLOCK)
        index = bisect_left(CUTS, (coefficient+1)*32768)
        bits.put((BIT_REVERSE[index], 8))
    return bits.bytes()


def crc_entry(i):
    value = i << 24
    for _ in range(8):
        value = ((value << 1) ^ (0x04c11db7 if value >> 31 else 0)) & 0xffffffff
    return value


CRC = [crc_entry(i) for i in range(256)]


def page(serial, sequence, granule, flags, packets):
    segments = []
    for data in packets:
        whole, rem = divmod(len(data), 255)
        segments.extend([255]*whole+[rem])
    header = struct.pack('<4sBBQIIIB', b'OggS', 0, flags, granule, serial, sequence, 0, len(segments))
    result = bytearray(header+bytes(segments)+b''.join(packets))
    check = 0
    for v in result:
        check = ((check << 8) & 0xffffffff) ^ CRC[(check >> 24) ^ v]
    struct.pack_into('<I', result, 22, check)
    return result


def write(path, samples, rate):
    serial = zlib.crc32(path.stem.encode())
    ident = b'\x01vorbis'+struct.pack('<IBIiiiBB', 0, 1, rate, 0, 0, 0, 0x88, 1)
    vendor, license = b'CBC Stratagems', b'LICENSE=MIT'
    comment = b'\x03vorbis'+struct.pack('<I', len(vendor))+vendor+struct.pack('<II', 1, len(license))+license+b'\x01'
    blocks = (len(samples)+HOP-1)//HOP+1  # initial overlap priming plus the final padded block
    padded = array('f', [0])*HOP + samples + array('f', [0])*BLOCK
    with path.open('wb') as out:
        out.write(page(serial, 0, 0, 2, [ident]))
        out.write(page(serial, 1, 0, 0, [comment, setup()]))
        packets = []
        sequence = 2
        for n in range(blocks):
            packets.append(packet(padded[n*HOP:n*HOP+BLOCK]))
            last = n == blocks-1
            if last or len(packets) == 64:
                out.write(page(serial, sequence, min(len(samples), n*HOP), 4 if last else 0, packets))
                sequence += 1
                packets.clear()


def read_master(path):
    """Meter the emitted profile by reading back its packets and overlap-adding the inverse MDCT."""
    output, previous = array('f'), None
    with path.open('rb') as src:
        while header := src.read(27):
            _, _, _, granule, _, sequence, _, count = struct.unpack('<4sBBQIIIB', header)
            segments = src.read(count)
            data = src.read(sum(segments))
            if sequence < 2:
                continue
            # Each audio packet in this profile fits one lacing segment.
            pos = 0
            for size in segments:
                bits = int.from_bytes(data[pos:pos+size], 'little') >> 19
                pos += size
                coefficients = []
                for phase in POST:
                    coefficients.append((LEVELS[BIT_REVERSE[bits & 255]]/32768-1)*phase)
                    bits >>= 8
                wave = fft(coefficients+[0]*HOP)
                block = [(z*phase).real*w for z, phase, w in zip(wave, PRE, WINDOW)]
                if previous is not None:
                    output.extend(a+b for a, b in zip(previous, block))
                previous = block[HOP:]
    return output[:granule]
