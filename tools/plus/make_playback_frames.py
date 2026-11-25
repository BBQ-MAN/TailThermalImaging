#!/usr/bin/env python3
# Copyright (C) 2026 Damirusnik
# Copyright (C) 2026 BBQ-MAN (Kelvinscope+ changes)
# SPDX-License-Identifier: GPL-3.0-or-later
"""
Writes the synthetic scene the debug build plays back in place of a camera.

A kitchen wall seen through an 80x60 sensor: a cold window on the left, a hot cup
of tea with a little steam wobble, a warm pipe along the bottom and a metal tray
whose low emissivity makes it read cold. Temperatures go to counts through the
same equation as Planck.celsiusToRaw (this fork's unit constants, Planck.THIS_UNIT, emissivity
0.95), so the app reads the scene back as the temperatures set down here.

    python3 tools/plus/make_playback_frames.py [outdir] [frames]

Output is RawCounts' own 16-bit PGM with the key=value header, so the files also
open through the app's "open a snapshot" path. Fixed seed: reruns are identical.
"""
import math
import os
import random
import sys

R1, B, F, O, R2 = 17652.650391, 1435.0, 1.0, -2658.0, 0.0125  # Planck.THIS_UNIT
EMISSIVITY, REFLECTED_K = 0.95, 295.15
WINDOW_T, WINDOW_K, AIR_T, AIR_K = 0.80, 298.15, 0.9957, 293.15
USB_SCALE = 4
W, H = 80, 60


def black_body(kelvin):
    return R1 / (R2 * (math.exp(B / kelvin) - F)) - O


PATH_GAIN = EMISSIVITY * AIR_T * WINDOW_T * AIR_T
STRAY = (
    (1 - EMISSIVITY) / EMISSIVITY * black_body(REFLECTED_K)
    + (1 - AIR_T) / (EMISSIVITY * AIR_T) * black_body(AIR_K)
    + (1 - WINDOW_T) / (EMISSIVITY * AIR_T * WINDOW_T) * black_body(WINDOW_K)
    + (1 - AIR_T) / (EMISSIVITY * AIR_T * WINDOW_T * AIR_T) * black_body(AIR_K)
)


def celsius_to_raw(c):
    ratio = math.exp(B / (c + 273.15))
    object_raw = R1 / (R2 * (ratio - F)) - O
    return int(round((object_raw + STRAY) * PATH_GAIN / USB_SCALE))


def scene(t, rng):
    """Degrees Celsius per pixel at time step t."""
    img = [[21.0 + 0.4 * math.sin(x / 9.0) + 0.3 * math.cos(y / 7.0) for x in range(W)] for y in range(H)]
    for y in range(4, 34):                      # window: cold, with a warm frame
        for x in range(4, 26):
            edge = x in (4, 25) or y in (4, 33) or x == 15
            img[y][x] = 17.5 if edge else 7.5 + 0.02 * (y - 4)
    for y in range(50, 56):                     # pipe: warm along the bottom
        for x in range(0, W):
            img[y][x] = 41.0 - 0.05 * x
    for y in range(40, 49):                     # tray: shiny, reads colder than it is
        for x in range(8, 30):
            img[y][x] = 15.5
    cx, cy = 56.0 + 0.6 * math.sin(t / 3.0), 33.0   # cup, 9 px wide, hot tea
    for y in range(24, 46):
        for x in range(46, 68):
            dx, dy = x - cx, y - cy
            if abs(dx) < 8 and abs(dy) < 10:
                body = 52.0 - 2.5 * (abs(dy) / 10)
                img[y][x] = 79.0 - 0.3 * (y - 24) if y < 28 else body
    for k in range(5):                          # steam
        sx = int(cx + 2 * math.sin(t / 2.0 + k)) - 1
        sy = 22 - 3 * k
        for dx in range(3):
            if 0 <= sy < H and 0 <= sx + dx < W:
                img[sy][sx + dx] = max(img[sy][sx + dx], 33.0 - 3.0 * k)
    return [[v + rng.gauss(0, 0.12) for v in row] for row in img]


def encode(counts):
    meta = {
        "kelvinscope_counts": "1", "r1": R1, "b": B, "f": F, "o": O, "r2": R2,
        "emissivity": EMISSIVITY, "reflected_k": REFLECTED_K,
        "window_transmission": WINDOW_T, "window_k": WINDOW_K,
        "air_k": AIR_K, "air_transmission": AIR_T,
        "correction_gain": 1.0, "correction_offset": 0.0, "usb_scale": USB_SCALE,
        "rotation": 0, "mirrored": "false",
    }
    head = "P5\n" + "".join(f"# {k}={v}\n" for k, v in meta.items()) + f"{W} {H}\n65535\n"
    body = b"".join(c.to_bytes(2, "big") for c in counts)
    return head.encode() + body


def main():
    out = sys.argv[1] if len(sys.argv) > 1 else "app/src/debug/assets/playback"
    n = int(sys.argv[2]) if len(sys.argv) > 2 else 12
    os.makedirs(out, exist_ok=True)
    rng = random.Random(20261126)
    for i in range(n):
        celsius = scene(i, rng)
        counts = [celsius_to_raw(v) for row in celsius for v in row]
        with open(os.path.join(out, f"frame_{i:02d}.pgm"), "wb") as f:
            f.write(encode(counts))
    print(f"{n} frames in {out}")


if __name__ == "__main__":
    main()
