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

**Status (2026-11-26):** decoding, PGM output and the conversion are tested offline.
The IOKit way of sending `SET_INTERFACE value=1 index=2` was seen to be accepted by the
camera (result 0 for the interface-2 and interface-1 requests), but the whole capture was
not completed on hardware: after a stray request to interface 0 the camera stopped
answering control transfers (`0xe00002d6`, timeout) and has to be unplugged and plugged
in again. Do not send anything to interface 0.
