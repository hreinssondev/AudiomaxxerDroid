#!/bin/sh
# Builds and runs the native DSP tests on this machine (no Android needed).
set -e
cd "$(dirname "$0")"
SRC=../../app/src/main/cpp
mkdir -p build
cc -std=c11 -O2 -Wall -Wextra -Wno-unused-parameter -I"$SRC" \
   "$SRC/dsp_core.c" "$SRC/amx_design.c" test_native.c -lm -o build/test_native
./build/test_native
