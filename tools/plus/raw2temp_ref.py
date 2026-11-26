#!/usr/bin/env python3
# Copyright (C) 2026 Damirusnik
# Copyright (C) 2026 BBQ-MAN (Kelvinscope+ changes)
# SPDX-License-Identifier: GPL-3.0-or-later
"""
Independent raw2temp (Thermimage / exiftool form) for checking AirCoefficients and Planck.

Prints, for distances 1, 5 and 20 m and humidities 30 and 80 %, the air transmission and
the temperature of a pixel of 13000 counts (JPEG scale; 3250 on the USB stream) with this
fork's unit constants, emissivity 0.95, reflected 22 C, window 25 C at 0.8, air 20 C.
The numbers are pasted into app/src/test/.../ConditionsTest.kt; share no code with the app.

    python3 tools/plus/raw2temp_ref.py
"""
import math

R1, B, F, O, R2 = 17652.650391, 1435.0, 1.0, -2658.0, 0.0125
A1, A2, B1, B2, X = 0.006569, 0.01262, -0.002276, -0.006677, 1.9


def tau(d, rh, air_c):
    h2o = rh * math.exp(1.5587 + 0.06939 * air_c - 0.00027816 * air_c ** 2 + 0.00000068455 * air_c ** 3)
    r = math.sqrt(d / 2)
    return X * math.exp(-r * (A1 + B1 * math.sqrt(h2o))) + (1 - X) * math.exp(-r * (A2 + B2 * math.sqrt(h2o)))


def temp(raw, d, rh, air_c=20.0, e=0.95, refl_c=22.0, win_c=25.0, win_t=0.8):
    t = tau(d, rh, air_c)
    bb = lambda k: R1 / (R2 * (math.exp(B / k) - F)) - O
    r_air, r_refl, r_win = bb(air_c + 273.15), bb(refl_c + 273.15), bb(win_c + 273.15)
    obj = (raw / e / t / win_t / t - (1 - t) / e / t * r_air - (1 - t) / e / t / win_t / t * r_air
           - (1 - win_t) / e / t / win_t * r_win - (1 - e) / e * r_refl)
    return B / math.log(R1 / (R2 * (obj + O)) + F) - 273.15


if __name__ == "__main__":
    for d in (1, 5, 20):
        for rh in (0.3, 0.8):
            print("d=%-2d rh=%.1f  tau=%.6f  T(13000)=%.4f  T(16000)=%.4f" % (d, rh, tau(d, rh, 20), temp(13000, d, rh), temp(16000, d, rh)))
    print("default 1 m 0.5 20 C: tau=%.6f" % tau(1, 0.5, 20))
