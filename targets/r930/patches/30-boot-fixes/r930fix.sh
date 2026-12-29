#!/system/bin/sh
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

# SM-R930 port (v16): start scripts of the three helper programs, run by init (r930fix.rc) after Android has booted. usage: r930fix.sh hr|night|touch
umask 077 # health data: apps may read /data/local/tmp
B=/data/local/tmp
case "$1" in
  hr) # keeps Samsung's wrist detector on, which the heart rate sensor needs and publishes the wrist state (debug.r930.worn)
    mkdir -p $B/r930hr
    chmod 700 $B/r930hr
    L=$B/r930hr/hr.log
    [ "$(wc -c <$L 2>/dev/null || echo 0)" -gt 200000 ] && mv $L $B/r930hr/hr.old
    echo "$(date +%T) start" >>$L
    exec /system/bin/r930hrkeep >>$L 2>&1
    ;;
  night) # records the nights and sends the chip its clock; hands the files to the shim in wear-service.jar
    A=$B/r930auto
    D=/data/system/r930spo2
    L=$A/log.txt
    mkdir -p $A
    chmod 700 $A
    [ -d $D ] || { mkdir $D && chown system:system $D && chmod 700 $D && chcon u:object_r:system_data_file:s0 $D; }
    [ "$(wc -c <$L 2>/dev/null || echo 0)" -gt 200000 ] && mv $L $A/log.old
    exec /system/bin/r930night $A $D >>$L 2>&1
    ;;
  touch) # tells the touch chip about the screen and Touch-to-wake
    exec /system/bin/r930touch
    ;;
esac
