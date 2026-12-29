#!/bin/bash
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

# Laptop: the three helper programs for the watch (wrist, nights and sensor chip, touch chip)
cd "$(dirname "$0")/../.."
C=$(ls -d ~/Android/Sdk/ndk/28*/toolchains/llvm/prebuilt/linux-x86_64/bin | tail -1)/armv7a-linux-androideabi33-clang
F="-O2 -Wall -Wextra -Wno-unused-parameter -s"
$C $F -o src/hr_keep/hrkeep src/hr_keep/hrkeep.c -landroid -llog && $C $F -o src/bridge/auto/r930night src/bridge/auto/r930night.c -lbinder_ndk && $C $F -o src/devstate/r930touch src/devstate/r930touch.c -llog && sha256sum src/hr_keep/hrkeep src/bridge/auto/r930night src/devstate/r930touch
