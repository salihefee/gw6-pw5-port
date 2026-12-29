# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

cd "$(dirname "$0")" && ~/Android/Sdk/ndk/28.2.13676358/toolchains/llvm/prebuilt/linux-x86_64/bin/armv7a-linux-androideabi33-clang -O2 -Wall -Wextra -Wno-unused-parameter -s -o hrkeep hrkeep.c -landroid -llog
