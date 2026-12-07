"""Synthesize the impact voices on a mono timeline. SPDX-License-Identifier: MIT"""
from array import array
import math
import os
import subprocess
from pathlib import Path
import random
import shutil
import tempfile
import argparse

from audio_foley import Foley, RATE
from build_audio_override_pack import ASSETS as PACK_ASSETS, ROOT, TEMPLATE, convert, ffmpeg, peak_db
from impact_vorbis import write, read_master, fourier_transform

ASSETS = ROOT / "src/main/resources" / PACK_ASSETS / "sounds"
PACK_SOUNDS = TEMPLATE / PACK_ASSETS / "sounds"


def decay(t, tau):
    return math.exp(-t/tau)


def swell(t, attack, release):
    return (1-decay(t, attack))*decay(t, release) if t > 0 else 0.


class LowPass:
    """Two cascaded 1-pole lowpass filters: pure non-resonant, non-tonal blast rumble."""
    def __init__(self, hz):
        self.a = 1.0 - math.exp(-math.tau * hz / RATE)
        self.y1 = self.y2 = 0.0

    def next(self, x):
        a = self.a
        self.y1 += a * (x - self.y1)
        self.y2 += a * (self.y1 - self.y2)
        return self.y2


class HighPass:
    """Two cascaded 1-pole highpass filters for crisp air/shock-front crackle."""
    def __init__(self, hz):
        self.a = math.exp(-math.tau * hz / RATE)
        self.x1 = self.y1 = self.x2 = self.y2 = 0.0

    def next(self, x):
        a = self.a
        y1 = a * (self.y1 + x - self.x1)
        y2 = a * (self.y2 + y1 - self.x2)
        self.x1, self.y1 = x, y1
        self.x2, self.y2 = y1, y2
        return y2


class NoiseBand:
    """Two cascaded soft bandpass sections (low Q so noise stays natural, never whistling)."""
    def __init__(self, hz, q):
        w = math.tau*hz/RATE
        alpha = math.sin(w)/(2*q)
        self.b = alpha/(1+alpha)
        self.a1 = 2*math.cos(w)/(1+alpha)
        self.a2 = (alpha-1)/(1+alpha)
        self.x1 = self.x2 = self.y1 = self.y2 = self.z1 = self.z2 = 0.

    def next(self, x):
        y = self.b*(x-self.x2) + self.a1*self.y1 + self.a2*self.y2
        z = self.b*(y-self.y2) + self.a1*self.z1 + self.a2*self.z2
        self.x1, self.x2 = x, self.x1
        self.y1, self.y2 = y, self.y1
        self.z1, self.z2 = z, self.z1
        return z


class BlastBand:
    """Pure lowpass minus lower lowpass: flat, organic broadband rumble with zero tonal buzz."""
    def __init__(self, low_hz, high_hz):
        self.hi = LowPass(high_hz)
        self.lo = LowPass(low_hz) if low_hz > 0 else None

    def next(self, x):
        v = self.hi.next(x)
        return v - self.lo.next(x) if self.lo else v


def heavy(t):
    # Single continuous artillery shell blast: instantaneous shock snap -> massive dark rumble tail.
    snap = swell(t, .002, .085)
    boom = swell(t, .003, .36)
    tail = .48 * swell(t, .028, 1.05)
    low = 1.25 * boom + tail
    body = 1.15 * boom + .30 * snap + .68 * tail
    mid = .88 * boom + .55 * snap + .34 * tail
    high = .46 * boom + .95 * snap + .16 * tail
    air = .18 * boom + 1.00 * snap + .06 * tail
    return low, body, mid, high, air


def thunder_envelope(t):
    """The crack and pressure front share one onset. The sustained noise darkens into rumble."""
    crack = swell(t, .002, .20)
    front = swell(t, .012, 1.4)
    rumble = 1 - decay(t, .026)
    return (1.15*rumble + 1.65*front + 5.8*crack, .85*rumble + 1.30*front + 4.*crack,
            .38*rumble + front + .5*crack,
            .13*rumble + front + 1.6*crack, .08*rumble + .85*front + 2.2*crack)


