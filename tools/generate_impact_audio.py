"""Synthesize the impact voices on a mono timeline. SPDX-License-Identifier: MIT"""
from array import array
import math
from pathlib import Path
import random
import tempfile

from impact_vorbis import write, read_master, fourier_transform

RATE = 44100
ASSETS = Path(__file__).resolve().parents[1] / 'src/main/resources/assets/cbc_stratagems/sounds'
# First tick after the loudest slam in both decoded masters. Kept in sync with ImpactFeedback.
RING_DELAY_TICKS = 4


def decay(t, tau):
    return math.exp(-t/tau)


def tone(cycles):
    return math.sin(math.tau * cycles)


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


def super_heavy(t):
    # Massive 500kg thermobaric strike: violent detonation -> roaring fire-blast -> rolling shock tail.
    snap = swell(t, .002, .15)
    strike = 1.38 * swell(t, .0035, .52)
    fuel = .76 * swell(t, .04, 1.38)
    rumble = .42 * swell(t, .14, 2.55)
    low = strike + .80 * fuel + rumble
    body = strike + .35 * snap + .92 * fuel + .80 * rumble
    mid = .95 * strike + .72 * snap + .88 * fuel + .50 * rumble
    high = .72 * strike + 1.08 * snap + .82 * fuel + .32 * rumble
    air = .44 * strike + 1.18 * snap + .66 * fuel + .18 * rumble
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


