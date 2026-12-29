# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

# Verifies the v16 package. usage: v16v.sh <scratch dir>   (independent parts run side by side)
cd "$(dirname "$0")/.."
SP=$1
V=v16
O=odin/AP_R930_PW5_v16.tar.md5
N=$(cat $SP/n16)
export LC_ALL=C
W=$SP/chk
mkdir -p $W $SP/tree
([ "$(head -c $N $O | md5sum | cut -c1-32)" = "$(tail -c +$((N + 1)) $O | cut -c1-32)" ] && echo "PKG trailer OK" || echo "PKG TRAILER BAD") &
(
  tar -tvf $O 2>/dev/null | awk '{print "PKG member",$3,$6}'
  for m in vbmeta:vbmeta.img vbmeta_system:vbmeta_system.img vendor_boot:vendor_boot.img super:v16/super.img; do tar -xOf $O ${m%%:*}.img 2>/dev/null | cmp - ${m#*:} && echo "PKG ${m%%:*} same" || echo "PKG ${m%%:*} DIFF"; done
) &
(
  simg2img $V/super.img $W/raw.img && lpunpack $W/raw.img $W/ >/dev/null 2>&1
  for x in system:v16/system.img system_ext:v16/system_ext.img vendor:vendor.img odm:add/v16fix/odm.img product:v16/product.img; do cmp ${x#*:} $W/${x%%:*}.img && echo "SUPER ${x%%:*} identical" || echo "SUPER ${x%%:*} DIFF"; done
  python3 -I scripts_v15/erofs_ls.py $W/odm.img | wc -l
  fsck.erofs $W/odm.img >/dev/null 2>&1 && echo "FSCK odm clean" || echo "FSCK odm BAD"
  lpdump $W/raw.img 2>/dev/null | grep -E 'Name:|Attributes|Extents' | head -24
) &
(for q in system system_ext product; do grep -h '^write' $SP/c16_$q | sed "s/^write/$q/"; done | while read q s d; do
  I=$V/$q.img
  debugfs -R "cat $d" $I 2>/dev/null | cmp -s - $s && c=same || c=DIFF
  echo "FILE $c $d $(debugfs -R "stat $d" $I 2>/dev/null | grep -oE 'Mode: +[0-7]+|User: +[0-9]+|Group: +[0-9]+' | tr -s ' ' | tr '\n' ' ') $(debugfs -R "ea_get $d security.selinux" $I 2>/dev/null | grep -o 'u:[^\\]*')"
done) &
(
  for p in system system_ext product; do
    python3 -I scripts_v15/ext4_ls.py $V/$p.img >$SP/tree/$p.new &
    python3 -I scripts_v15/ext4_ls.py $([ $p = product ] && echo v14 || echo v15)/$p.img >$SP/tree/$p.old &
  done
  wait
  for p in system system_ext product; do
    echo "TREE $p: $(wc -l <$SP/tree/$p.old) entries before, $(wc -l <$SP/tree/$p.new) in v16; differences:"
    diff $SP/tree/$p.old $SP/tree/$p.new | cut -c1-150
  done
) &
wait
rm -f $W/raw.img $W/system.img $W/system_ext.img $W/vendor.img $W/product.img $W/odm.img
S=$(sed -n 's/^PASS=//p' add/dbg_wifi.txt)
K=$(cat add/shell_token)
echo "own files with password or token: $(grep -rlF -e "$S" -e "$K" cmds_v16.txt scripts_v16 add/v16fix 2>/dev/null | wc -l)"
