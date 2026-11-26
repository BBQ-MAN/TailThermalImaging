#!/usr/bin/env python3
# Copyright (C) 2026 Damirusnik
# Copyright (C) 2026 BBQ-MAN (Kelvinscope+ changes)
# SPDX-License-Identifier: GPL-3.0-or-later
#
# The USB protocol is the one in app/.../FlirProtocol.kt and FlirOneCamera.kt, derived
# from fnoop/flirone-v4l2 and Miso98/hw-flir-one-gen3 (GPL-2.0-or-later); see NOTICE.
"""
FLIR ONE (gen 3, 09cb:1996) on a Mac: record frames, or watch them live in a browser.

    python3 tools/mac/flir_mac.py record OUTDIR [--frames 30]
    python3 tools/mac/flir_mac.py view [--port 8765]
    python3 tools/mac/flir_mac.py selftest

`record` writes one 16-bit PGM per frame in the format the Android app saves
(RawCounts), so Kelvinscope+ can open them, and the visible-light JPEGs. `view`
serves a page on 127.0.0.1 only: the picture as a stream and the readings.

Why the helper: the camera takes "SET_INTERFACE value=1 index=2" as the command to
start the video stream. macOS's libusb answers that request by really switching
interface 2 to its second alternate setting - which has no endpoints - and 0x85 is
gone. tools/mac/flir_ctl (build it with build.sh) puts the same bytes on the wire
through IOKit's interface control pipe, which leaves the kernel's view alone; libusb
is used only to read. The two cannot hold the device at once, so each side lets go
before the other starts.

Needs: libusb (brew install libusb), pyusb, numpy; Xcode command line tools to build
the helper. No Pillow.
"""
import argparse
import json
import math
import os
import struct
import subprocess
import sys
import time
import zlib

HERE = os.path.dirname(os.path.abspath(__file__))
DEBUG = False


def dbg(*args):
    """Step-by-step trace on stderr, for --debug."""
    if DEBUG:
        print("[debug %.2f]" % (time.time() % 1000), *args, file=sys.stderr, flush=True)

VID, PID = 0x09CB, 0x1996
EP_TELEMETRY, EP_STATUS, EP_FRAME = 0x81, 0x83, 0x85
MAGIC = b"\xEF\xBE\x00\x00"
HEADER = 28
PACKET, PACKET_HEADER, PIXELS = 164, 4, 80

# This fork's unit constants (Planck.THIS_UNIT). A different camera has
# its own: pass them with --constants R1,B,F,O,R2 (see the app's calibration import).
DEFAULT_CONSTANTS = (17652.650391, 1435.0, 1.0, -2658.0, 0.0125)


# --- decoding: no USB in here, so selftest can run anywhere -------------------------

def split_frames(buf):
    """Takes whole frames off the front of [buf] (a bytearray); returns them as bytes."""
    frames = []
    while True:
        at = buf.find(MAGIC)
        if at < 0:
            del buf[:max(0, len(buf) - 3)]
            return frames
        if at:
            del buf[:at]
        if len(buf) < HEADER:
            return frames
        _, _size, thermal, jpeg, status = struct.unpack_from("<IIIII", buf, 0)
        total = HEADER + thermal + jpeg + status
        if len(buf) < total:
            return frames
        frames.append(bytes(buf[:total]))
        del buf[:total]


def parse_frame(frame):
    """(thermal payload, jpeg, status text) of one whole frame."""
    _, _size, thermal, jpeg, status = struct.unpack_from("<IIIII", frame, 0)
    t0 = HEADER
    j0 = t0 + thermal
    s0 = j0 + jpeg
    return frame[t0:j0], frame[j0:s0], frame[s0:s0 + status].decode("latin1", "ignore").strip("\0")


def sled_information(text):
    """The `data` of the sledInformation message in [text] (EP 0x81 carries binary headers and several JSON messages)."""
    decoder = json.JSONDecoder()
    at = text.find("{")
    while at >= 0:
        try:
            obj, end = decoder.raw_decode(text, at)
            if isinstance(obj, dict) and obj.get("type") == "sledInformation":
                return obj.get("data", {})
            at = text.find("{", end)
        except ValueError:
            at = text.find("{", at + 1)
    return {}


