# SPDX-License-Identifier: MIT
"""Deterministic mono oscillator, filtered noise and resonant metal layers."""
from array import array
import math
import random

RATE = 44100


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

    def sweep(self, onset, duration, start_hz, end_hz, gain, attack, release, square=0):
        """Exponential oscillator glide with an optional odd-harmonic keypad timbre."""
        start, count = self.layer(onset, duration)
        phase = 0.0
        step = math.tau * start_hz / RATE
        ratio = (end_hz / start_hz) ** (1 / count)
        for i in range(count):
            edge = ramp(i / RATE, attack) * ramp((count - 1 - i) / RATE, release)
            value = math.sin(phase) + square * (math.sin(3 * phase) / 3 + math.sin(5 * phase) / 5)
            self.samples[start + i] += gain * edge * value
            phase += step
            step *= ratio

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
