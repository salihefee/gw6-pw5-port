#!/bin/bash
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

# Watch over Wi-Fi. w.sh push <local...> <remote dir> | w.sh root on|off | w.sh run <seconds> '<root command>'   (address: W=ip, default below, or
# R930_DEV=<name in adb devices> with wireless debugging). "run" needs "root on" first, once after each start of the watch.
W=${W:-192.168.1.216}
export R930_DEV=${R930_DEV:-$W:5555}
T=$(cd "$(dirname "$0")" && pwd)
for i in 1 2 3 4 5 6; do
  adb -s $R930_DEV shell true >/dev/null 2>&1 && break
  adb disconnect $R930_DEV >/dev/null 2>&1
  timeout 5 adb connect $R930_DEV >/dev/null 2>&1
  [ $i = 6 ] && {
    echo "watch not reachable"; exit 1
  }
  sleep 1
done
case $1 in
  push)
    shift
    d=${!#}
    adb -s $R930_DEV shell mkdir -p "$d"
    adb -s $R930_DEV push "${@:1:$#-1}" "$d/"
    ;;
  root) adb -s $R930_DEV shell setprop debug.r930.shell $([ "$2" = on ] && echo 1 || echo 0) ;;
  run) timeout $(($2 + 15)) python3 "$T/rsh.py" "$2" "$3" | tr -d '\r' ;;
esac
