#!/bin/bash
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

# Builds the offload test files into odm/. Nothing here touches the watch.
set -e
cd "$(dirname "$0")"
P=..
NDK=$(ls -d ~/Android/Sdk/ndk/28*/toolchains/llvm/prebuilt/linux-x86_64)
N=vendor.samsung.hardware.bluetooth.audio-impl.so
$NDK/bin/armv7a-linux-androideabi33-clang -O2 -Wall -Wextra -Werror -fvisibility=hidden -shared -s -o odm/lib/$N src/wrap.c -Wl,-soname,$N -Wl,-z,defs \
  odm/lib/android.hardware.bluetooth.audio-impl.so -Wl,--allow-shlib-undefined -lbinder_ndk -llog -ldl
python3 -I - <<'P'
import re
# 1. driver: open the offload path on connect without Samsung's private format flag
d=bytearray(open('../../firmware/samsung/x/vendor/lib/libaudioproxy2.so','rb').read()); o=0x28370-0x1000
assert d[o-2:o+4]==bytes.fromhex('b00238d5207b'), d[o-2:o+4].hex()
d[o:o+2]=bytes.fromhex('00bf'); open('odm/lib/libaudioproxy2.so','wb').write(d)
# 2. routing: stock file, absolute includes, SBC and AAC marked as offloadable
t=open('../../firmware/samsung/x/vendor/etc/audio_policy_configuration_base.xml').read()
t,n=re.subn(r'(<devicePort tagName="BT A2DP [^>]*?role="sink")>',r'\1 encodedFormats="AUDIO_FORMAT_SBC AUDIO_FORMAT_AAC">',t); assert n==3,n
t,n=re.subn(r'(xi:include href=")(?!/)',r'\1/vendor/etc/',t); assert n==5,n
open('odm/etc/audio_policy_configuration.xml','w').write(t)
P
