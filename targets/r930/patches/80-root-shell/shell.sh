# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

# SM-R930 port: root shell behind the listener r930sh; init's mount namespace if possible
exec 2>&1
umask 022
IFS= read -r k
[ -n "$k" ] && [ "$k" = "$(cat /system/etc/r930/shell_token)" ] || {
  echo denied; exit 1
}
nsenter -t 1 -m -- /system/bin/true && exec nsenter -t 1 -m -- /system/bin/sh -i
exec /system/bin/sh -i
