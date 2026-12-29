#!/bin/bash
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

# usage: run.sh <new work dir>
cd "$(dirname "$0")"
W=$1
mkdir -p $W
cc -g -fsanitize=thread -w -I. -o $W/touch touch.c -lpthread || exit 1
ck() {
  n=$1
  want=$2; shift 2
  g=$($W/touch "$@" 2>&1)
  [ "$g" = "$want" ] && echo "PASS $n" || echo "FAIL $n: $g, wanted $want"
}
O="e2,1;aot_enable,1;"
D="e3,0;e3,1;"
ce() {
  n=$1
  want=$2; shift 2
  g=$($W/touch "$@" 2>&1)
  [ "${g##*=}" = "$want" ] && [ "$(wc -l <<<"$g")" = 1 ] && echo "PASS $n" || echo "FAIL $n: $g, wanted $want"
} # end state only: both threads start at once
# the screen, as before
ck "start, screen on: opened" "$O=open" s2 &
ck "always-on display and back, as stock" "$O${D}e4,0;e4,1;e2,1;=open" s2 s3 s4 s2 &
ck "off and on" "e1,0;e1,1;aot_enable,1;e2,1;=open" s1 s2 &
ck "the same state twice" "$O$D=tap" s2 s3 s3 &
ck "nonsense is ignored" "aot_enable,1;=open" tabc s9 s0 &
ck "ends with the chip open" "${D}aot_enable,1;e2,1;=open" s3 k &
ck "nothing closes it after the end" "${D}aot_enable,1;e2,1;=open" s3 k s4 t0 s3 &
# touch-off modes: Touch-to-wake off, Theater, Bedtime, Downtime (off only while dark) and Water lock, off wrist (off always)
ck "mode on in the dark, off in the dark" "$O${D}aot_enable,0;aot_enable,1;=tap" s2 s3 t0 t1 &
ck "dark mode: chip stopped" "$O${D}aot_enable,0;=stopped" s2 s3 t0 &
ck "dark mode, wake: screen first" "$O${D}aot_enable,0;$O=open" s2 s3 t0 s2 t1 &
ck "dark mode, wake: touch first" "$O${D}aot_enable,0;aot_enable,1;e2,1;=open" s2 s3 t0 t1 s2 &
ck "dark mode, dimming: touch first" "${O}aot_enable,0;e21,1;$D=stopped" s2 t0 s3 &
ck "water lock with the screen on" "${O}aot_enable,0;e21,1;=stopped" s2 t0 &
ck "water lock ends, screen on" "${O}aot_enable,0;e21,1;$O=open" s2 t0 t1 &
ck "water lock, waking with the button" "${O}aot_enable,0;e21,1;$D=stopped" s2 t0 s3 s2 &
ck "water lock ends in the dark" "${O}aot_enable,0;e21,1;${D}aot_enable,1;e2,1;=open" s2 t0 s3 t1 s2 &
ck "water lock ends after button and dark" "${O}aot_enable,0;e21,1;${D}e2,1;aot_enable,1;=open" s2 t0 s3 s2 s3 s2 t1 &
ck "display state 6 while locked, unlock" "${O}aot_enable,0;e21,1;$O=open" s2 t0 s6 t1 &
ck "same decision again sends nothing" "$O=open" s2 t1 t1 &
ck "other values count as touch on" "$O=open" s2 tabc "t" &
# property missing or stored, chip left as an earlier run or start left it
ck "property missing, dark" "${D}aot_enable,1;=tap" s3 &
ck "stored 0, screen on: closed at once" "aot_enable,0;e21,1;=stopped" T0 s2 &
ck "stored 0, then Android's first word" "aot_enable,0;e21,1;$O=open" T0 s2 t1 &
ck "stored 0, dark, wake" "aot_enable,0;$D$O=open" T0 s3 s2 t1 &
ce "program starts again, chip stopped" "open" D S2 T1 &
ce "program starts again, dark, touch on" "tap" D S3 T1 &
ce "program starts again, stored 0" "stopped" S2 T0 &
ce "program starts again, 0, then back" "open" S2 T0 t1 &
# failed writes: made up for at the next event of either kind
ck "failed opening, next: screen" "aot_enable,1;$D=tap" f1 s2 s3 &
ck "failed opening, next: touch" "${D}aot_enable,1;e2,1;=open" s3 f1 s2 t1 &
ck "failed close, water lock" "${O}aot_enable,0;e21,1;=stopped" s2 f2 t0 t0 &
ck "failed end of touch-to-wake" "$O${D}aot_enable,0;=stopped" s2 s3 f1 t0 t0 &
# touch bezel: told once per change, whatever the screen does
ck "bezel on, then off" "${O}bezel_enable,1;bezel_enable,0;=open" s2 b1 b0 &
ck "bezel: same value and nonsense send nothing" "${O}bezel_enable,1;=open" s2 b1 b1 bx b "b10" &
ck "bezel stays through dark and wake" "${O}bezel_enable,1;${D}e2,1;=open" s2 b1 s3 s2 &
ck "bezel changed while the chip is stopped" "$O${D}aot_enable,0;bezel_enable,1;=stopped" s2 s3 t0 b1 &
ck "bezel before anything else" "aot_enable,1;bezel_enable,1;${D}=tap" b1 s3 &
ck "failed bezel command, next: screen" "${O}${D}bezel_enable,1;=tap" s2 f1 b1 s3 &
for i in 1 2 3 4 5 6 7 8; do ck "random changes, seed $i" "fits" R$i & done
wait
