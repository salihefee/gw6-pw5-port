#!/bin/bash
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

# Laptop: the hardware name change of r930boot.sh on made-up property files. usage: name.sh <new work dir>
S=$(cd "$(dirname "$0")/../../targets/r930/patches/30-boot-fixes" && pwd)/r930boot.sh
D=$1
mkdir -p "$D"
cd "$D" || exit 1
sed -n '/^hw_bytes()/,/^hwname()/p' "$S" | sed '$d' >fn.sh
sed -n '/^hwname()/,/^}/p' "$S" >>fn.sh
sed -i "s#/dev/__properties__/#$D/#" fn.sh
prop() { python3 -I - "$1" "$2" <<'P'
import sys,struct
v=lambda s:s.encode().ljust(92,b'\0')
def pi(name,val): b=struct.pack('<I',len(val)<<24)+v(val)+name.encode()+b'\0'; return b+b'\0'*(-len(b)%4)
kind=sys.argv[2]; b=b'PROP'+bytes(5000)
if kind!='none': b+=pi('ro.boot.hardware.sku','x')+(pi('ro.boot.hardware','s5e5515') if kind=='good' else pi('ro.boot.hardware','other12'))+pi('ro.boot.hardware.cpu.pagesize','4096')+pi('xro.boot.hardware','y')
open(sys.argv[1],'wb').write(b+bytes(3000))
P
}
t() {
  n=$1
  kind=$2
  now=$3
  want=$4
  same=$5
  prop "$D/p_$n" $kind
  cp p_$n o_$n
  out=$(bash -c "T=$D; say(){ echo \"\$*\"; }; getprop(){ [ \"\$1\" = -Z ] && echo p_$n || echo $now; }; . ./fn.sh; hwname" 2>&1)
  d=$(cmp -l p_$n o_$n | wc -l)
  [[ "$out" == *"$want"* ]] && [ $d = $same ] && echo "PASS $n" || echo "FAIL $n: $out ($d bytes changed)"
}
t normal good s5e5515 "hardware name: now" 14
[ "$(grep -abo godric_btwifi p_normal | wc -l)" = 1 ] && echo "PASS written_once" || echo "FAIL written_once"
t other_value bad s5e5515 "unexpected layout" 0
t no_entry none s5e5515 "entry not found" 0
t done_already good godric_btwifi "left alone" 0
