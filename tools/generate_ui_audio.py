#!/usr/bin/env python3
# SPDX-License-Identifier: MIT
"""Original procedural foley for the wrist pad, beacon and field radio."""
from pathlib import Path

from audio_foley import Foley, RATE
from impact_vorbis import write

SOUNDS = Path(__file__).resolve().parents[1] / "src/main/resources/assets/cbc_stratagems/sounds"


def ui_open(f):
    f.sweep(0.008, 0.069, 760, 940, .35, .003, .032)
    f.sweep(0.058, 0.085, 1420, 1570, .29, .004, .040)
    f.click(0, 0.65, 2600)                          # hinge breaks free
    f.noise(0.006, 0.034, 1040, 0.8, 0.25, 0.004, 0.022)
    f.click(0.035, 1.0, 3300)                      # catches its stop
    f.noise(0.042, 0.054, 1850, 1.3, 0.19, 0.004, 0.027)


def ui_close(f):
    f.sweep(0, .084, 1070, 385, .50, .002, .046)
    f.noise(0, 0.017, 690, 0.7, 0.24, 0.008, 0.006)
    f.click(0.013, 1.0, 1920)
    f.metal(0.014, 0.47, [(216, 0.0078, 1.0), (563, 0.0037, 0.24)])


def input_key(f):
    f.sweep(.001, .048, 1280, 1190, .59, .001, .033, square=.75)
    f.click(0, 1.0, 3700)
    f.metal(0.001, 0.22, [(797, 0.0065, 0.60), (1871, 0.0031, 0.19)])
    f.noise(0.009, 0.008, 1320, 0.8, 0.22, 0.0005, 0.007)


def input_failed(f):
    for onset, gain in [(0, 1.0), (0.073, 0.78)]:
        f.sweep(onset, .062, 158, 127, .48 * gain, .003, .016, square=1)
        f.metal(onset, gain, [(127, 0.011, 0.75), (319, 0.006, 0.36)])
        f.noise(onset, 0.055, 470, 0.9, 1.4 * gain, 0.002, 0.020, flutter=83)


def input_complete(f):
    for onset, hz, length in [(0, 700, .075), (.081, 890, .078), (.165, 1190, .14)]:
        f.click(onset, .45, 2800)
        f.sweep(onset, length, hz, hz * 1.018, .62, .003, length * .58, square=.35)


def beacon_throw(f):
    f.sweep(0, .115, 310, 1120, .21, .027, .042, square=.8)
    f.noise(0, 0.136, 560, 0.66, 1.65, 0.051, 0.076)      # broad rush of displaced air
    f.noise(0.023, 0.116, 1820, 0.85, 0.61, 0.046, 0.058)
    f.click(0.048, 1.0, 4230)
    f.metal(0.049, 0.32, [(2186, 0.004, 0.66), (3649, 0.0024, 0.31)])


def beacon_land(f):
    f.sweep(.158, .106, 1240, 1390, .35, .004, .05)
    shell = [(143, 0.022, 0.86), (368, 0.030, 0.53), (877, 0.017, 0.39),
             (1687, 0.012, 0.26), (3379, 0.006, 0.20)]
    for onset, gain in [(0, 1.0), (0.094, 0.31)]:
        f.metal(onset, gain, shell)
        f.noise(onset, 0.024, 2570, 0.72, gain, 0.0004, 0.022)
    f.noise(0.128, 0.028, 3280, 1.1, 0.40, 0.001, 0.023)   # beam contactor
    f.noise(0.132, 0.171, 298, 2.3, 0.88, 0.012, 0.064, flutter=108)
    f.metal(0.137, 0.15, [(172, 0.030, 0.8), (351, 0.023, 0.29)])


def strike_denied(f):
    for onset in (.014, .104, .194):
        f.sweep(onset, .055, 545, 503, .60, .003, .016, square=.9)
    f.click(0, 0.54, 1470)
    f.noise(0.009, 0.162, 760, 1.0, 1.8, 0.006, 0.014, flutter=68)
    f.noise(0.012, 0.148, 1440, 1.4, 0.64, 0.006, 0.010, flutter=68)
    f.noise(0.157, 0.020, 2460, 0.96, 0.72, 0.002, 0.004)
    f.click(0.177, 0.31, 1810)


def strike_start(f):
    f.sweep(.012, .097, 925, 993, .52, .004, .029)
    f.click(0, 0.79, 1490)
    f.noise(0.012, 0.115, 1350, 1.4, 0.38, 0.009, 0.048)
    f.noise(0.052, 0.125, 740, 1.1, 0.51, 0.031, 0.068)
    f.metal(0.083, 0.84, [(59, 0.048, 0.84), (96, 0.031, 0.39), (157, 0.019, 0.24)])
    f.noise(0.084, 0.219, 155, 0.81, 1.7, 0.006, 0.168)
    f.noise(0.092, 0.153, 394, 0.85, 0.63, 0.005, 0.123)


def railcannon_lock(f):
    f.sweep(0, .045, 2400, 3210, .58, .002, .009)
    f.sweep(.066, .070, 2630, 3310, .53, .002, .019)
    f.sweep(.073, .16, 215, 193, .18, .009, .090, square=.55)


def railcannon_charge(f):
    f.sweep(0, 1.8, 105, 1720, .60, .90, .012, square=.65)
    f.sweep(.08, 1.72, 230, 3470, .24, .98, .014)
    f.noise(.5, 1.30, 2650, .9, .31, .85, .016, flutter=73)


if __name__ == "__main__":
    # Quieter peaks for repeated keys and latches. Reserve additional weight for spatial cues.
    SOUNDS.mkdir(parents=True, exist_ok=True)
    for name, score, peak_db in [
        ("ui_open", ui_open, -8.0), ("ui_close", ui_close, -10.0), ("input", input_key, -10.5),
        ("input_failed", input_failed, -8.0), ("input_complete", input_complete, -6.5),
        ("beacon_throw", beacon_throw, -6.0), ("beacon_land", beacon_land, -4.5),
        ("railcannon_lock", railcannon_lock, -6.5), ("railcannon_charge", railcannon_charge, -5),
        ("strike_denied", strike_denied, -7.5), ("strike_start", strike_start, -5.5),
    ]:
        cue = Foley(name)
        score(cue)
        write(SOUNDS / f"{name}.ogg", cue.master(peak_db), RATE)
