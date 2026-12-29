#!/bin/bash
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

# usage: flash_fast.sh <package.tar.md5> <log>    Waits for the watch's download network, joins it with Wi-Fi power saving off, flashes.
cd "$(dirname "$0")"
P=$(realpath "$1")
exec >"$2" 2>&1
C=r930flash
python3 -I -u netodin_fast.py --ap "$P" &
F=$!
clean() {
  nmcli connection down $C
  nmcli connection delete $C
} >/dev/null 2>&1
trap 'clean' EXIT
clean
for i in $(seq 40); do
  ss -ltn | grep -q :13579 && break
  kill -0 $F 2>/dev/null || {
    echo "sender ended before the watch came"; exit 1
  }
  sleep 1
done
echo "WAITING for the watch's network"
end=$((SECONDS + 2700))
joined=
while kill -0 $F 2>/dev/null; do
  if [ -z "$joined" ]; then
    [ $SECONDS -gt $end ] && {
      echo "TIMEOUT: watch network not seen"
      kill $F; exit 1
    }
    N=$(nmcli -t -f SSID,SIGNAL device wifi list ifname wlan0 --rescan yes 2>/dev/null | grep '^SM-R930-' | sort -t: -k2 -nr | head -1 | cut -d: -f1)
    if [ -n "$N" ]; then
      clean
      nmcli connection add type wifi con-name $C ifname wlan0 ssid "$N" connection.autoconnect no 802-11-wireless.powersave 2 ipv4.never-default yes ipv6.method disabled >/dev/null
      nmcli --wait 25 connection up $C && joined=1 && {
        echo "JOINED $N"
        iw dev wlan0 get power_save
        iw dev wlan0 link | grep -E 'signal|tx bitrate|freq'
      }
    fi
  elif ! nmcli -t -f NAME connection show --active | grep -qx $C; then
    echo "network lost, joining again"
    joined=
  fi
  sleep 3
done
wait $F
R=$?
echo "SENDER ENDED WITH $R"; exit $R
