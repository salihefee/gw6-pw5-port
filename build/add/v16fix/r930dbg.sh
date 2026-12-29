#!/system/bin/sh
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

# SM-R930 port (v16): boot fixes and debugging aids. Each job is a service of its own in r930dbg.rc, started by an event; none runs on after the boot.
#   fw    answers "not found" for Samsung's optional Wi-Fi firmware until Android is up
#   log   start-up log on the cache partition, bounded; ends with the boot (service "end")
#   end   60 s after the boot: snapshot, stops the log and the rescue Wi-Fi
#   name  hardware name for the phone's app
#   wifi  rescue only: if Android has not booted after 6 minutes, joins the debug hotspot (10.42.0.9; name and password in /system/etc/r930/wpa.conf)
#         and keeps trying until Android has booted
#   lpm   charging while switched off: Samsung's charging screen, guarded
#   sh    listener of the root shell on 127.0.0.1:2323
# adb (5555): see r930dbg.rc
IP=10.42.0.9
CONF=/system/etc/r930/wpa.conf
T=/dev/r930log
C=/dev/r930cache
umask 022
mkdir -p $T
chmod 0755 $T # wpa_supplicant drops to uid wifi and must be able to reach its config
cd $T || exit 1

say() {
  echo "r930dbg: $*" >/dev/kmsg
  echo "$(date +%T) up=$(cut -d' ' -f1 /proc/uptime) $*" >>$T/net.txt
}
booted() { [ "$(getprop sys.boot_completed)" = 1 ]; }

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

# recovery/last_pdbg_<boot>_*: owned by system, so that a stock bug report includes them. At most 6 MB of kernel log and 16 MB of logcat;
# old boots go when less than 90 MB are free. The kernel's buffer still holds the lines from before this start.
P=
log() {
  mount_cache || {
    say "cache partition not mounted, no start-up log"; return 1
  }
  mkdir -p $C/recovery
  cd $C/recovery || return 1
  N=0
  for f in last_pdbg_*_net.txt; do
    k=${f#last_pdbg_}
    k=${k%_net.txt}
    [ "$k" -gt $N ] 2>/dev/null && N=$k
  done
  N=$((N + 1))
  k=1
  while [ $k -lt $((N - 1)) ]; do
    set -- $(df -k $C | tail -n 1)
    [ "${4:-0}" -ge 90000 ] && break
    rm -f last_pdbg_${k}_*
    k=$((k + 1))
  done
  P=last_pdbg_$N
  : >${P}_net.txt
  echo $P >$T/boot
  say "start-up log: $P"
  dmesg -w 2>/dev/null | head -c 6000000 >${P}_kmsg.txt &
  n=0
  while [ "$(getprop init.svc.logd)" != running ] && [ $n -lt 120 ]; do
    n=$((n + 1))
    sleep 1
  done
  exec logcat -b main,system,crash,events -v threadtime -r 4096 -n 3 -f ${P}_logcat.txt
}

end() {
  sleep 60
  setprop ctl.stop r930log
  [ -e $T/rescue ] || setprop ctl.stop r930wifi       # still waiting: not needed. A running rescue ends by itself and must finish handing Wi-Fi back
  [ -e $C/r930_lpm_tries ] && rm -f $C/r930_lpm_tries # a finished normal boot clears the charging screen's count
  P=$(cat $T/boot 2>/dev/null)
  [ -n "$P" ] && cd $C/recovery || return
  getprop >${P}_props.txt
  ps -A -o PID,PPID,S,WCHAN,NAME,LABEL >${P}_ps.txt
  say "start-up log ends"
  cp $T/net.txt ${P}_net.txt
  chown system:system ${P}_*
  chmod 0640 ${P}_*
  sync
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

# Rescue Wi-Fi. Samsung's supplicant without Android. Our supplicant registers as Android's ISupplicant service, so Android's is stopped first.
fw_supplicant() {
  [ "$(getprop init.svc.wpa_supplicant)" = running ] || [ "$(getprop init.svc.vendor.wpa_supplicant)" = running ]
}
wcli() { timeout 5 /vendor/bin/wpa_cli -p /data/vendor/wifi/wpa/sockets -i wlan0 "$@" 2>&1; }

# Left alone, Samsung's supplicant never scanned (v9), so ask for real scans until it's connected.
# carrier is no use here: this driver reports 1 without a connection.
connect() {
  ws=$(wcli status | sed -n 's/^wpa_state=//p')
  case "$ws" in
    COMPLETED | ASSOCIATING | ASSOCIATED | AUTHENTICATING | 4WAY_HANDSHAKE | GROUP_HANDSHAKE)
      kick=0; return
      ;;
  esac
  kick=$((kick + 1))
  [ $((kick % 5)) -eq 1 ] || return
  nk=$((nk + 1))
  if [ $nk -le 10 ]; then {
    echo "--- wpa status / networks"
    wcli status
    wcli list_networks
  } >>$T/net.txt; fi
  # our network missing (never loaded, or removed by Android's Wi-Fi service): load the config again
  wcli list_networks | grep -qw r930dbg || say "network missing, reconfigure=$(wcli reconfigure)"
  id=$(wcli list_networks | grep -w r930dbg | head -n 1 | cut -f1)
  a=$(wcli select_network ${id:-0})
  b=$(wcli scan)
  sleep 4
  say "state=${ws:-no-answer} select=$a scan=$b seen=$(wcli scan_results | grep -c :) ours=$(wcli scan_results | grep -cw r930dbg)"
}

wifi() {
  sleep 360
  booted && return
  : >$T/rescue
  say "android did not finish booting, rescue wifi"
  nk=0
  try=0
  while ! booted; do
    try=$((try + 1))
    # again before every try: Android's Wi-Fi may have started its own in the meantime
    setprop ctl.stop wpa_supplicant
    n=0
    while fw_supplicant && [ $n -lt 5 ]; do
      n=$((n + 1))
      sleep 1
    done
    ip link set wlan0 up
    cp $CONF $T/wpa.conf
    chown wifi:wifi $T/wpa.conf
    chmod 0600 $T/wpa.conf
    booted && break
    /vendor/bin/hw/wpa_supplicant -iwlan0 -Dnl80211 -c$T/wpa.conf >$T/wpa.log 2>&1 &
    o=$!
    kick=0
    ws=
    while ! booted && [ -d /proc/$o ]; do
      connect
      ip addr show dev wlan0 | grep -q "$IP/" || ip addr add $IP/24 dev wlan0
      ip rule show | grep -q '^100:' || ip rule add pref 100 from all lookup main # netd removes the default routing rules
      sleep 5
    done
    booted && break
    [ $try -le 10 ] && say "rescue wifi: supplicant ended (try $try), again in 15 s"
    sleep 15
  done
  # Android has booted after all: Wi-Fi is its own again
  [ -n "$o" ] && [ -d /proc/$o ] && kill $o
  ip addr del $IP/24 dev wlan0
  ip rule del pref 100
  for w in disabled enabled; do
    timeout 10 nsenter -t 1 -m -- /system/bin/cmd wifi set-wifi-enabled $w >/dev/null 2>&1
    sleep 3
  done
  say "android has booted late, rescue wifi ends"
  rm -f $T/rescue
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

case "$1" in
  fw) fwabort ;; log) log ;; end) end ;; name) hwname ;; wifi) wifi ;; lpm) lpm ;;
  sh) exec nc -s 127.0.0.1 -p 2323 -L /system/bin/sh /system/etc/r930/shell.sh ;;
  *)
    echo "usage: r930dbg.sh fw|log|end|name|wifi|lpm|sh"; exit 1
    ;;
esac