def geometry_for(thermal_size):
    """The sensor's size from the payload size, as FlirOneCamera's fallback has it."""
    return {PACKET * 63: (80, 60), PACKET * (2 * 120 + 3): (160, 120)}.get(thermal_size)


def deinterleave(payload, width, height, little_endian=True):
    """The VoSPI packets of [payload] as a (height, width) array of counts."""
    import numpy as np
    per_row = (width + PIXELS - 1) // PIXELS
    need = per_row * height * PACKET
    if len(payload) < need:
        raise ValueError("thermal payload too short for %dx%d" % (width, height))
    out = np.empty((height, width), np.uint16)
    dt = "<u2" if little_endian else ">u2"
    for y in range(height):
        for p in range(per_row):
            at = (y * per_row + p) * PACKET + PACKET_HEADER
            n = min(PIXELS, width - p * PIXELS)
            out[y, p * PIXELS:p * PIXELS + n] = np.frombuffer(payload, dt, n, at)
    return out


def is_ffc(status):
    return '"shutterState"' in status and '"FFC"' in status.replace(" ", "")


def plausible(counts):
    """A frame is not a picture if more than one pixel in twenty is above 14 bits."""
    return int((counts > 0x3FFF).sum()) * 20 <= counts.size


# --- the conversion (Planck.kt, defaults of the app: emissivity 0.95, 22 C reflected) -

class Conversion:
    def __init__(self, constants=DEFAULT_CONSTANTS, emissivity=0.95, reflected_k=295.15,
                 window_t=0.80, window_k=298.15, air_k=293.15, air_t=0.9957):
        self.r1, self.b, self.f, self.o, self.r2 = constants
        e = emissivity
        self.gain = e * air_t * window_t * air_t
        bb = self.black_body
        self.stray = ((1 - e) / e * bb(reflected_k) + (1 - air_t) / (e * air_t) * bb(air_k)
                      + (1 - window_t) / (e * air_t * window_t) * bb(window_k)
                      + (1 - air_t) / (e * air_t * window_t * air_t) * bb(air_k))

    def black_body(self, kelvin):
        return self.r1 / (self.r2 * (math.exp(self.b / kelvin) - self.f)) - self.o

    def celsius(self, usb_counts):
        """Degrees for counts as they come over USB: a quarter of the coefficients' scale."""
        obj = usb_counts * 4.0 / self.gain - self.stray
        ratio = self.r1 / (self.r2 * (obj + self.o)) + self.f
        return self.b / math.log(ratio) - 273.15 if ratio > 0 else float("nan")


def pgm(counts, conversion, extra=None):
    """One snapshot in RawCounts' PGM: P5, key=value comments, 16-bit big-endian pixels."""
    import numpy as np
    h, w = counts.shape
    meta = [("kelvinscope_counts", 1), ("r1", conversion.r1), ("b", conversion.b), ("f", conversion.f),
            ("o", conversion.o), ("r2", conversion.r2), ("emissivity", 0.95), ("reflected_k", 295.15),
            ("window_transmission", 0.8), ("window_k", 298.15), ("air_k", 293.15),
            ("air_transmission", 0.9957), ("correction_gain", 1.0), ("correction_offset", 0.0),
            ("usb_scale", 4), ("rotation", 0), ("mirrored", "false")]
    meta += list((extra or {}).items())
    head = "P5\n" + "".join("# %s=%s\n" % kv for kv in meta) + "%d %d\n65535\n" % (w, h)
    return head.encode() + counts.astype(">u2").tobytes()


# --- the picture for the browser: iron-like palette, PNG by hand (no Pillow) --------

_IRON = [(0.0, (0, 0, 0)), (0.15, (25, 0, 70)), (0.4, (140, 15, 120)), (0.65, (225, 80, 30)),
         (0.85, (255, 190, 40)), (1.0, (255, 255, 235))]


def iron_lut():
    import numpy as np
    lut = np.zeros((256, 3), np.uint8)
    for i in range(256):
        t = i / 255.0
        for (t0, c0), (t1, c1) in zip(_IRON, _IRON[1:]):
            if t0 <= t <= t1:
                k = (t - t0) / (t1 - t0)
                lut[i] = [round(a + (b - a) * k) for a, b in zip(c0, c1)]
                break
    return lut


