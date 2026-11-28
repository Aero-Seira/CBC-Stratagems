#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
"""Original procedural foley for the wrist pad, beacon and field radio."""
from array import array
import math
from pathlib import Path
import random

from impact_vorbis import write

SOUNDS = Path(__file__).resolve().parents[1] / "src/main/resources/assets/cbc_stratagems/sounds"
RATE = 48000


def ramp(t, duration):
    """Raised-cosine edge, reaching unity at duration."""
    return 0.5 - 0.5 * math.cos(math.pi * min(1, max(0, t / duration)))


class Foley:
    def __init__(self, seed):
        self.random = random.Random(seed)
        self.samples = array("f")

    def layer(self, onset, duration):
        start = round(onset * RATE)
        count = round(duration * RATE)
        if len(self.samples) < start + count:
            self.samples.extend(array("f", [0]) * (start + count - len(self.samples)))
        return start, count

    def noise(self, onset, duration, hz, q, gain, attack, release, flutter=0):
        """Band-pass white noise. Optional periodic gating models a vibrating contact."""
        start, count = self.layer(onset, duration)
        omega = math.tau * hz / RATE
        alpha = math.sin(omega) / (2 * q)
        b = alpha / (1 + alpha)
        a1 = 2 * math.cos(omega) / (1 + alpha)
        a2 = (1 - alpha) / (1 + alpha)
        x1 = x2 = y1 = y2 = 0.0
        for i in range(count):
            t = i / RATE
            x = self.random.uniform(-1, 1)
            y = b * (x - x2) + a1 * y1 - a2 * y2
            x2, x1, y2, y1 = x1, x, y1, y
            env = ramp(t, attack) * ramp((count - 1 - i) / RATE, release)
            if flutter:
                env *= 0.16 + 0.84 * (0.5 + 0.5 * math.cos(math.tau * flutter * t)) ** 3
            self.samples[start + i] += gain * env * y

    def metal(self, onset, gain, modes):
        """Impulse response of a struck body. Each mode has Hz, decay time and coupling."""
        for hz, decay, coupling in modes:
            start, count = self.layer(onset, 6 * decay)
            for i in range(count):
                t = i / RATE
                env = ramp(t, 0.00045) * math.exp(-t / decay) * ramp((count - 1 - i) / RATE, 0.002)
                self.samples[start + i] += gain * coupling * env * math.sin(math.tau * hz * t)

    def click(self, onset, gain, hz):
        # Initial hard contact followed by a smaller spring rebound against the housing.
        self.noise(onset, 0.007, hz, 0.8, gain, 0.0003, 0.006)
        self.noise(onset + 0.004, 0.006, hz * 0.64, 1.1, gain * 0.32, 0.0004, 0.005)
        self.metal(onset, gain, [(hz * 0.14, 0.0038, 0.38), (hz * 0.53, 0.0018, 0.14)])

    def master(self, peak_db):
        scale = 10 ** (peak_db / 20) / max(map(abs, self.samples))
        return array("f", (s * scale for s in self.samples))


def ui_open(f):
    f.click(0, 0.65, 2600)                          # hinge breaks free
    f.noise(0.006, 0.034, 1040, 0.8, 0.25, 0.004, 0.022)
    f.click(0.035, 1.0, 3300)                      # catches its stop
    f.noise(0.042, 0.054, 1850, 1.3, 0.19, 0.004, 0.027)


def ui_close(f):
    f.noise(0, 0.017, 690, 0.7, 0.24, 0.008, 0.006)
    f.click(0.013, 1.0, 1920)
    f.metal(0.014, 0.47, [(216, 0.0078, 1.0), (563, 0.0037, 0.24)])


def input_key(f):
    f.click(0, 1.0, 3700)
    f.metal(0.001, 0.22, [(797, 0.0065, 0.60), (1871, 0.0031, 0.19)])
    f.noise(0.009, 0.008, 1320, 0.8, 0.22, 0.0005, 0.007)


