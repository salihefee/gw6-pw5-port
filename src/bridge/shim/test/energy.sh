#!/bin/bash
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

# R930Energy against the Pixel's machine code, eight random runs at the same time: energy.sh <disassembly> <elf> <class path> <work dir> [first seed] [minutes] [single cases]
cd "$(dirname "$0")"
mkdir -p "$4"
for i in 0 1 2 3 4 5 6 7; do
  s=$((${5:-1} + i))
  timeout 280 python3 -I energy.py "$1" "$2" "$3" "$4" $s ${6:-60} ${7:-1500} >"$4/er$s.txt" 2>&1 &
done
wait
for i in 0 1 2 3 4 5 6 7; do
  s=$((${5:-1} + i))
  echo "-- $s"
  tail -5 "$4/er$s.txt"
done
