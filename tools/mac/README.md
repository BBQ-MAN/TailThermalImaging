# FLIR ONE on a Mac (tools/mac)

`flir_mac.py` records frames from, or shows live, a FLIR ONE gen 3 (USB-C, 09cb:1996)
plugged into a Mac. `flir_ctl.c` is the helper that makes the start command work on
macOS; read the top of each file for why.

    ./build.sh                                  # builds flir_ctl (Xcode command line tools)
    python3 flir_mac.py selftest                # offline: decoding, PGM, conversion (needs numpy)
    python3 flir_mac.py record /tmp/rec --frames 30   # PGMs the Android app can open
    python3 flir_mac.py view                    # http://127.0.0.1:8765 , this Mac only

Needs `brew install libusb`, `pip install pyusb numpy`. This camera's own Planck
constants (they differ from the built-in ones) go in with `--constants R1,B,F,O,R2`.

**Status (2026-11-26, after a run on hardware): frames cannot be received on macOS.** The camera answers
everything, but the kernel makes the stream unreachable. What was measured (`flir_stream --debug`):

| Step | Result |
|---|---|
| open device, configuration 3, open interfaces 0, 1, 2 | ok; pipes: 0x81/0x02, 0x83/0x04, 0x85/0x06 |
| `SET_INTERFACE` alt 0 (if 2, if 1), alt 1 (if 1) through the interface control pipe | IOReturn 0 |
| EP 0x81 | telemetry arrives, `sledInformation` seen (80x60, little-endian) |
| read EP 0x85 *before* the start request | `NotResponding` (the camera has nothing to send yet), pipe exists |
| `SET_INTERFACE` alt 1, interface 2, 2 data bytes (the start command) | IOReturn 0 - sent through the interface *or* the device, same result |
| interface 2 pipes right after it | **`kIOUSBUnknownPipeErr` for every pipe: the kernel has switched interface 2 to alternate setting 1, which has no endpoints** |
| `SetAlternateInterface(2, 0)` to get the pipes back | pipes return, the camera stops (`NotResponding`) |
| start request with an alternate setting the descriptor does not have (0x101 and so on) | refused by the kernel (`0xe00002f0`), nothing reaches the camera |

So the camera's start command is a standard SET_INTERFACE to an alternate setting with no endpoints
(it streams on 0x85 anyway), and macOS applies every SET_INTERFACE to its own view of the interface:
libusb's, IOKit's device and interface control requests all end the same. On Linux and Android the request
goes to the device raw and the endpoint stays configured, which is why the phone works. The earlier
libusb tries (endpoints gone; after release and re-claim, STALL because the re-claim sends alt 0 = stop) are
the same cause. Only a driver that sits below this (a DriverKit extension with the USB entitlement) could
get around it; not attempted.

What does work on a Mac today: open the phone's LAN viewer (Settings > LAN viewer) in the Mac's browser. Or
run the decoding half of `flir_mac.py` on Linux (a libusb `ctrl_transfer(0x01, 0x0B, ...)` is passed through
there; not tried). `flir_stream` is kept as the diagnostic that produced the table above. If a camera stops
answering control transfers (`0xe00002d6`), unplug it, plug it in again and switch it on; do not send
anything to interface 0.