def impact(duration, shape, seed, shares, *, turbulence=True):
    rng = random.Random(seed)
    # 100% broadband non-tonal blast filters: zero sine oscillators, zero resonant buzzing!
    filters = [
        BlastBand(18, 82),        # Deep tectonic sub-boom (<80 Hz)
        BlastBand(78, 240),       # Chest-slamming explosion punch (80-250 Hz)
        NoiseBand(520, .72),      # Thick gunpowder/air roar (250-1k Hz)
        NoiseBand(2050, .78),     # Fierce tearing shock crack (1-4k Hz)
        HighPass(4100),           # High-frequency air shred (>4k Hz)
    ]
    # Aperiodic random turbulence modulators (organic thunder billowing, never cyclic synth LFO).
    gust_slow = LowPass(2.2)
    gust_fast = LowPass(7.5)
    stems = [array('f') for _ in filters]
    bass_noise = [] if turbulence else [array('f'), array('f')]
    count = round(duration * RATE)
    for start in range(0, count, 44):
        current = shape(start / RATE)
        following = shape((start + 44) / RATE)
        steps = [(b - a) / 44 for a, b in zip(current, following)]
        for j in range(min(44, count - start)):
            t = (start + j) / RATE
            white = rng.uniform(-1, 1)
            billow = crackle = 1.
            if turbulence:
                turb = rng.uniform(-1, 1)
                billow += .55 * math.tanh(14.0 * gust_slow.next(turb)) * min(1.0, t / .25)
                crackle += .42 * math.tanh(9.0 * gust_fast.next(turb)) * min(1.0, t / .08)
            for k, band in enumerate(filters):
                v = band.next(white)
                if k < len(bass_noise):
                    bass_noise[k].append(v)
                env = current[k] + j * steps[k]
                mod = billow if k < 2 else crackle
                stems[k].append(v * env * mod)
    # Level the unshaped low-frequency noise so chance clusters cannot swell into another boom.
    for stem, noise in zip(stems, bass_noise):
        level_texture(stem, noise, round(.040 * RATE))
    # Soft-clip upper bands gently before weighting so spiky crackle doesn't steal low-end headroom.
    for k in (2, 3, 4):
        stem = stems[k]
        peak = max(map(abs, stem)) or 1.0
        drive = (1.45, 1.85, 2.05)[k - 2] / peak
        stems[k] = array('f', (math.tanh(drive * v) for v in stem))
    gains = [math.sqrt(share / (sum(v * v for v in stem) or 1e-12)) for share, stem in zip(shares, stems)]
    return array('f', (sum(x * g for x, g in zip(frame, gains)) for frame in zip(*stems)))


def thunder_eq(pcm):
    # Preserve the broad 3.925 kHz cut in the approved thunder masters.
    w = math.tau * 3925 / RATE
    alpha = math.sin(w) / (2 * .95)
    b = alpha / (1 + alpha)
    a1, a2 = 2 * math.cos(w) / (1 + alpha), (alpha - 1) / (1 + alpha)
    x1 = x2 = y1 = y2 = 0.
    for x in pcm:
        y = b * (x - x2) + a1 * y1 + a2 * y2
        yield x - .98 * y
        x2, x1, y2, y1 = x1, x, y1, y


def level_texture(pcm, noise, hop):
    """Interpolate local RMS measured on the carrier to preserve the designed gain envelope."""
    levels = []
    for center in range(0, len(pcm), hop):
        window = noise[max(0, center-hop):center+hop]
        levels.append(math.sqrt(sum(x*x for x in window) / len(window)))
    levels.append(levels[-1])
    for block, start in enumerate(range(0, len(pcm), hop)):
        level = levels[block]
        step = (levels[block+1] - level) / hop
        for j in range(min(hop, len(pcm)-start)):
            pcm[start+j] /= max(level + step*j, 1e-12)


