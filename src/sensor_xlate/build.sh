#!/bin/bash
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

# Builds out/sensors.r930.so. Nothing here touches the watch.
set -e
cd "$(dirname "$0")"
NDK=$(ls -d ~/Android/Sdk/ndk/28*/toolchains/llvm/prebuilt/linux-x86_64)
$NDK/bin/armv7a-linux-androideabi33-clang -O2 -Wall -Wextra -Werror -fvisibility=hidden -shared -s -o out/sensors.r930.so src/xlate.c -Wl,-soname,sensors.r930.so -Wl,-z,defs -llog -ldl
echo sensors.r930.so >out/hals.conf
ls -l out
sha256sum out/sensors.r930.so
