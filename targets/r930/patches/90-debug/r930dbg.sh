#!/system/bin/sh
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

# SM-R930 port: debug kit, only in builds made with --debug. Each job is a service of its own in r930dbg.rc, started by an event; none runs on
# after the boot except the root shell's listener, which only waits.
#   log   start-up log on the cache partition, bounded; ends with the boot (service "end")
#   end   60 s after the boot: snapshot, stops the log and the rescue Wi-Fi
#   wifi  rescue only: if Android has not booted after 6 minutes, joins the debug hotspot (10.42.0.9; name and password in /system/etc/r930/wpa.conf)
#         and keeps trying until Android has booted
#   sh    listener of the root shell on 127.0.0.1:2323
# adb (5555): see r930dbg.rc
IP=10.42.0.9
CONF=/system/etc/r930/wpa.conf
. /system/etc/r930/common.sh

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
  [ -e $T/rescue ] || setprop ctl.stop r930wifi # still waiting: not needed. A running rescue ends by itself and must finish handing Wi-Fi back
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

case "$1" in
  log) log ;; end) end ;; wifi) wifi ;;
  sh) exec nc -s 127.0.0.1 -p 2323 -L /system/bin/sh /system/etc/r930/shell.sh ;;
  *)
    echo "usage: r930dbg.sh log|end|wifi|sh"; exit 1
    ;;
esac