def png_rgb(rgb):
    """A truecolour PNG of an (h, w, 3) uint8 array."""
    h, w, _ = rgb.shape
    raw = b"".join(b"\0" + rgb[y].tobytes() for y in range(h))

    def chunk(kind, data):
        body = kind + data
        return struct.pack(">I", len(data)) + body + struct.pack(">I", zlib.crc32(body) & 0xFFFFFFFF)

    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(raw, 6)) + chunk(b"IEND", b""))


def colour_picture(counts, scale=6):
    import numpy as np
    lo, hi = np.percentile(counts, 1), np.percentile(counts, 99)
    idx = np.clip((counts.astype(float) - lo) / max(hi - lo, 1.0) * 255, 0, 255).astype(np.uint8)
    rgb = iron_lut()[idx]
    return png_rgb(np.repeat(np.repeat(rgb, scale, axis=0), scale, axis=1))


# --- the camera ----------------------------------------------------------------------

def build_helper():
    exe = os.path.join(HERE, "flir_ctl")
    if not os.path.exists(exe):
        subprocess.check_call([os.path.join(HERE, "build.sh")])
    return exe


def ctl(interface, *requests):
    """Raw SET_INTERFACE-style requests through IOKit; each (value, index, length)."""
    args = [build_helper(), "-i", str(interface)]
    for value, index, length in requests:
        args += ["0x01", "0x0B", str(value), str(index), str(length)]
    out = subprocess.run(args, capture_output=True, text=True)
    dbg("flir_ctl", " ".join(args[1:]), "->", "exit %d" % out.returncode, out.stdout.strip().replace("\n", " | "), out.stderr.strip())
    if out.returncode != 0:
        raise RuntimeError("flir_ctl failed (%d): %s%s\n"
                           "If every request times out (0xe00002d6) the camera has stopped answering: "
                           "unplug it, plug it in again, switch it on, and retry." % (out.returncode, out.stdout, out.stderr))