def input_failed(f):
    for onset, gain in [(0, 1.0), (0.073, 0.78)]:
        f.metal(onset, gain, [(127, 0.011, 0.75), (319, 0.006, 0.36)])
        f.noise(onset, 0.055, 470, 0.9, 1.4 * gain, 0.002, 0.020, flutter=83)


def input_complete(f):
    # Two detents briefly excite the chassis; a final, higher-frequency pin seats in the orb.
    f.click(0, 0.82, 2800)
    f.metal(0, 0.64, [(496, 0.010, 0.63), (1147, 0.006, 0.29), (2059, 0.003, 0.15)])
    f.click(0.061, 0.96, 2400)
    f.metal(0.062, 0.78, [(657, 0.014, 0.68), (1529, 0.007, 0.25), (2311, 0.004, 0.11)])
    f.click(0.092, 0.43, 4150)


def beacon_throw(f):
    f.noise(0, 0.136, 560, 0.66, 1.65, 0.051, 0.076)      # broad rush of displaced air
    f.noise(0.023, 0.116, 1820, 0.85, 0.61, 0.046, 0.058)
    f.click(0.048, 1.0, 4230)
    f.metal(0.049, 0.32, [(2186, 0.004, 0.66), (3649, 0.0024, 0.31)])


def beacon_land(f):
    shell = [(143, 0.022, 0.86), (368, 0.030, 0.53), (877, 0.017, 0.39),
             (1687, 0.012, 0.26), (3379, 0.006, 0.20)]
    for onset, gain in [(0, 1.0), (0.094, 0.31)]:
        f.metal(onset, gain, shell)
        f.noise(onset, 0.024, 2570, 0.72, gain, 0.0004, 0.022)
    f.noise(0.128, 0.028, 3280, 1.1, 0.40, 0.001, 0.023)   # beam contactor
    f.noise(0.132, 0.171, 298, 2.3, 0.88, 0.012, 0.064, flutter=108)
    f.metal(0.137, 0.15, [(172, 0.030, 0.8), (351, 0.023, 0.29)])


def strike_denied(f):
    f.click(0, 0.54, 1470)
    f.noise(0.009, 0.162, 760, 1.0, 1.8, 0.006, 0.014, flutter=68)
    f.noise(0.012, 0.148, 1440, 1.4, 0.64, 0.006, 0.010, flutter=68)
    f.noise(0.157, 0.020, 2460, 0.96, 0.72, 0.002, 0.004)
    f.click(0.177, 0.31, 1810)


def strike_start(f):
    f.click(0, 0.79, 1490)
    f.noise(0.012, 0.115, 1350, 1.4, 0.38, 0.009, 0.048)
    f.noise(0.052, 0.125, 740, 1.1, 0.51, 0.031, 0.068)
    f.metal(0.083, 0.84, [(59, 0.048, 0.84), (96, 0.031, 0.39), (157, 0.019, 0.24)])
    f.noise(0.084, 0.219, 155, 0.81, 1.7, 0.006, 0.168)
    f.noise(0.092, 0.153, 394, 0.85, 0.63, 0.005, 0.123)


if __name__ == "__main__":
    # Quieter peaks for repeated keys and latches. Reserve additional weight for spatial cues.
    for name, score, peak_db in [
        ("ui_open", ui_open, -8.0), ("ui_close", ui_close, -10.0), ("input", input_key, -10.5),
        ("input_failed", input_failed, -8.0), ("input_complete", input_complete, -6.5),
        ("beacon_throw", beacon_throw, -6.0), ("beacon_land", beacon_land, -4.5),
        ("strike_denied", strike_denied, -7.5), ("strike_start", strike_start, -5.5),
    ]:
        cue = Foley(name)
        score(cue)
        write(SOUNDS / f"{name}.ogg", cue.master(peak_db), RATE)
