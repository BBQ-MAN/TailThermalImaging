#!/bin/sh
# Builds flir_ctl next to this script. Needs the Xcode command line tools.
cd "$(dirname "$0")" && clang -O2 -Wall -o flir_ctl flir_ctl.c -framework IOKit -framework CoreFoundation
