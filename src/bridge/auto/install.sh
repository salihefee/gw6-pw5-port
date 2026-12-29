# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

# Root, on the watch: shim version 8 (sends finished nights, zone minutes and cardio load by itself) Samsung's original sensor driver, and the night recorder. Checks first; anything wrong -> the version before, no recorder.
# Pushed next to it: new.jar new_on.sh new_up.sh r930night auto.sh. Start detached: setsid sh install.sh </dev/null >/dev/null 2>&1 &   log: install.log, ends with FINISHED
P=/data/local/tmp/r930shim
A=/data/local/tmp/r930auto
D=/data/system/r930spo2
N=1da76054e436a7027c9c76983df70d5c462c9e385e84d5470b59ff7e9aa269b3
exec >$P/install.log 2>&1
moved=
c1=
drv=
echo "r930inst 480000000000" >/sys/power/wake_lock # the watch sleeps even on the charger; ends by itself
sum() { sha256sum "$1" 2>/dev/null | cut -d' ' -f1; }
want() { sed -n 's/.* W=\([0-9a-f]\{64\}\);.*/\1/p' $1; }
stop() {
  echo "$(date +%T) STOPPED: $*"
  [ -x $A/auto.sh ] && [ -n "$moved" ] && sh $A/auto.sh stop
  [ -n "$drv" ] && {
    echo "$(date +%T) back to the patched driver"
    cp $P/old/status.sh /data/local/tmp/r930hr/status.sh
    sh /data/local/tmp/r930hal/on2.sh on
  }
  if [ -n "$moved" ]; then
    echo "$(date +%T) back to the version before"
    cp $P/old/wear-service.jar $P/old/on.sh $P/old/up.sh $P/
    sh $P/on.sh
    cat $P/on.log
  fi
  [ -n "$c1" ] && kill $c1
  echo "shim $(sum /system/framework/wear-service.jar | cut -c1-8)"
  echo FINISHED; exit 1
}
J=$(want $P/new_on.sh)
[ -n "$J" ] && [ "$(sum $P/new.jar)" = "$J" ] || stop "checksum of the new version"
[ "$(sum $P/r930night)" = $N ] || stop "checksum of the recorder"
[ "$(df -k /data | tail -1 | awk '{print $4}')" -gt 25000 ] || stop "storage"
[ -z "$(pidof night)" ] || stop "the old recorder is running"
[ -e $A/cur.part ] && [ -n "$(pidof r930night)" ] && stop "a night is being recorded"
ls $D | grep -qE '\.(night|work)$' && stop "an unfinished night is in the folder"
sh /data/local/tmp/r930hr/status.sh >$P/st.txt 2>&1
[ "$(grep -c '^OK   file' $P/st.txt)" = 4 ] || stop "fixes (before)"
O=/dev/r930shimlog/own.txt
mkdir -p /dev/r930shimlog
q=$(cat /dev/r930shimlog/own.pid 2>/dev/null)
[ -n "$q" ] && tr "\0" " " </proc/$q/cmdline 2>/dev/null | grep -q "logcat.*R930Spo2" && kill $q
rm -f $O
t0=$(date "+%m-%d %H:%M:%S.000")
logcat -T 1 -v threadtime -s R930Spo2 -f $O &
c1=$! # the log buffer holds only about 20 s
if [ "$(sum /system/framework/wear-service.jar)" = "$J" ]; then echo "$(date +%T) already on"; else
  echo "$(date +%T) compile check"
  cd /data/local/tmp
  S=$(pidof system_server)
  for x in BOOTCLASSPATH SYSTEMSERVERCLASSPATH; do eval "$x=\$(tr '\0' '\n' < /proc/$S/environ | grep ^$x= | cut -d= -f2-)"; done
  C=${SYSTEMSERVERCLASSPATH%%:/system/framework/wear-service.jar*}
  mkdir -p /dev/r930v
  export BOOTCLASSPATH ANDROID_ROOT=/system ANDROID_DATA=/data ANDROID_ART_ROOT=/apex/com.android.art ANDROID_TZDATA_ROOT=/apex/com.android.tzdata ANDROID_I18N_ROOT=/apex/com.android.i18n
  grep -oE "/[^ ]*boot[^ ]*\.art" /proc/$S/maps | sort -u
  I=$(grep -oE "/[^ ]*/arm/boot\.art" /proc/$S/maps | sort -u | head -1 | sed 's#/arm/boot.art#/boot.art#')
  E=$(grep -oE "/[^ ]*/arm/boot-framework[^ ]*\.art" /proc/$S/maps | sort -u | head -1 | sed 's#/arm/#/#')
  B="${I:-/nonexistent/boot.art}${E:+:$E}"
  echo "image $B"
  ver() {
    M=$(date "+%m-%d %H:%M:%S.000")
    T=$(date +%s)
    timeout 20 /apex/com.android.art/bin/dex2oat32 --runtime-arg -Xbootclasspath:$BOOTCLASSPATH --boot-image=$B --dex-file=$1 --dex-location=/system/framework/wear-service.jar --oat-file=/dev/r930v/$2.odex --instruction-set=arm --compiler-filter=verify "--class-loader-context=PCL[$C]" -j2 >/dev/r930v/$2.log 2>&1
    r=$?
    echo "$2 exit $r $(($(date +%s) - T)) s"
    sleep 1
    logcat -d -T "$M" -s dex2oat32 dex2oat | grep -vE "avc:|Command:|beginning of" >/dev/r930v/$2.lc; return $r
  }
  ver /system/framework/wear-service.jar old
  a=$?
  sleep 1
  ver /data/local/tmp/r930shim/new.jar new
  b=$?
  ls -l /dev/r930v
  for x in old new; do
    echo "== $x"
    cut -c1-300 /dev/r930v/$x.lc | head -14
    grep -ciE "verif|reject|soft fail" /dev/r930v/$x.lc
  done
  n() { grep -E "Verif|verif|Reject|reject|Failure|failure|Unresolved" /dev/r930v/$1.lc | grep -vE "took [0-9.]+m?s \([0-9.]+ bytecodes/s\)|dex2oat32 --dex-file=" | sed -E 's/^.*dex2oat32?: *//; s/0x[0-9a-fA-F]+//g; s/[0-9]+(\.[0-9]+)?m?s//g' | sort -u; }
  n old >/dev/r930v/o
  n new >/dev/r930v/n
  echo "== only new"
  X=$(grep -vxFf /dev/r930v/o /dev/r930v/n)
  [ -s /dev/r930v/o ] || X=$(cat /dev/r930v/n)
  echo "$X"
  [ $a = 0 ] && [ $b = 0 ] && [ -s /dev/r930v/new.vdex ] && [ -z "$X" ]
  r=$?
  rm -rf /dev/r930v
  [ $r = 0 ] || stop "compile check"
  [ "$(want $P/on.sh)" = "$J" ] || { mkdir -p $P/old && cp $P/wear-service.jar $P/on.sh $P/up.sh $P/old/ && [ "$(sum $P/old/wear-service.jar)" = "$(want $P/old/on.sh)" ] || stop "saving the version before"; }
  [ "$(sum $P/old/wear-service.jar)" = "$(want $P/old/on.sh)" ] || stop "no version to go back to"
  echo "$(date +%T) VERIFIED, switching"
  moved=1
  cp $P/new.jar $P/wear-service.jar && cp $P/new_on.sh $P/on.sh && cp $P/new_up.sh $P/up.sh || stop "copy"
  sh $P/on.sh
  cat $P/on.log
  grep -q " ON: " $P/on.log && ! grep -qE "UNDO|FAIL" $P/on.log || stop "switching"