def ring_pocket(pcm):
    # Leave a broad pocket around the tinnitus frequencies in the blast noise.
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
    pcm = array('f', ring_pocket(pcm))
    level_texture(pcm, pcm, RATE // 40)
    duration = len(pcm) / RATE
    for i, x in enumerate(pcm):
        t = i / RATE
        age = max(0., t - front)
        attack = (1 - decay(t, .002)) * (.88 + .12 * min(t / front, 1.))
        tail = (.89 + .11*decay(age, .24)) * math.exp(-age/release - .5*(age/duration)**2)
        pcm[i] = attack * tail * math.tanh(drive * x)
    return pcm


def tinnitus():
    pressure = BlastBand(50, 240)
    ear = NoiseBand(340, .8)
    rng = random.Random(4050)
    for i in range(7*RATE):
        t = i/RATE
        rise = min(t/.005, 1)
        env = rise*rise*(3-2*rise)*decay(t,2.6)*(1-(t/7)**2)**2
        drift = .12*tone(.41*t)
        ring = .41*tone(3800*t+drift) + .06*tone(3802.1*t+drift) + .18*tone(4050*t-drift)
        noise = rng.uniform(-1, 1)
        hollow = 4.2*pressure.next(noise) + 1.8*ear.next(noise)
        yield env*ring + .65*swell(t, .012, 1.25)*hollow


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


def ring_band_energy(pcm, windows):
    size = 2048
    fft = fourier_transform(size)
    hann = [.5 - .5*math.cos(math.tau*i/size) for i in range(size)]
    bins = range(math.ceil(3500*size/RATE), math.floor(4400*size/RATE)+1)
    energy = []
    for start, end in windows:
        total = 0.
        for i in range(round(start*RATE), round(end*RATE)-size+1, size//4):
            spectrum = fft([x*w for x, w in zip(pcm[i:i+size], hann)])
            total += sum(abs(spectrum[k])**2 for k in bins)
        energy.append(total)
    return energy


def check_thunder(name, pcm):
    tick = RATE // 20
    onset = RING_DELAY_TICKS * tick
    powers = [sum(x*x for x in pcm[i:i+tick]) for i in range(0, len(pcm), tick)]
    if max(powers[RING_DELAY_TICKS:]) >= max(powers[:RING_DELAY_TICKS]) or (
            true_peak(pcm[onset:]) >= true_peak(pcm[:onset])):
        raise ValueError(f'{name}: ring begins before the loudest slam has passed')

    for window in (RATE // 4, RATE // 2):
        previous_peak = previous_power = math.inf
        for start in range(0, len(pcm), window):
            frame = pcm[start:start+window]
            peak = max(map(abs, frame))
            power = sum(x*x for x in frame) / len(frame)
            if peak >= previous_peak or power >= previous_power:
                raise ValueError(f'{name}: renewed attack at {start/RATE:.2f} s ({window/RATE:.2f} s window)')
            previous_peak, previous_power = peak, power


def check_mix(masters):
    # ImpactFeedback bounds total positional voices before spatialization. Test the loudest
    # possible single dry blast at each distance, even if other voices would turn it down.
    windows = ((0, .05), (.05, .25), (.25, 1), (1, 3))
    ring = masters['tinnitus']
    signal = ring_band_energy(ring, windows)
    print('Decoded mix, full effect / 3.5–4.4 kHz SNR at 0–0.05, 0.05–0.25, 0.25–1, 1–3 s after ring onset')
    for name, radius in (('fission', 110), ('fusion', 155)):
        onset = RING_DELAY_TICKS * (RATE // 20)
        for distance in (0., 16., radius / 2, float(radius)):
            fraction = distance / radius
            wet = .86 - .20*fraction**2*(3-2*fraction)
            dry = 1 - distance/384
            blast = masters[name]
            mask = array('f', (x*dry for x in blast[:onset]))
            mask.extend(x*dry*(.72/.88) for x in blast[onset:])
            precursor = array('f')
            if name == 'fusion':
                # Plasma starts at the flash. Only its remaining samples mask the arriving wave.
                offset = math.ceil(distance/17.15)*(RATE//20)
                plasma = masters['fusion_plasma']
                precursor = array('f', (x*(1-distance/384) for x in plasma[:offset]))
                precursor.extend([0.] * (offset - len(precursor)))
                for i, x in enumerate(plasma[offset:]):
                    mask[i] += x*(1-distance/384)
            noise = ring_band_energy(mask[onset:], windows)
            snr = [10*math.log10(s*wet**2/n) for s, n in zip(signal, noise)]
            for i, x in enumerate(ring):
                mask[onset+i] += x*wet
            peak = 20*math.log10(true_peak(precursor + mask))
            print(f'{name:8s} {distance:5.1f} blocks  ' + '  '.join(f'{v:+5.1f}' for v in snr)
                  + f' dB  sum {peak:.2f} dBTP', flush=True)
            if min(snr) < 6 or peak > -1.0:
                raise ValueError(f'{name} at {distance} blocks: ring masked or mix headroom exhausted')
    # The same bound also covers coherent coincident barrages and arbitrary offsets between hits.
    bound = .72 + .86*true_peak(ring)
    print(f'Overlapping impact voices + one ring: peak bound {20*math.log10(bound):.2f} dBTP')
    if bound > 10**(-1.0/20):
        raise ValueError('Insufficient barrage headroom')


def export(stage,name,pcm,db,limits=None):
    compression = {'heavy': 2.1, 'super_heavy': 2.55}.get(name)
    if compression:
        # Warm bus saturation keeps chest-thumping low-end dense while letting high-end crackle cut through.
        drive = compression/max(map(abs,pcm))
        pcm = array('f',(math.tanh(drive*v) for v in pcm))
    nuclear = name in ('fission', 'fusion')
    if nuclear:
        front, release, drive = (.14, 4., .96) if name == 'fission' else (.18, 4.5, 1.)
        pcm = master_thunder(pcm, front, release, drive)
    reference_peak = true_peak(pcm) if nuclear else max(map(abs, pcm))
    gain = 10**(db/20) / reference_peak
    for i in range(len(pcm)):
        fade = min(1., i/(.0015*RATE), (len(pcm)-1-i)/(.15*RATE))
        pcm[i] *= gain*fade
    path = stage / f'impact_{name}.ogg'
    write(path,pcm,RATE)
    decoded = read_master(path)
    peak = 20*math.log10(true_peak(decoded))
    if (len(decoded)!=len(pcm) or peak > -1.2 or (name=='fusion_plasma' and peak > -9)
            or (name=='tinnitus' and not -15<=peak<=-14)):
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
    return decoded, energy[-2:]


if __name__ == '__main__':
    ASSETS.mkdir(exist_ok=True, parents=True)
    with tempfile.TemporaryDirectory() as tmp:
        stage = Path(tmp)
        print('Decoded mono masters / <80, 80–250, 250–1k, 1–4k, >4k Hz',flush=True)
        print('LUFS for the plasma cue includes silence to complete one 400 ms block.')
        masters = {}
        previous_highs = (0., 0.)
        for name,shape,seconds,seed,shares,peak,limits in (
                ('heavy',heavy,3.60,380,(46,32,12.0,9.0,1.0),-2.0,((4.5,8.5),(0.4,1.8))),
                ('super_heavy',super_heavy,7.10,500,(38,26,14.0,19.0,3.0),-2.5,((9.5,14.5),(2.0,4.5))),
                ('fission',thunder_envelope,15.0,1947,(43,31,12,48,7),-1.82,((14.6,21.9),(4.6,8.0))),
                ('fusion',thunder_envelope,20.0,32749,(42,29,11,64,10),-1.70,((22.0,29.5),(8.1,13.5)))):
            pcm = impact(seconds, shape, seed, shares, turbulence=name not in ('fission', 'fusion'))
            masters[name], highs = export(stage,name,pcm,peak,limits)
            if any(current <= previous for current, previous in zip(highs, previous_highs)):
                raise ValueError(f'{name}: total high-band energy must increase in both bands')
            previous_highs = highs
        masters['fusion_plasma'], _ = export(stage,'fusion_plasma',array('f',plasma()),-11)
        masters['tinnitus'], _ = export(stage,'tinnitus',array('f',tinnitus()),-14.3)
        check_mix(masters)
        for path in stage.glob('*.ogg'):
            target = ASSETS / path.name
            data = path.read_bytes()
            if not target.exists() or target.read_bytes() != data:
                target.write_bytes(data)
