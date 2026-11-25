#!/usr/bin/env python3
# Copyright (C) 2026 Damirusnik
# Copyright (C) 2026 BBQ-MAN (Kelvinscope+ changes)
# SPDX-License-Identifier: GPL-3.0-or-later
"""
Checks a radiometric JPEG written by Kelvinscope+ with tools other than the app.

It asks exiftool for the Planck constants, the environment and the raw thermal
image, undoes the byte swap of the FLIR convention, and works the temperatures out
with Thermimage's raw2temp equation - none of it shares code with the app. The
minimum and maximum it prints should match what the app showed for the snapshot.

    python3 tools/plus/verify_rjpeg.py file.jpg

Needs exiftool on the PATH and Pillow.
"""
import io
import json
import math
import subprocess
import sys

TAGS = ["PlanckR1", "PlanckB", "PlanckF", "PlanckO", "PlanckR2", "Emissivity",
        "ReflectedApparentTemperature", "AtmosphericTemperature", "IRWindowTemperature",
        "IRWindowTransmission", "RelativeHumidity", "ObjectDistance",
        "AtmosphericTransAlpha1", "AtmosphericTransAlpha2",
        "AtmosphericTransBeta1", "AtmosphericTransBeta2", "AtmosphericTransX"]


def main(path):
    from PIL import Image
    t = json.loads(subprocess.check_output(["exiftool", "-j", "-n"] + ["-" + x for x in TAGS] + [path]))[0]
    g = lambda k: float(t[k])  # some come back as strings
    png = subprocess.check_output(["exiftool", "-b", "-RawThermalImage", path])
    samples = list(Image.open(io.BytesIO(png)).getdata())
    counts = [((v & 0xFF) << 8) | (v >> 8) for v in samples]  # FLIR's PNGs have their bytes swapped

    r1, b, f, o, r2 = g("PlanckR1"), g("PlanckB"), g("PlanckF"), g("PlanckO"), g("PlanckR2")
    e = g("Emissivity")
    refl, window = g("ReflectedApparentTemperature") + 273.15, g("IRWindowTemperature") + 273.15
    air, wtau = g("AtmosphericTemperature"), g("IRWindowTransmission")
    rh, dist = g("RelativeHumidity"), g("ObjectDistance")
    a1, a2, b1, b2, x = (g(k) for k in ("AtmosphericTransAlpha1", "AtmosphericTransAlpha2",
                                         "AtmosphericTransBeta1", "AtmosphericTransBeta2", "AtmosphericTransX"))
    h2o = rh * math.exp(1.5587 + 0.06939 * air - 0.00027816 * air ** 2 + 0.00000068455 * air ** 3)
    tau = (x * math.exp(-math.sqrt(dist / 2) * (a1 + b1 * math.sqrt(h2o)))
           + (1 - x) * math.exp(-math.sqrt(dist / 2) * (a2 + b2 * math.sqrt(h2o))))
    bb = lambda k: r1 / (r2 * (math.exp(b / k) - f)) - o
    r_refl, r_air, r_win = bb(refl), bb(air + 273.15), bb(window)

    def temp(raw):
        obj = (raw / e / tau / wtau / tau - (1 - tau) / e / tau * r_air
               - (1 - tau) / e / tau / wtau / tau * r_air - (1 - wtau) / e / tau / wtau * r_win
               - (1 - e) / e * r_refl)
        return b / math.log(r1 / (r2 * (obj + o)) + f) - 273.15

    print(f"{path}: {len(counts)} pixels, tau {tau:.4f}")
    print(f"  min {temp(min(counts)):.2f} C   max {temp(max(counts)):.2f} C")


if __name__ == "__main__":
    for p in sys.argv[1:]:
        main(p)