fi
s=$(pidof system_server)
i=0
while [ $i -lt 40 ] && ! grep -hE " $s +[0-9]+ I R930Spo2: start requested" $O /dev/r930shimlog/lc.txt* | grep -q 65539; do
  sleep 3
  i=$((i + 1))
done
[ $i -lt 40 ] || stop "Fitbit did not ask for 65539"
echo "$(date +%T) Fitbit asked"
sh /data/local/tmp/r930hr/status.sh >$P/st.txt 2>&1
head -4 $P/st.txt
[ "$(grep -c '^OK   file' $P/st.txt)" = 4 ] || stop "fixes"
[ -n "$(pidof hrkeep)" ] || stop "hrkeep"
# Samsung's original sensor driver instead of the patched one: the shim (version 8) hides and drops its private numbers now
V=/vendor/lib/hw/sensors.default.so
H=/data/local/tmp/r930hr
HP=android.hardware.sensors-service.multihal
if [ "$(sum $V | cut -c1-8)" = 924fd4fe ]; then echo "$(date +%T) original driver already in place"; else
  cp $H/status.sh $P/old/status.sh && [ -f /data/local/tmp/r930hal/on2.sh ] || stop "saving the driver check"
  o=$(pidof $HP)
  drv=1
  cp $P/new_status.sh $H/status.sh
  sh /data/local/tmp/r930hal/on2.sh off
  sleep 5
  n=$(pidof $HP)
  [ "$(sum $V | cut -c1-8)" = 924fd4fe ] || stop "the original driver is not in place"
  [ -n "$n" ] && [ "$n" != "$o" ] || stop "sensor service"
  sleep 5
  [ "$n" = "$(pidof $HP)" ] && [ "$s" = "$(pidof system_server)" ] || stop "sensor service or interface restarted"
  # Google's health service and Fitbit read the lists at start-up only
  t1=$(date "+%m-%d %H:%M:%S.000")
  w=$(pidof com.google.android.wearable.healthservices)
  kill $w $(pidof com.fitbit.FitbitMobile) $(pidof com.google.wear.services)
  i=0
  while [ $i -lt 60 ] && ! logcat -d -v threadtime -T "$t1" -s R930Spo2 | grep "start requested" | grep -q 65539; do
    sleep 2
    i=$((i + 1))
  done
  [ $i -lt 60 ] || stop "Fitbit did not ask again"
  w=$(pidof com.google.android.wearable.healthservices)
  sleep 15
  [ -n "$w" ] && [ "$w" = "$(pidof com.google.android.wearable.healthservices)" ] || stop "health service"
  sh $H/status.sh >$P/st.txt 2>&1
  [ "$(grep -c '^OK   file' $P/st.txt)" = 4 ] && [ -n "$(pidof hrkeep)" ] || stop "fixes (original driver)"
  echo "$(date +%T) ORIGINAL DRIVER: $o -> $n, health service $w"
