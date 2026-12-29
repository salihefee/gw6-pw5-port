#!/system/bin/sh
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

# SM-R930 port: what this watch needs to start and charge. Each job is a service of its own in r930boot.rc, started by an event; none runs on
# after the boot.
#   fw     answers "not found" for Samsung's optional Wi-Fi firmware until Android is up
#   name   hardware name for the phone's app
#   lpm    charging while switched off: Samsung's charging screen, guarded
#   clear  a finished normal boot clears the charging screen's count
. /system/etc/r930/common.sh

# Samsung's Wi-Fi driver asks for optional files that don't exist. Until ueventd has finished booting
# nobody answers, and each request blocks networking for 60 s. Answer "not found" for those only.
fwabort() {
  n=0
  while [ $n -lt 900 ] && ! booted; do
    for d in /sys/class/firmware/wifi!*; do
      [ -e "$d/loading" ] || continue
      f=$(echo "${d##*/}" | tr '!' '/')
      [ -e "/vendor/firmware/$f" ] || [ -e "/odm/firmware/$f" ] && continue
      echo -1 >"$d/loading" 2>/dev/null && say "answered not-found for firmware $f"
    done
    n=$((n + 1))
    sleep 1
  done
}

# The phone's Pixel Watch app only accepts a watch whose ro.boot.hardware is a Pixel name. Booting needs
# Samsung's name, and init never changes a ro. property, so change it in the property memory once Android
# has booted. Layout (bionic prop_info): 4 bytes serial (top byte = length), 92 bytes value, name.
# Works on a copy first and stops at anything unexpected: a wrong write here could crash everything.
hw_bytes() { dd if="$1" bs=1 skip=$((o - 96)) count=18 2>/dev/null | od -An -tx1 | tr -d ' \n'; }
hw_edit() {
  printf godric_btwifi | dd of="$1" bs=1 seek=$((o - 92)) conv=notrunc 2>/dev/null
  printf '\015' | dd of="$1" bs=1 seek=$((o - 93)) conv=notrunc 2>/dev/null
}
hwname() {
  [ "$(getprop ro.boot.hardware)" = s5e5515 ] || {
    say "hardware name: not s5e5515, left alone"; return
  }
  pf=/dev/__properties__/$(getprop -Z ro.boot.hardware)
  a=$T/prop_a
  b=$T/prop_b
  cat "$pf" >$a && cp $a $b || {
    say "hardware name: can't read $pf"; return
  }
  # not grep -z: 7 s on the idle watch instead of 0.1 s, and most of the 85 to 115 s that this job took after a start of v15
  o=$(strings -t d $a | while read -r x y; do [ "$y" = ro.boot.hardware ] && echo $x; done)
  case "$o" in '' | *[!0-9]*)
    say "hardware name: entry not found ($o)"; return
    ;;
  esac
  [ "$(hw_bytes $a)" = 000000077335653535313500000000000000 ] || {
    say "hardware name: unexpected layout $(hw_bytes $a)"; return
  }
  hw_edit $b
  if [ "$(hw_bytes $b)" != 0000000d676f647269635f62747769666900 ] || [ "$(cmp -l $a $b 2>/dev/null | wc -l)" -ne 14 ] \
    || [ "$(wc -c <$a)" -ne "$(wc -c <$b)" ]; then
    say "hardware name: test on a copy failed, left alone"; return
  fi
  [ "$(hw_bytes "$pf")" = "$(hw_bytes $a)" ] || {
    say "hardware name: live value differs from the copy, left alone"; return
  }
  hw_edit "$pf"
  say "hardware name: now $(getprop ro.boot.hardware) (ro.hardware stays $(getprop ro.hardware))"
  rm -f $a $b
}

# Charging while switched off: Samsung's charging screen (lpm) is started from here, never by init alone, so
# that it can't trap the watch. The number of starts that did not survive 20 s is kept on the cache partition
# (a kernel crash restarts the watch, so it must be on flash, written BEFORE the start). After 6 of them lpm
# stays off; the watch then charges as without lpm. A finished normal boot clears the number.
F=$C/r930_lpm_tries
lpm_guard() {
  n=$(cat $F 2>/dev/null)
  case "$n" in '' | *[!0-9]*) n=0 ;; esac
  [ $n -lt 6 ] || {
    say "lpm: $n failed starts, left off"; return
  }
  echo $((n + 1)) >$F && sync
  [ "$(cat $F 2>/dev/null)" = $((n + 1)) ] || {
    say "lpm: can't keep the count, left off"; return
  }
  setprop ctl.start lpm
  sleep 3
  p=$(pidof lpm)
  say "lpm: started, pid ${p:-none}, try $((n + 1))"
  bad=0
  k=0
  while [ $k -lt 20 ]; do
    sleep 1
    k=$((k + 1))
    q=$(pidof lpm)
    # lpm switches the watch off when it leaves the charger: a clean end, not a failed start
    [ -n "$(getprop sys.powerctl)" ] && {
      echo 0 >$F
      sync; return
    }
    [ -n "$q" ] && [ "$q" = "$p" ] && continue
    [ -n "$q" ] && p=$q
    bad=$((bad + 1))
    [ $bad -ge 3 ] && {
      setprop ctl.stop lpm
      say "lpm: keeps ending, stopped"; return
    }
    sleep 6
    q=$(pidof lpm)
    [ -n "$q" ] && p=$q
  done
  echo 0 >$F
  sync
  say "lpm: runs"
}
lpm() {
  mount_cache || {
    say "lpm: no cache partition, left off"; return
  }
  n=0
  while ! grep -q ' /efs ' /proc/mounts && [ $n -lt 15 ]; do
    n=$((n + 1))
    sleep 1
  done
  lpm_guard
}

# The cache partition is mounted already if the debug kit writes its start-up log; else only for this.
clear_tries() {
  grep -q " $C " /proc/mounts && had=1 || had=
  mount_cache || return
  [ -e $F ] && rm -f $F
  [ -n "$had" ] || umount $C
}

case "$1" in
  fw) fwabort ;; name) hwname ;; lpm) lpm ;; clear) clear_tries ;;
  *)
    echo "usage: r930boot.sh fw|name|lpm|clear"; exit 1
    ;;
esac
