#!/bin/bash
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

# fn.sh <regex of symbol>: disassembles matching functions of Pixel's MCU firmware
# Setup: unzip firmware/pixel5/x/vendor/apex/com.google.pixelwatchambient.apex, debugfs rdump apex_payload.img to x/, llvm-nm -S <elf> > sym.txt; run with that folder as $FWDIR.
cd "$FWDIR" || exit 1
B=~/Android/Sdk/ndk/28.2.13676358/toolchains/llvm/prebuilt/linux-x86_64/bin
E=x/etc/firmware/mcu_wisteria_p1_1_main.elf
grep -E " [tT] ($1)$" sym.txt | awk '!s[$1]++' | head -${2:-4} | while read a z t n; do
  s=$((16#$a & ~1))
  e=$((s + 16#$z))
  echo "== $n size $((16#$z))"
  $B/llvm-objdump -d --mcpu=cortex-m55 --no-show-raw-insn --start-address=$s --stop-address=$e $E 2>/dev/null | tail -n +7 | sed -E 's/ +@ imm.*//' | cut -c1-120
done
