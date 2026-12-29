#!/bin/bash
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

# Laptop: every job of r930boot.sh and r930dbg.sh with stand-ins, 100 times faster, plus the init files. usage: start.sh <new work dir>
A=$(cd "$(dirname "$0")/../../targets/r930/patches" && pwd)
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
umount() { echo "umount \$*" >> $W/calls; }
setprop() { echo "setprop \$*" >> $W/calls; [ "\$2" = lpm ] && : > $W/lpm; :; }; pidof() { [ "\$1" = lpm ] && [ -e $W/lpm ] && echo 77; }
df() { echo h; echo "a b c $([ -e $W/full ] && echo 1000 || echo 95000) e"; }; chown() { :; }; sync() { :; }; dmesg() { echo kernelline; }; ps() { echo psline; }; timeout() { shift; "\$@"; }
logcat() { echo "logcat \$*" >> $W/calls; }; exec() { [ "\$1" = logcat ] && { "\$@"; exit; }; [ "\$1" = nc ] && { echo "\$*" >> $W/calls; exit; }; builtin exec "\$@"; }
ip() { echo "ip \$*" >> $W/calls; }; nsenter() { echo "nsenter \$*" >> $W/calls; }; fakewpa() { echo "wpa \$*" >> $W/calls; [ \$(grep -c "^wpa -i" $W/calls) -le $(cat $W/dies 2>/dev/null || echo 0) ] && return 1; command builtin exec sleep 60; }; wpa_cli() { echo "wpa_cli \$*" >> $W/calls; echo wpa_state=SCANNING; }
X
  case $job in fw | name | lpm | clear) script=30-boot-fixes/r930boot.sh ;; *) script=90-debug/r930dbg.sh ;; esac
  {
    cat $W/pre
    sed -e '/^\. .*common.sh$/{r '$A/30-boot-fixes/r930common.sh -e 'd}' $A/$script | sed "s#/dev/r930#$W/dev/r930#g; s#/dev/kmsg#$W/kmsg#g; s#/proc/mounts#$W/mounts#g; s#/sys/class/firmware#$W/fw#g; s#/vendor/bin/hw/wpa_supplicant#fakewpa#; s#/vendor/bin/wpa_cli#wpa_cli#; s#CONF=.*#CONF=$W/wpa.conf#"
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
  run clear clear 0 "$old"
  nf r930_lpm_tries
  f recovery/last_pdbg_4_net.txt
  has "umount $W/dev/r930cache"
  done_
) &
(
  run clear_mounted clear 0 "$old; echo \"x \$W/dev/r930cache ext4\" > \$W/mounts"
  nf r930_lpm_tries
  hasnt umount
  done_
) &
(
  run clear_nocache clear 0 ': > $W/nocache'
  hasnt umount
  done_
) &
(
  run name name 0
  has "hardware name: not s5e5515"
  done_
) &
wait
# the init files, of a build without extras, with the root shell, with the debug kit
init() {
  what=$1
  shift
  X=$(cat "$@")
  S=$(cat $(ls -d "$@" | sed 's/[^/]*$//' | sort -u | sed 's/$/*.sh/') 2>/dev/null)
  e=
  for s in $(grep '^service' <<<"$X" | cut -d' ' -f2); do grep -qE "^ +start $s\$" <<<"$X" || [ $s = lpm ] || e="$e never started: $s"; done
  for s in $(grep -E '^ +start ' <<<"$X" | awk '{print $2}'); do grep -q "^service $s " <<<"$X" || [ $s = adbd ] || e="$e no such service: $s"; done
  while read -r f j; do
    F=$(ls $A/*/$f) && grep -qE "(^|[ ;])$j\)" $F || e="$e no job $j in $f"
  done < <(grep -hoE '/r930[a-z]+\.sh [a-z]+$' <<<"$X" | tr -d /)
  [ $(grep -E '^service' <<<"$X" | sort | uniq -d | wc -l) = 0 ] || e="$e double service"
  for d in $(grep -ho 'seclabel u:r:[a-z0-9]*' <<<"$X" | cut -d: -f3 | sort -u); do
    grep -qhx "(type $d)" $A/20-samsung-base/r930.cil $([ $what != normal ] && echo $A/80-root-shell/r930sh.cil) $([ $what = debug ] && echo $A/90-debug/r930dbg.cil) || e="$e no domain $d"
  done
  on=$(sed -n '/^on boot$/,/^$/p' <<<"$X" | grep -c 'setprop debug.r930.shell 1')
  if [ $what != normal ]; then
    # started by the switch only, one way each
    [ "$(sed -n '/^on property:debug.r930.shell=1$/,/^$/p' <<<"$X" | grep -c 'start r930sh$')" = 1 ] && [ $(grep -c 'start r930sh$' <<<"$X") = 1 ] || e="$e root shell not started by its switch alone"
    [ "$(sed -n '/^on property:debug.r930.shell=0$/,/^$/p' <<<"$X" | grep -c 'stop r930sh$')" = 1 ] || e="$e root shell not stopped by its switch"
    [ "$(sed -n '/^service r930sh /,/^$/p' <<<"$X" | grep -c '^    disabled$')" = 1 ] || e="$e root shell not off by itself"
    grep -q '^service r930sh /system/bin/nc -s 127.0.0.1 -p 2323 -L /system/bin/sh /system/etc/r930/shell.sh$' <<<"$X" || e="$e root shell reachable from outside"
  fi
  if [ $what = debug ]; then
    [ $on = 1 ] || e="$e root shell not after init.rc's on boot"
  else
    # nothing of the kit may be left in a build without it
    grep -q 'setprop debug.r930.shell' <<<"$X" && e="$e root shell switched on"
    grep -qE 'r930dbg|adb|wpa' < <(grep -v '^ *#' <<<"$X$S") && e="$e debug parts"
    [ $what = normal ] && grep -qE 'r930sh|shell_token' < <(grep -v '^ *#' <<<"$X$S") && e="$e root shell"
    grep -vE '^;' $A/20-samsung-base/r930.cil | grep -qE 'r930dbg|r930sh' && e="$e debug domain"
  fi
  [ -z "$e" ] && echo "PASS init files $what" || echo "FAIL init files $what:$e"
}
init normal $A/[1-7]*/*.rc
init shell $A/[1-8]*/*.rc
init debug $A/*/*.rc
