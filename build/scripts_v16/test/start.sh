#!/bin/bash
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

# Laptop: every job of add/v16fix/r930dbg.sh with stand-ins, 100 times faster, plus the init files. usage: start.sh <new work dir>
A=$(cd "$(dirname "$0")/../../add/v16fix" && pwd)
D=$1
mkdir -p $D
run() {
  n=$1
  job=$2
  boot=$3
  W=$D/$n
  mkdir -p $W/dev "$W/fw/wifi!mx140!x.bin" $W/bin
  : >"$W/fw/wifi!mx140!x.bin/loading"
  : >$W/calls
  : >$W/mounts
  [ -n "$4" ] && eval "$4"
  cat >$W/pre <<X
exec 2>>$W/err; t0=\$(date +%s%N); BOOT=$boot
el() { echo \$((( \$(date +%s%N) - \$t0 ) / 10000000 )); }
getprop() { case "\$1" in sys.boot_completed) [ \$(el) -ge \$BOOT ] && echo 1;; init.svc.logd) [ \$(el) -ge 3 ] && echo running;; ro.boot.hardware) echo other;; init.svc.wpa_supplicant) [ -e $W/fwrun ] && echo running;; "") echo "[a]: [b]";; esac; :; }
sleep() { command sleep \$(awk "BEGIN{print \$1/100}"); }
mount() { [ -e $W/nocache ] && return 1; mkdir -p $W/dev/r930cache; echo "x $W/dev/r930cache ext4" >> $W/mounts; }
setprop() { echo "setprop \$*" >> $W/calls; [ "\$2" = lpm ] && : > $W/lpm; :; }; pidof() { [ "\$1" = lpm ] && [ -e $W/lpm ] && echo 77; }
df() { echo h; echo "a b c $([ -e $W/full ] && echo 1000 || echo 95000) e"; }; chown() { :; }; sync() { :; }; dmesg() { echo kernelline; }; ps() { echo psline; }; timeout() { shift; "\$@"; }
logcat() { echo "logcat \$*" >> $W/calls; }; exec() { [ "\$1" = logcat ] && { "\$@"; exit; }; [ "\$1" = nc ] && { echo "\$*" >> $W/calls; exit; }; builtin exec "\$@"; }
ip() { echo "ip \$*" >> $W/calls; }; nsenter() { echo "nsenter \$*" >> $W/calls; }; fakewpa() { echo "wpa \$*" >> $W/calls; [ \$(grep -c "^wpa -i" $W/calls) -le $(cat $W/dies 2>/dev/null || echo 0) ] && return 1; command builtin exec sleep 60; }; wpa_cli() { echo "wpa_cli \$*" >> $W/calls; echo wpa_state=SCANNING; }
X
  {
    cat $W/pre
    sed "s#/dev/r930#$W/dev/r930#g; s#/dev/kmsg#$W/kmsg#g; s#/proc/mounts#$W/mounts#g; s#/sys/class/firmware#$W/fw#g; s#/vendor/bin/hw/wpa_supplicant#fakewpa#; s#/vendor/bin/wpa_cli#wpa_cli#; s#CONF=.*#CONF=$W/wpa.conf#" $A/r930dbg.sh
  } >$W/run.sh
  echo x >$W/wpa.conf
  timeout 25 bash $W/run.sh $job >$W/out 2>&1
  echo "exit $?" >>$W/calls
  e=
  L="$(
    cat $W/dev/r930log/net.txt 2>/dev/null
    cat $W/calls
  )"
}
has() { grep -qF -- "$1" <<<"$L" || e="$e [missing: $1]"; }
hasnt() { grep -qF -- "$1" <<<"$L" && e="$e [unwanted: $1]"; }
f() { [ -e "$W/dev/r930cache/$1" ] || e="$e [no file $1]"; }
nf() { [ -e "$W/dev/r930cache/$1" ] && e="$e [file left $1]"; }
done_() {
  hasnt "exit 124"
  [ -z "$e" ] && echo "PASS $n" || echo "FAIL $n:$e | $(head -c 200 $W/err)"
}
tries() {
  k=$(grep -c "^wpa -i" $W/calls)
  [ $k -ge $1 ] && [ $k -le $2 ] || e="$e [supplicant started $k times, wanted $1 to $2]"
}
# handed back to Android once, after the last start of ours, and nothing of ours left running
back() {
  [ $(grep -c "set-wifi-enabled enabled" $W/calls) = 1 ] && [ $(grep -c "^ip addr del" $W/calls) = 1 ] || e="$e [not handed back once]"
  has "rescue wifi ends"
  [ -e $W/dev/r930log/rescue ] && e="$e [mark left]"
  sed -n '/^ip addr del/,$p' $W/calls | grep -qE '^wpa|ctl.stop|link set' && e="$e [touched after handing back]"
  pgrep -f "$W/run.sh" >/dev/null && e="$e [still running]"
}
old='mkdir -p $W/dev/r930cache/recovery; for k in 1 2 3 4; do echo o > $W/dev/r930cache/recovery/last_pdbg_${k}_net.txt; done; echo 3 > $W/dev/r930cache/r930_lpm_tries'
(
  run firmware fw 300
  has "answered not-found for firmware wifi/mx140/x.bin"
  done_
) &
(
  run log_first log 9999
  has "start-up log: last_pdbg_1"
  has "logcat -b main,system,crash,events"
  f recovery/last_pdbg_1_kmsg.txt
  done_
) &
(
  run log_room log 9999 "$old"
  has "last_pdbg_5"
  f recovery/last_pdbg_1_net.txt
  done_
) &
(
  run log_full log 9999 "$old; : > \$W/full"
  has "last_pdbg_5"
  nf recovery/last_pdbg_1_net.txt
  nf recovery/last_pdbg_3_net.txt
  f recovery/last_pdbg_4_net.txt
  done_
) &
(
  run log_nocache log 9999 ': > $W/nocache'
  has "no start-up log"
  hasnt logcat
  done_
) &
(
  run end end 0 "$old; mkdir -p \$W/dev/r930log; echo last_pdbg_5 > \$W/dev/r930log/boot"
  has "ctl.stop r930log"
  has "ctl.stop r930wifi"
  nf r930_lpm_tries
  f recovery/last_pdbg_5_props.txt
  f recovery/last_pdbg_5_net.txt
  done_
) &
(
  run end_nolog end 0
  has "ctl.stop r930log"
  done_
) &
(
  run wifi_normal wifi 75
  hasnt "wpa"
  hasnt "ip "
  hasnt rescue
  [ "$(cat $W/calls)" = "exit 0" ] && [ "$(ls $W/dev/r930log | wc -l)" = 0 ] || e="$e [not untouched]"
  done_
) &
(
  run wifi_just_in_time wifi 355
  [ "$(cat $W/calls)" = "exit 0" ] || e="$e [not untouched]"
  done_
) &
(
  run wifi_dies_once wifi 700 'echo 1 > $W/dies'
  tries 2 2
  has "supplicant ended (try 1)"
  hasnt "(try 2)"
  back
  done_
) &
(
  run wifi_dies_always wifi 700 'echo 999 > $W/dies'
  tries 8 23
  has "(try 10)"
  hasnt "(try 11)"
  back
  done_
) &
(
  run wifi_boot_in_pause wifi 370 'echo 999 > $W/dies'
  tries 1 1
  back
  done_
) &
(
  run wifi_boot_before_start wifi 363 ': > $W/fwrun'
  tries 0 0
  back
  done_
) &
(
  run end_rescue_runs end 0 'mkdir -p $W/dev/r930log; : > $W/dev/r930log/rescue'
  has "ctl.stop r930log"
  hasnt "ctl.stop r930wifi"
  done_
) &
(
  run wifi_rescue wifi 700
  has "rescue wifi"
  has "ctl.stop wpa_supplicant"
  has "wpa -iwlan0"
  has "ip addr add 10.42.0.9/24"
  has "set-wifi-enabled enabled"
  tries 1 1
  back
  done_
) &
(
  run lpm lpm 9999 'echo "x /efs ext4" > $W/mounts'
  has "lpm: runs"
  f r930_lpm_tries
  done_
) &
(
  run lpm_nocache lpm 9999 ': > $W/nocache'
  has "left off"
  hasnt "ctl.start lpm"
  done_
) &
(
  run name name 0
  has "hardware name: not s5e5515"
  done_
) &
(
  run rootshell sh 0
  has "nc -s 127.0.0.1 -p 2323 -L /system/bin/sh /system/etc/r930/shell.sh"
  done_
) &
wait
e=
for s in $(grep -h '^service' $A/*.rc | cut -d' ' -f2); do grep -qE "^ +start $s\$" $A/*.rc || [ $s = lpm ] || e="$e never started: $s"; done
for s in $(grep -hE '^ +start ' $A/*.rc | awk '{print $2}'); do grep -q "^service $s " $A/*.rc || [ $s = adbd ] || e="$e no such service: $s"; done
for j in $(grep -ho 'r930dbg.sh [a-z]*$' $A/r930dbg.rc | cut -d' ' -f2); do grep -qE "[ ;]$j\)" $A/r930dbg.sh || e="$e no job $j"; done
for j in $(grep -ho 'r930fix.sh [a-z]*$' $A/r930fix.rc | cut -d' ' -f2); do grep -q "^ *$j)" $A/r930fix.sh || e="$e no job $j"; done
[ $(grep -hE '^service' $A/*.rc | sort | uniq -d | wc -l) = 0 ] || e="$e double service"
[ "$(sed -n '/^on boot$/,/^$/p' $A/r930dbg.rc | grep -c 'start r930sh')" = 1 ] && [ $(grep -c 'start r930sh' $A/r930dbg.rc) = 1 ] || e="$e root shell not after init.rc's on boot"
[ -z "$e" ] && echo "PASS init files" || echo "FAIL init files:$e"
