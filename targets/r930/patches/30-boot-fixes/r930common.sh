#!/system/bin/sh
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

# SM-R930 port: what r930boot.sh and r930dbg.sh share. Read by them, never started.
T=/dev/r930log
C=/dev/r930cache
umask 022
mkdir -p $T
chmod 0755 $T
cd $T || exit 1

say() {
  echo "r930: $*" >/dev/kmsg
  echo "$(date +%T) up=$(cut -d' ' -f1 /proc/uptime) $*" >>$T/net.txt
}
booted() { [ "$(getprop sys.boot_completed)" = 1 ]; }

# Pixel's /cache is a symlink to /data/cache, so Android never mounts the cache partition. Mounted under /dev, after init's fsck.
mount_cache() {
  n=0
  while pidof e2fsck >/dev/null && [ $n -lt 60 ]; do
    n=$((n + 1))
    sleep 1
  done
  mkdir -p $C
  grep -q " $C " /proc/mounts || mount -t ext4 -o nosuid,nodev,noatime /dev/block/by-name/cache $C >>$T/net.txt 2>&1
  grep -q " $C " /proc/mounts
}
