# Copyright (C) 2026 Damirusnik
# Copyright (C) 2026 BBQ-MAN (Kelvinscope+ changes)
# SPDX-License-Identifier: GPL-3.0-or-later
"""Offline tests for flir_mac.py: the decoding, the PGM and the conversion, with frames built byte for byte."""
import os
import struct
import sys
import unittest

import numpy as np

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import flir_mac as m  # noqa: E402


def synthetic_frame(width=80, height=60, status=b'{"shutterState":"OK"}', jpeg=b"\xff\xd8JPEG\xff\xd9",
                    pixel=lambda x, y: 3000 + x + 7 * y):
    """A frame as the dongle sends it: header words, VoSPI packets with noise in their headers, JPEG, status."""
    per_row = (width + 79) // 80
    packets = per_row * height + 3  # image rows, then three telemetry packets
    thermal = bytearray(packets * m.PACKET)
    for n in range(packets):
        at = n * m.PACKET
        struct.pack_into("<HH", thermal, at, n, 0xA5A5 ^ n)
        row, p = divmod(n, per_row)
        for i in range(80):
            x = p * 80 + i
            value = pixel(x, row) if (x < width and row < height) else 0xA5A5
            struct.pack_into("<H", thermal, at + 4 + 2 * i, value)
    size = 28 + len(thermal) + len(jpeg) + len(status)
    head = m.MAGIC + struct.pack("<IIII", size, len(thermal), len(jpeg), len(status)) + b"\0" * 8
    return head + bytes(thermal) + jpeg + status


class DecodeTest(unittest.TestCase):
    def test_pixels_come_back_and_header_noise_does_not(self):
        f = synthetic_frame()
        payload, jpeg, status = m.parse_frame(f)
        counts = m.deinterleave(payload, 80, 60)
        self.assertEqual(counts.shape, (60, 80))
        self.assertEqual(int(counts[0, 0]), 3000)
        self.assertEqual(int(counts[59, 79]), 3000 + 79 + 7 * 59)  # the last pixel: no stray 4-byte skip
        self.assertEqual(jpeg, b"\xff\xd8JPEG\xff\xd9")
        self.assertIn("shutterState", status)

    def test_geometry_follows_from_the_payload_size(self):
        payload, _, _ = m.parse_frame(synthetic_frame())
        self.assertEqual(m.geometry_for(len(payload)), (80, 60))
        payload, _, _ = m.parse_frame(synthetic_frame(160, 120))
        self.assertEqual(m.geometry_for(len(payload)), (160, 120))
        counts = m.deinterleave(payload, 160, 120)
        self.assertEqual(int(counts[5, 100]), 3000 + 100 + 35)

    def test_a_short_payload_is_refused(self):
        with self.assertRaises(ValueError):
            m.deinterleave(b"\0" * 100, 80, 60)

    def test_frames_are_split_off_a_byte_stream_in_pieces(self):
        a, b = synthetic_frame(), synthetic_frame(pixel=lambda x, y: 4000)
        stream = b"junk" + a + b
        buf = bytearray()
        got = []
        for i in range(0, len(stream), 5000):
            buf += stream[i:i + 5000]
            got += m.split_frames(buf)
        self.assertEqual(got, [a, b])

    def test_shutter_frames_and_non_pictures_are_recognised(self):
        self.assertTrue(m.is_ffc('{"shutterState": "FFC"}'))
        self.assertFalse(m.is_ffc('{"shutterState": "OK"}'))
        self.assertTrue(m.plausible(np.full((60, 80), 4000, np.uint16)))
        self.assertFalse(m.plausible(np.full((60, 80), 65000, np.uint16)))


class TelemetryTest(unittest.TestCase):
    def test_sled_information_is_found_among_other_messages_and_binary_headers(self):
        blob = ("\xcc\x01\x00\x00\x01{\"type\":\"batteryVoltageUpdate\",\"data\":{\"voltage\":4.0}}\x00"
                "\xcc\x01\x00\x00\x01\x04\x02{\"type\":\"sledInformation\",\"data\":{\"thermalWidth\":\"80\","
                "\"thermalHeight\":\"60\",\"bigEndianThermal\":\"0\"}}\x00")
        info = m.sled_information(blob)
        self.assertEqual((info["thermalWidth"], info["thermalHeight"]), ("80", "60"))
        self.assertEqual(m.sled_information("garbage { not json"), {})
        self.assertEqual(m.sled_information('{"type":"batteryVoltageUpdate","data":{}}'), {})


class ConversionTest(unittest.TestCase):
    def test_a_temperature_survives_the_trip_through_counts(self):
        c = m.Conversion()
        for celsius in (-10.0, 20.0, 79.0):
            kelvin = celsius + 273.15
            # the inverse, by hand: the object's radiance through the path, as Planck.celsiusToRaw does
            raw = (c.black_body(kelvin) + c.stray) * c.gain / 4.0
            self.assertAlmostEqual(c.celsius(raw), celsius, places=6)

    def test_the_playback_scene_reads_as_set_down(self):
        # tools/plus/make_playback_frames.py wrote the cup's rim at 79 C with the same constants.
        c = m.Conversion()
        raw = (c.black_body(79 + 273.15) + c.stray) * c.gain / 4.0
        self.assertAlmostEqual(c.celsius(round(raw)), 79.0, delta=0.1)


class OutputTest(unittest.TestCase):
    def test_the_pgm_is_the_apps_format(self):
        counts = np.arange(12, dtype=np.uint16).reshape(3, 4) + 3000
        data = m.pgm(counts, m.Conversion())
        self.assertTrue(data.startswith(b"P5\n# kelvinscope_counts=1\n# r1=17652.650391\n"))
        head, body = data.rsplit(b"\n65535\n", 1)
        self.assertTrue(head.endswith(b"\n4 3"))
        self.assertEqual(np.frombuffer(body, ">u2").tolist(), counts.flatten().tolist())

    def test_the_png_for_the_browser_is_a_png(self):
        png = m.colour_picture(np.arange(4800, dtype=np.uint16).reshape(60, 80), scale=2)
        self.assertTrue(png.startswith(b"\x89PNG\r\n\x1a\n"))
        w, h = struct.unpack(">II", png[16:24])
        self.assertEqual((w, h), (160, 120))
        self.assertTrue(png.endswith(b"IEND\xaeB`\x82"))


if __name__ == "__main__":
    unittest.main()