class Camera:
    def __init__(self):
        os.environ.setdefault("DYLD_LIBRARY_PATH", "/opt/homebrew/opt/libusb/lib")
        import usb.backend.libusb1
        import usb.core
        import usb.util
        self.usb, self.util = usb.core, usb.util
        self.backend = usb.backend.libusb1.get_backend(
            find_library=lambda x: "/opt/homebrew/opt/libusb/lib/libusb-1.0.dylib")
        self.dev = None
        self.geometry = None
        self.little_endian = True
        self.last_error = {}

    def _open(self):
        self.dev = self.usb.find(idVendor=VID, idProduct=PID, backend=self.backend)
        dbg("libusb find:", "found" if self.dev is not None else "NOT FOUND")
        if self.dev is None:
            raise RuntimeError("FLIR ONE not found: plug it in and switch it on")
        try:
            self.dev.set_configuration(3)
            dbg("set_configuration(3) ok")
        except self.usb.USBError as e:
            dbg("set_configuration(3):", e)
        for n in (0, 1, 2):
            try:
                self.util.claim_interface(self.dev, n)
                dbg("claim interface", n, "ok")
            except self.usb.USBError as e:
                dbg("claim interface", n, "FAILED:", e)
                print("claim", n, e, file=sys.stderr)

    def _close(self):
        if self.dev is not None:
            self.util.dispose_resources(self.dev)
            self.dev = None

    def _read(self, endpoint, size, timeout):
        try:
            return bytes(self.dev.read(endpoint, size, timeout))
        except self.usb.USBError as e:
            self.last_error[endpoint] = "%s (errno %s)" % (e, getattr(e, "errno", None))
            return b""

    def start(self):
        """Stop frames and fileio, start fileio, read sledInformation, then start frames."""
        ctl(2, (0, 2, 0))
        ctl(1, (0, 1, 0), (1, 1, 0))
        self._open()
        tele = bytearray()
        for _ in range(60):
            tele += self._read(EP_TELEMETRY, 16384, 30)
            if b"sledInformation" in tele and tele.rstrip(b"\0").endswith(b"}"):
                break
        text = tele.decode("latin1")
        dbg("EP 0x81 telemetry: %d bytes, sledInformation %s, last error: %s" % (
            len(tele), "seen" if "sledInformation" in text else "NOT seen", self.last_error.get(EP_TELEMETRY)))
        info = sled_information(text)
        if info.get("thermalWidth") and info.get("thermalHeight"):
            self.geometry = (int(info["thermalWidth"]), int(info["thermalHeight"]))
        # This unit says "0"; a camera that does not say is taken as little-endian too.
        self.little_endian = str(info.get("bigEndianThermal", "0")) == "0"
        dbg("geometry", self.geometry, "little_endian", self.little_endian)
        self._close()
        ctl(2, (1, 2, 2))
        self._open()
        for ep in (EP_FRAME, EP_TELEMETRY, EP_STATUS):
            try:
                self.dev.clear_halt(ep)
            except self.usb.USBError:
                pass

    def frames(self, timeout_s=3.0):
        """Yields (counts array, jpeg bytes, status) for every usable frame, forever."""
        buf = bytearray()
        last = time.time()
        reads = total = 0
        magic_seen = False
        while True:
            data = self._read(EP_FRAME, 65536, 200)
            reads += 1
            total += len(data)
            if DEBUG and (reads <= 5 or reads % 25 == 0):
                dbg("EP 0x85 read #%d: %d bytes (total %d)%s" % (
                    reads, len(data), total, "" if data else "  error: %s" % self.last_error.get(EP_FRAME)))
            buf += data
            if DEBUG and not magic_seen and MAGIC in buf:
                magic_seen = True
                dbg("frame magic EF BE 00 00 found at offset", buf.find(MAGIC), "after", total, "bytes")
            for ep in (EP_TELEMETRY, EP_STATUS):
                self._read(ep, 16384, 5)
            if data:
                last = time.time()
            elif time.time() - last > timeout_s:
                raise RuntimeError(
                    "no frames for %.0f s (EP 0x85: %d reads, %d bytes, last error: %s).\n"
                    "On macOS this is expected: the camera's start command is a SET_INTERFACE request, the "
                    "kernel turns every such request into a real alternate-setting switch, and that removes "
                    "the frame endpoint from the interface (see tools/mac/README.md). Use the phone's LAN "
                    "viewer in a browser on this Mac, or run this on Linux." % (
                        timeout_s, reads, total, self.last_error.get(EP_FRAME)))
            for frame in split_frames(buf):
                payload, jpeg, status = parse_frame(frame)
                if is_ffc(status):
                    continue
                size = self.geometry or geometry_for(len(payload))
                if not size:
                    continue
                counts = deinterleave(payload, size[0], size[1], self.little_endian)
                if plausible(counts):
                    yield counts, jpeg, status

    def stop(self):
        self._close()
        try:
            ctl(2, (0, 2, 0))
            ctl(1, (0, 1, 0))
        except RuntimeError as e:
            print("stop:", e, file=sys.stderr)


# --- commands -----------------------------------------------------------------------

def conversion_from(args):
    constants = tuple(float(x) for x in args.constants.split(",")) if args.constants else DEFAULT_CONSTANTS
    if len(constants) != 5:
        sys.exit("--constants wants R1,B,F,O,R2")
    return Conversion(constants)


def cmd_record(args):
    os.makedirs(args.outdir, exist_ok=True)
    conv = conversion_from(args)
    cam = Camera()
    cam.start()
    try:
        for n, (counts, jpeg, _status) in enumerate(cam.frames()):
            stamp = time.strftime("%Y-%m-%dT%H:%M:%S%z")
            with open(os.path.join(args.outdir, "frame_%04d.pgm" % n), "wb") as f:
                f.write(pgm(counts, conv, {"taken_at": stamp, "source": "flir_mac.py"}))
            if jpeg:
                with open(os.path.join(args.outdir, "visible_%04d.jpg" % n), "wb") as f:
                    f.write(jpeg)
            if n + 1 >= args.frames:
                break
        print("%d frames in %s" % (n + 1, args.outdir))
    finally:
        cam.stop()


