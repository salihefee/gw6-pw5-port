#!/bin/bash
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

# our Java against the Pixel's machine code, six random days at the same time: pixel.sh <disassembly> <elf> <class path> <work dir> [first seed]
cd "$(dirname "$0")"
mkdir -p "$4"
for i in 0 1 2 3 4 5; do
  s=$((${5:-1} + i))
  timeout 100 python3 -I pixel.py "$1" "$2" "$3" "$4" $s >"$4/r$s.txt" 2>&1 &
done
wait
for i in 0 1 2 3 4 5; do
  s=$((${5:-1} + i))
  echo "-- $s"
  tail -14 "$4/r$s.txt"
done