def master_thunder(pcm, front, release, drive):
    pcm = array('f', thunder_eq(pcm))
    level_texture(pcm, pcm, RATE // 40)
    duration = len(pcm) / RATE
    for i, x in enumerate(pcm):
        t = i / RATE
        age = max(0., t - front)
        attack = (1 - decay(t, .002)) * (.88 + .12 * min(t / front, 1.))
        tail = (.89 + .11*decay(age, .24)) * math.exp(-age/release - .5*(age/duration)**2)
        pcm[i] = attack * tail * math.tanh(drive * x)
    return pcm


def plasma():
    rng = random.Random(101)
    edge = HighPass(620)
    # The initial gap breakdown and its irregular re-strikes all excite broadband noise.
    sparks = [(0., 1., .013), (.003, .6, .0045)]
    onset = .012
    while onset < .29:
        sparks.append((onset, rng.uniform(.35, .85) * decay(onset, .14), rng.uniform(.0015, .009)))
        onset += rng.uniform(.007, .039)
    for i in range(round(.32 * RATE)):
        t = i / RATE
        envelope = .16 * swell(t, .0004, .072)
        for onset, strength, release in sparks:
            envelope += strength * swell(t - onset, .00018, release)
        white = rng.uniform(-1., 1.)
        yield (.10 * white + .90 * edge.next(white)) * envelope


def true_peak(pcm):
    # Inspect the three fractional sample phases with a windowed-sinc interpolator.
    phases = []
    for phase in (.25,.5,.75):
        taps = []
        for k in range(-11,13):
            x = k-phase
            w = .42+.5*math.cos(math.pi*x/12)+.08*math.cos(math.tau*x/12)
            taps.append(w*math.sin(math.pi*x)/(math.pi*x))
        phases.append([v/sum(taps) for v in taps])
    bound = max(sum(map(abs,taps)) for taps in phases)
    padded = array('f',[0])*11 + pcm + array('f',[0])*12
    peak = max(map(abs,pcm))
    for start in range(0,len(pcm),128):
        end = min(len(pcm),start+128)
        if max(map(abs,padded[start:end+23]))*bound <= peak:
            continue
        for i in range(start,end):
            span = padded[i:i+24]
            peak = max(peak, *(abs(sum(v*w for v,w in zip(span,taps))) for taps in phases))
    return peak


def spectral_balance(pcm):
    size = 8192
    transform = fourier_transform(size)
    window = [.5-.5*math.cos(math.tau*i/size) for i in range(size)]
    energy = [0.]*5
    bands = [sum(k*RATE/size>=cut for cut in (80,250,1000,4000)) for k in range(size//2+1)]
    first, last = math.ceil(30*size/RATE), math.floor(200*size/RATE)
    low_bins = [0.] * (last-first+1)
    padded = array('f',[0])*(size//2) + pcm + array('f',[0])*size
    for start in range(0,len(pcm)+size//2,size//4):
        spectrum = transform([v*w for v,w in zip(padded[start:start+size],window)])
        for k,band in enumerate(bands):
            energy[band] += abs(spectrum[k])**2
        for k in range(first, last+1):
            low_bins[k-first] += abs(spectrum[k])**2
    return energy, max(low_bins)/(sum(low_bins)/len(low_bins))


def arc_flatness(pcm):
    # Short windows expose a moving whistle that would smear out in a whole-file spectrum.
    size = 1024
    fft = fourier_transform(size)
    window = [.5 - .5 * math.cos(math.tau*i/size) for i in range(size)]
    first, last = math.ceil(1000*size/RATE), math.floor(12000*size/RATE)
    frames = []
    for start in range(0, len(pcm) - size + 1, size // 4):
        spectrum = fft([x*w for x, w in zip(pcm[start:start+size], window)])
        power = [abs(z)**2 for z in spectrum[first:last+1]]
        mean = sum(power) / len(power)
        flatness = math.exp(sum(math.log(max(p, 1e-30)) for p in power) / len(power)) / max(mean, 1e-30)
        frames.append((mean, flatness))
    gate = .001 * max(mean for mean, _ in frames)
    return min(flatness for mean, flatness in frames if mean >= gate)


def loudness(pcm):
    # Mono BS.1770 K-weighting at 44.1 kHz, then 400 ms blocks with 75% overlap.
    def section(samples,b0,b1,b2,a1,a2):
        x1=x2=y1=y2=0.
        for x in samples:
            y=b0*x+b1*x1+b2*x2-a1*y1-a2*y2
            yield y
            x2,x1,y2,y1=x1,x,y1,y

    # A sub-400 ms cue needs silence padding to fill one BS.1770 integration block.
    if len(pcm) < 4 * (RATE // 10):
        pcm = pcm + array('f', [0]) * (4 * (RATE // 10) - len(pcm))
    shelf = section(pcm,1.53084123005,-2.65097999515,1.16907907992,-1.66365511326,.712595428074)
    weighted = section(shelf,1.,-2.,1.,-1.98916967363,.989199035787)
    hops = []
    acc = 0.
    for i,y in enumerate(weighted,1):
        acc += y*y
        if i%(RATE//10)==0:
            hops.append(acc/(RATE//10))
            acc = 0.
    blocks = [sum(hops[i:i+4])/4 for i in range(len(hops)-3)]
    audible = [v for v in blocks if v > 10**((-70+.691)/10)]
    gate = .1*sum(audible)/len(audible)
    gated = [v for v in audible if v>=gate]
    return -.691+10*math.log10(sum(gated)/len(gated))


def check_thunder(name, pcm):
    for window in (RATE // 4, RATE // 2):
        previous_peak = previous_power = math.inf
        for start in range(0, len(pcm), window):
            frame = pcm[start:start+window]
            peak = max(map(abs, frame))
            power = sum(x*x for x in frame) / len(frame)
            if peak >= previous_peak or power >= previous_power:
                raise ValueError(f'{name}: renewed attack at {start/RATE:.2f} s ({window/RATE:.2f} s window)')
            previous_peak, previous_power = peak, power


def export(stage,name,pcm,db,limits=None):
    if name == 'heavy':
        drive = 2.1 / max(map(abs, pcm))
        pcm = array('f', (math.tanh(drive * v) for v in pcm))
    nuclear = name == 'fusion'
    if nuclear:
        pcm = master_thunder(pcm, .18, 4.5, 1.)
    reference_peak = true_peak(pcm) if nuclear else max(map(abs, pcm))
    gain = 10**(db/20) / reference_peak
    for i in range(len(pcm)):
        fade = min(1., i/(.0015*RATE), (len(pcm)-1-i)/(.15*RATE))
        pcm[i] *= gain*fade
    path = stage / f'impact_{name}.ogg'
    write(path,pcm,RATE)
    decoded = read_master(path)
    peak = 20*math.log10(true_peak(decoded))
    if len(decoded) != len(pcm) or peak > (-9 if name == 'fusion_plasma' else -1.2):
        raise ValueError(f'{name}: decoded samples {len(decoded)}, true peak {peak:.2f}')
    energy, tonality = spectral_balance(decoded)
    shares = [100*e/sum(energy) for e in energy]
    if limits:
        if sum(shares[:2]) < 55:
            raise ValueError(f'{name}: insufficient energy below 250 Hz')
        for value,(low,high) in zip(shares[-2:],limits):
            if not low <= value <= high:
                raise ValueError(f'{name}: measured {value:.2f}% outside {low}–{high}% (all={shares})')
        if tonality > 4.5:
            raise ValueError(f'{name}: low-end tonality {tonality:.1f} too pitched/buzzing')
    lufs = loudness(decoded)
    if nuclear:
        check_thunder(name, decoded)
        low, high = -14.5, -13.
        if not low <= lufs <= high:
            raise ValueError(f'{name}: decoded loudness {lufs:.2f} outside {low} to {high} LUFS')
    if name == 'fusion_plasma':
        if not .25 <= len(decoded) / RATE <= .40:
            raise ValueError('Plasma pre-sound must last 0.25–0.40 s')
        flatness = arc_flatness(decoded)
        if flatness < .45 or tonality > 4.5:
            raise ValueError(f'Plasma arc has a tonal component: flatness {flatness:.3f}, low-bin ratio {tonality:.2f}')
        print(f'Arc minimum 1–12 kHz flatness in active 23 ms frames: {flatness:.3f}', flush=True)
    print(f'{name:14s} {len(decoded)/RATE:5.2f}s  {lufs:6.2f} LUFS  {peak:6.2f} dBTP  '
          + '  '.join(f'{v:5.2f}%' for v in shares) + f'  ton={tonality:.2f}',flush=True)
    return energy[-2:]


def cluster(f):
    f.metal(0, .85, [(207, .071, .8), (494, .039, .42), (1593, .017, .19)])
    f.noise(.006, .32, 2180, .62, 1.55, .003, .26)
    for i in range(6):
        f.click(.035 + i * .023, .45 - .045 * i, 2020 + 310 * i)


def bomblet(f):
    f.noise(0, .062, 2890, .65, 2.4, .001, .056)
    f.noise(.003, .21, 510, .68, 2.6, .002, .19)
    f.sweep(.003, .13, 184, 74, .67, .002, .11)
    f.noise(.05, .40, 176, .72, .81, .014, .36)


def airburst(f):
    f.noise(0, .18, 3200, .59, 2.1, .001, .16)
    f.metal(0, .68, [(319, .072, .9), (1573, .028, .56), (4103, .013, .32)])
    f.noise(.06, .88, 1860, .8, .91, .065, .61, flutter=39)
    for i in range(5):
        f.sweep(.08 + .057 * i, .23, 4200 - i * 270, 740 - i * 78, .14, .009, .13)


def rail_impact(f):
    f.sweep(0, .043, 4100, 220, .93, .001, .007)
    f.noise(.011, .105, 3700, .65, 2.3, .001, .09)
    f.metal(.026, .88, [(131, .20, .74), (696, .11, .49), (1388, .065, .39)])
    f.sweep(.045, .66, 104, 43, .85, .012, .51)
    f.noise(.06, 1.72, 115, .64, 3.9, .030, 1.44)


def eagle(f):
    # Approaching turbine partials cross the listener ahead of the wake.
    f.sweep(0, 1.28, 2170, 1530, .31, .89, .28)
    f.sweep(.76, .61, 1540, 630, .43, .26, .25, square=.23)
    f.noise(0, 1.37, 2030, .80, 1.64, .97, .34)
    f.noise(.42, 1.35, 730, .68, 2.37, .60, .67)
    f.noise(.83, 1.37, 204, .66, 3.3, .21, 1.07)


def orbital(f):
    # A muffled direct thump followed by two diffuse atmospheric reflections.
    for onset, gain in [(0, 1), (.17, .34), (.38, .17)]:
        f.sweep(onset, .35, 124, 47, .73 * gain, .012, .31)
        f.noise(onset, .48, 370, .71, 2.6 * gain, .009, .44)
    f.noise(.08, 1.12, 137, .79, 2.1, .063, .96)


def rail_fire(f):
    f.sweep(0, .094, 2650, 460, .63, .002, .057, square=.65)
    f.noise(.004, .14, 2350, .75, 1.7, .002, .12)
    f.sweep(.11, .50, 143, 56, .56, .018, .43)
    f.noise(.12, .98, 220, .65, 2.9, .038, .84)


def export_tactical(stage):
    for name, score in [
        ('impact_cluster', cluster), ('impact_cluster_bomblet', bomblet),
        ('impact_airburst', airburst), ('impact_railcannon', rail_impact),
        ('eagle_flyby', eagle), ('orbital_fire', orbital), ('railcannon_fire', rail_fire),
    ]:
        cue = Foley(name)
        score(cue)
        write(stage / f'{name}.ogg', cue.master(-5 if score == bomblet else -3.5), RATE)


def decode(path, filters=None, *, rate=RATE):
    import numpy as np
    args = ["-af", filters] if filters else []
    data = subprocess.check_output([
        os.environ.get("FFMPEG", "ffmpeg"), "-nostdin", "-v", "error", "-xerror",
        "-i", str(path), *args, "-ac", "1", "-ar", str(rate), "-f", "f32le", "-",
    ])
    return np.frombuffer(data, dtype="<f4").astype(float)


def nuclear(folder, fusion):
    import numpy as np
    roles = ("", "_close", "_low", "_tail", "_echo")
    if fusion:
        variants = (4, 3, 2, 4, 2)
        gains = (1., .49, .66, .46, .29)
        delays = (0, 0, .14, .68, 1.60)
        speed, duration, drive = .84, 19.9, 1.62
        cutoff, fade_in, bed_db = 170, .15, -11
        name = "fusion"
    else:
        variants = (1, 1, 1, 1, 1)
        gains = (1., .507, .440, .304, .231)
        delays = (0, 0, .10, .55, 1.30)
        speed, duration, drive = 1., 15.862653, 1.45
        cutoff, fade_in, bed_db = 190, .12, -12
        name = "fission"

    filters = f"aresample={RATE},asetrate={round(RATE * speed)},aresample={RATE}"
    if fusion:
        filters += ",highshelf=f=960:g=-2.5,bass=f=100:g=1.2,lowpass=f=6000"
    mix = np.zeros(round(duration * RATE))
    for role, variant, gain, delay in zip(roles, variants, gains, delays):
        prefix = "sfx_hellbomb_pack_blast" + role
        matches = list((folder / "blast" / prefix).glob(f"{prefix}_{variant}_*.ogg"))
        if len(matches) != 1:
            raise ValueError(f"Expected one {prefix} variant {variant} under {folder / 'blast'}")
        start = round(delay * RATE)
        layer = decode(matches[0], filters)[:len(mix) - start]
        mix[start:start + len(layer)] += gain * layer
    mix /= np.max(abs(mix))

    # Cascade two second-order sections with the Q values of a fourth-order Butterworth filter.
    bed_filters = (f"aresample={RATE},asetrate={round(.90 * RATE)},aresample={RATE},"
                   f"lowpass=f={cutoff}:t=q:w=0.541196:p=2,lowpass=f={cutoff}:t=q:w=1.306563:p=2")
    bed = decode(folder / f"old_impact_{name}.ogg", bed_filters)[:len(mix)]
    t = np.arange(len(mix)) / RATE
    bed *= np.minimum(t[:len(bed)] / fade_in, 1)
    mix[:len(bed)] += bed / np.max(abs(bed)) * 10 ** (bed_db / 20)
    return np.tanh(drive * mix) * np.clip((duration - t) / .45, 0, 1)


def encode_master(stage, name, pcm):
    wav = stage / "master.wav"
    subprocess.run([
        os.environ.get("FFMPEG", "ffmpeg"), "-v", "error", "-y", "-f", "f32le",
        "-ar", str(RATE), "-ac", "1", "-i", "pipe:0", "-c:a", "pcm_f32le", str(wav),
    ], input=pcm.astype("<f4").tobytes(), check=True)
    path = stage / f"impact_{name}.ogg"
    convert(wav, stage).replace(path)
    return path


def solo_silo(folder, stage):
    import numpy as np
    layers = []
    for role, gain in (("crack", 1.), ("body", 1.45), ("tail", 1.10)):
        stem = f"sfx_solo_silo_impact_{role}"
        matches = list((folder / stem).glob(f"{stem}_1_*.ogg"))
        if len(matches) != 1:
            raise ValueError(f"Expected one first {role} stem in {folder / stem}")
        layers.append(gain * decode(matches[0]))

    bed = decode(folder / "head_impact_super_heavy.ogg",
                 f"aresample={RATE},asetrate={round(.92 * RATE)},aresample={RATE},"
                 "lowpass=f=210:t=q:w=0.541196:p=2,lowpass=f=210:t=q:w=1.306563:p=2,afade=d=0.075")
    mix = np.zeros(max(len(bed), *(len(layer) for layer in layers)))
    for layer in layers:
        mix[:len(layer)] += layer
    mix /= max(np.max(abs(mix)), 1e-12)
    mix[:len(bed)] += bed * (10 ** (-9 / 20) / max(np.max(abs(bed)), 1e-12))
    # More drive at the pressure front keeps the initial crack audible over the rolling tail.
    t = np.arange(len(mix)) / RATE
    return encode_master(stage, "super_heavy", np.tanh(2.30 * (1 + .60 * np.exp(-t / .38)) * mix))


def soften_heavy(source, stage):
    filtered = stage / "heavy-eq.wav"
    ffmpeg(["-i", source, "-af", "highshelf=f=1400:g=-4,lowpass=f=3900:p=2",
            "-c:a", "pcm_f32le", filtered])
    return convert(filtered, stage)


def main():
    parser = argparse.ArgumentParser(description="Render the softened 380 mm master or export source mixes for comparison.")
    parser.add_argument("--output-dir", type=Path, help="separate output directory (required for source mixes)")
    parser.add_argument("--solo-silo-sources", type=Path, help="export the three Solo Silo stems over head_impact_super_heavy.ogg")
    parser.add_argument("--hellbomb-sources", type=Path, help="export the two nuclear mixes from blast/ and the old masters")
    args = parser.parse_args()
    external = args.solo_silo_sources or args.hellbomb_sources
    if external and (not args.output_dir or args.output_dir.resolve() in (ASSETS.resolve(), PACK_SOUNDS.resolve())):
        parser.error("Source mixes require a separate --output-dir.")
    destinations = (args.output_dir,) if args.output_dir else (ASSETS, PACK_SOUNDS)
    with tempfile.TemporaryDirectory() as tmp:
        stage = Path(tmp)
        if external:
            masters = []
            if args.solo_silo_sources:
                masters.append(solo_silo(args.solo_silo_sources, stage))
            if args.hellbomb_sources:
                for name in ("fission", "fusion"):
                    pcm = nuclear(args.hellbomb_sources, name == "fusion")
                    masters.append(encode_master(stage, name, pcm))
            for master in masters:
                peak = peak_db(master)
                if not -1.65 <= peak <= -1.50:
                    raise ValueError(f"{master.name}: decoded sample peak {peak:.6f} dBFS")
            args.output_dir.mkdir(parents=True, exist_ok=True)
            for master in masters:
                with master.open("rb") as src, (args.output_dir / master.name).open("xb") as dest:
                    shutil.copyfileobj(src, dest)
        else:
            pcm = impact(3.60, heavy, 380, (46, 32, 12.0, 9.0, 1.0))
            export(stage, "heavy", pcm, -2.0, ((4.5, 8.5), (0.4, 1.8)))
            master = soften_heavy(stage / "impact_heavy.ogg", stage)
            for dest in destinations:
                dest.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(master, dest / "impact_heavy_synth.ogg")


if __name__ == "__main__":
    main()