PAGE = b"""<!doctype html><meta charset=utf-8><title>FLIR ONE</title>
<style>body{margin:0;background:#14110d;color:#efe7d8;font:16px system-ui}img{width:100%;max-height:70vh;object-fit:contain;background:#000}
.r{display:flex;justify-content:space-between;padding:8px 14px;font-size:26px;font-weight:700}</style>
<img src=/stream><div class=r><span id=c></span><span id=m></span><span id=h></span></div>
<script>function p(){fetch('/readings.json').then(r=>r.json()).then(d=>{c.textContent=d.min;m.textContent=d.center;h.textContent=d.max}).catch(()=>{}).then(()=>setTimeout(p,500))}p()</script>"""


def cmd_view(args):
    import threading
    from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
    conv = conversion_from(args)
    latest = {"png": None, "readings": "{}", "seq": 0}
    cond = threading.Condition()

    def capture():
        cam = Camera()
        try:
            cam.start()
            for counts, _jpeg, _status in cam.frames():
                h, w = counts.shape
                cy, cx = h // 2, w // 2
                readings = json.dumps({
                    "min": "%.1f°C" % conv.celsius(float(counts.min())),
                    "max": "%.1f°C" % conv.celsius(float(counts.max())),
                    "center": "%.1f°C" % conv.celsius(float(counts[cy - 1:cy + 1, cx - 1:cx + 1].mean())),
                })
                png = colour_picture(counts)
                with cond:
                    latest.update(png=png, readings=readings, seq=latest["seq"] + 1)
                    cond.notify_all()
        except Exception as e:  # noqa: BLE001 - say why, then end the process
            print("camera:", e, file=sys.stderr)
            os._exit(1)
        finally:
            cam.stop()

    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *a):
            pass

        def do_GET(self):
            if self.path == "/":
                self.send_response(200)
                self.send_header("Content-Type", "text/html; charset=utf-8")
                self.send_header("Content-Length", str(len(PAGE)))
                self.end_headers()
                self.wfile.write(PAGE)
            elif self.path == "/readings.json":
                body = latest["readings"].encode()
                self.send_response(200)
                self.send_header("Content-Type", "application/json")
                self.send_header("Content-Length", str(len(body)))
                self.end_headers()
                self.wfile.write(body)
            elif self.path == "/stream":
                self.send_response(200)
                self.send_header("Content-Type", "multipart/x-mixed-replace; boundary=frame")
                self.end_headers()
                seen = 0
                try:
                    while True:
                        with cond:
                            cond.wait_for(lambda: latest["seq"] > seen, timeout=2)
                            png, seen = latest["png"], latest["seq"]
                        if png:
                            self.wfile.write(b"--frame\r\nContent-Type: image/png\r\nContent-Length: %d\r\n\r\n" % len(png)
                                             + png + b"\r\n")
                except (BrokenPipeError, ConnectionResetError):
                    pass
            else:
                self.send_error(404)

    threading.Thread(target=capture, daemon=True).start()
    server = ThreadingHTTPServer(("127.0.0.1", args.port), Handler)
    print("http://127.0.0.1:%d  (Ctrl-C to stop)" % args.port)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass


def cmd_selftest(_args):
    import unittest
    sys.path.insert(0, HERE)
    import test_flir_mac
    result = unittest.TextTestRunner(verbosity=1).run(unittest.defaultTestLoader.loadTestsFromModule(test_flir_mac))
    sys.exit(0 if result.wasSuccessful() else 1)


def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[1])
    ap.add_argument("--debug", action="store_true", help="trace every step on stderr")
    sub = ap.add_subparsers(dest="cmd", required=True)
    r = sub.add_parser("record")
    r.add_argument("outdir")
    r.add_argument("--frames", type=int, default=30)
    r.add_argument("--constants", help="R1,B,F,O,R2 of this camera (default: this fork's unit, Planck.THIS_UNIT)")
    r.set_defaults(fn=cmd_record)
    v = sub.add_parser("view")
    v.add_argument("--port", type=int, default=8765)
    v.add_argument("--constants")
    v.set_defaults(fn=cmd_view)
    sub.add_parser("selftest").set_defaults(fn=cmd_selftest)
    args = ap.parse_args()
    global DEBUG
    DEBUG = args.debug
    args.fn(args)


if __name__ == "__main__":
    main()