fi
# an empty night: the shim must notice it, find nothing in it and put it aside. Nothing is sent.
mkdir -p $D && chown system:system $D && chmod 700 $D && chcon u:object_r:system_data_file:s0 $D || stop "folder"
T=$D/00000000-000000
rm -f $T.bad $T.tmp
: >$T.tmp && chown system:system $T.tmp && chmod 600 $T.tmp && chcon u:object_r:system_data_file:s0 $T.tmp && mv $T.tmp $T.night || stop "place"
i=0
while [ $i -lt 20 ] && [ ! -e $T.bad ]; do
  sleep 1
  i=$((i + 1))
done
[ -e $T.bad ] || {
  rm -f $T.night
  stop "the shim does not notice a night"
}
rm -f $T.bad
echo "$(date +%T) empty night noticed after $i s"
grep "night 00000000" $O
[ "$s" = "$(pidof system_server)" ] || stop "system_server restarted"
logcat -d -b crash -T "$t0" | grep -E "FATAL|Fatal signal|Process:" >$P/cr.txt
cat $P/cr.txt
grep -qE "system_server|healthservices|FitbitMobile|watchface|FATAL EXCEPTION IN SYSTEM" $P/cr.txt && stop "crash"
mkdir -p $A
[ -x $A/auto.sh ] && sh $A/auto.sh stop
moved=1
cp $P/r930night $P/auto.sh $A/ && chmod 755 $A/r930night $A/auto.sh || stop "copy recorder"
b=$(wc -l <$A/log.txt 2>/dev/null || echo 0)
sh $A/auto.sh start
sleep 5
tail -n +$((b + 1)) $A/log.txt >$P/rec.txt
cat $P/rec.txt
grep -q "clock sent .*: 0 0" $P/rec.txt && grep -q "listening: 0 0" $P/rec.txt || stop "recorder"
sleep 20
[ "$s" = "$(pidof system_server)" ] && [ -n "$(pidof r930night)" ] && [ -n "$(pidof hrkeep)" ] || stop "something ended by itself"
echo $c1 >/dev/r930shimlog/own.pid
rm -f $P/new.jar $P/r930night
sleep 60
ls -l $D
echo "== information only"
grep -hoE "R930Spo2: (start requested|profile|setting|announced).*" $O | sort | uniq -c
tail -n +$((b + 1)) $A/log.txt | grep "body profile"
echo "$(date +%T) INSTALLED: shim $(sum /system/framework/wear-service.jar | cut -c1-8) ss $s whs $(pidof com.google.android.wearable.healthservices) fitbit $(pidof com.fitbit.FitbitMobile) recorder $(pidof r930night)"
df -k /data | tail -1
echo FINISHED
