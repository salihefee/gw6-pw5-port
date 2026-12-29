#!/bin/bash
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

# Laptop: Samsung's blank userdata.img grown to the full partition (2077696 blocks of 4 KiB = 8310784 KiB). usage: build.sh <empty folder>; result: src/data_fix/userdata.img (sparse)
cd "$(dirname "$(realpath "$0")")/../.." || exit 1
W=$1
[ -d "$W" ] || exit 1
N=2077696
simg2img build/v10c/stock/userdata.img $W/u.img && truncate -s $((N * 4096)) $W/u.img && yes y | resize.f2fs $W/u.img >$W/resize.log 2>&1
[ "$(fsck.f2fs --dry-run $W/u.img 2>&1 | grep -c '\[Ok')" = 10 ] || {
  echo "FAIL fsck"; exit 1
}
[ "$(dump.f2fs -d1 $W/u.img 2>&1 | sed -n 's/^block_count .*: \([0-9]*\)\].*/\1/p')" = $N ] || {
  echo "FAIL size"; exit 1
}
img2simg $W/u.img $W/s.img && python3 -I src/data_fix/skip.py $W/s.img src/data_fix/userdata.img && simg2img src/data_fix/userdata.img $W/v.img && cmp $W/u.img $W/v.img || {
  echo "FAIL compare"; exit 1
}
# on a flash full of old data: the skipped part keeps it, f2fs must not care
python3 -I - $W/g.img src/data_fix/userdata.img $N <<'P'
import struct,sys,os
g,s,N=sys.argv[1],sys.argv[2],int(sys.argv[3]); r=os.urandom(1<<20)
b=open(s,'rb').read(); h=struct.unpack_from('<I4H4I',b); o=28; pos=0
with open(g,'wb') as f:
    for _ in range(N//256): f.write(r)
    for _ in range(h[7]):
        t,_,n,z=struct.unpack_from('<2H2I',b,o); f.seek(pos*4096)
        if t==0xCAC1: f.write(b[o+12:o+z])
        elif t==0xCAC2: f.write(bytes(n*4096))
        pos+=n; o+=z
P
[ "$(fsck.f2fs --dry-run $W/g.img 2>&1 | grep -c '\[Ok')" = 10 ] && echo PASS && ls -l src/data_fix/userdata.img
rm -f $W/g.img
