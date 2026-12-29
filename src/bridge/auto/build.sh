#!/bin/bash
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

# Laptop: recorder for the watch, its checksum into install.sh; the shim's jar comes from src/bridge/shim/build.py
cd "$(dirname "$0")"
C=$(ls -d ~/Android/Sdk/ndk/28*/toolchains/llvm/prebuilt/linux-x86_64/bin)/armv7a-linux-androideabi33-clang
$C -O2 -Wall -Wextra -Wno-unused-parameter -s -o r930night r930night.c -lbinder_ndk && sed -i "s/N=[0-9a-f]\{64\}/N=$(sha256sum r930night | cut -c1-64)/" install.sh && sha256sum r930night
