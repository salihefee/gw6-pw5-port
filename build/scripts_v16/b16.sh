# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

# Builds v16 from v15 (system, system_ext) and v14 (product). usage: bash b16.sh <scratch dir>
# The package has NO userdata and NO metadata: /data on the watch stays.
set -e
cd "$(dirname "$0")/.."
SP=$1
V=v16
N=AP_R930_PW5_v16.tar
mkdir -p "$SP"
[ ! -e $V ] && [ ! -e odin/$N.md5 ] || {
  echo "v16 exists already, move it away first"; exit 1
}
(
  cd add/v16fix
  sha256sum -c --quiet SHA256SUMS
)
mkdir -p $V/chk
F=add/v16fix
C=cmds_v16.txt
put() {
  [ "$5" = new ] || printf 'rm %s\n' "$2"
  printf 'write %s %s\nsif %s mode 0100%s\nsif %s uid 0\nsif %s gid 0\nea_set -f add/%s %s security.selinux\n' "$1" "$2" "$2" "$3" "$2" "$2" "${4:-lbl_system_file}" "$2"
}
{
  echo "# --- system.img (from v15)"
  for b in r930night r930hrkeep; do put $F/$b /system/bin/$b 755; done
  put $F/r930touch /system/bin/r930touch 755 lbl_system_file new
  put $F/wear-service.jar /system/framework/wear-service.jar 644
  for r in r930fix r930dbg r930lpm; do put $F/$r.rc /system/etc/init/$r.rc 644; done
  put $F/r930fix.sh /system/etc/r930fix.sh 644
  put $F/r930dbg.sh /system/etc/r930dbg.sh 644
  put $F/shell.sh /system/etc/r930/shell.sh 644 lbl_system_file new
  echo "# --- system_ext.img (from v15)"
  put $F/system_ext_sepolicy.cil /etc/selinux/system_ext_sepolicy.cil 644
  echo "# --- product.img (from v14)"                   # wake word models for another chip: loading one restarts the watch
  put $F/build_s5e5515.prop /etc/build_s5e5515.prop 644 # with the low-memory settings
  # Pixel's own list of phone apps to switch off on the model without a modem. Android finds it by ro.boot.hardware.sku, which Samsung's bootloader doesn't set
  for x in disabled-in-btwifi-sku disabled-in-btwifi-sku-kidsmode r930-hide; do put $F/$x.xml /etc/sysconfig/$x.xml 644 lbl_system_file new; done
  put $F/privapp-permissions-pdms.xml /etc/permissions/privapp-permissions-pdms.xml 644 # Raise to talk: not supported
  for a in OKGoogle XGoogle; do
    n=HotwordEnrollment${a}HEXAGON_WIDEBAND
    p=/priv-app/$n
    printf 'rm %s\n' $p/oat/arm/$n.odex $p/oat/arm/$n.vdex $p/$n.apk
    printf 'rmdir %s\n' $p/oat/arm $p/oat $p
  done
} >$C
awk -v d="$SP" '/^# --- /{f=d"/c16_"$3; sub(/\.img$/,"",f); printf "" > f; next}{print >> f}' $C
cp --reflink=auto v15/system.img v15/system_ext.img v14/product.img $V/
cp $F/odm.img $V/odm.img
one() {
  p=$1
  truncate -s +$2 $V/$p.img
  resize2fs $V/$p.img >/dev/null 2>&1
  debugfs -w -f $SP/c16_$p $V/$p.img >$SP/d16_$p.log 2>&1
  e2fsck -fy $V/$p.img >/dev/null 2>&1 || true
  resize2fs -M $V/$p.img >/dev/null 2>&1
  e2fsck -fn $V/$p.img >/dev/null 2>&1 && echo "$p fsck clean" || {
    echo "$p FSCK PROBLEM"; return 1
  }
}
one system 32M &
a=$!
one system_ext 32M &
b=$!
one product 64K &
c=$!
wait $a
wait $b
wait $c
echo "## debugfs messages other than command echoes"
grep -vhE '^debugfs|^Allocated inode' $SP/d16_*.log || true
A=""
for p in system:$V/system.img system_ext:$V/system_ext.img vendor:vendor.img odm:$V/odm.img product:$V/product.img; do
  f=${p#*:}
  p=${p%%:*}
  A="$A --partition $p:readonly:$(stat -c %s $f):group_basic --image $p=$f"
done
lpmake --metadata-size 65536 --super-name super --metadata-slots 2 --device super:5704253440 --group group_basic:5700059136 --sparse $A --output $V/super.img >$SP/lpmake.log 2>&1 || {
  tail -5 $SP/lpmake.log; exit 1
}
tar --format=gnu -cf odin/$N -C "$PWD" vbmeta.img vbmeta_system.img vendor_boot.img -C "$PWD/$V" super.img
stat -c %s odin/$N >$SP/n16
(
  cd odin
  md5sum -t $N >>$N
)
mv odin/$N odin/$N.md5
ls -l $V/super.img odin/$N.md5
