#!/bin/bash
cd "$(dirname "$0")"
C=$(ls -d ~/Android/Sdk/ndk/28*/toolchains/llvm/prebuilt/linux-x86_64/bin)/armv7a-linux-androideabi33-clang
$C -O2 -Wall -Wextra -Wno-unused-parameter -s -o ptest ptest.c -lbinder_ndk && cc -DSIM -O2 -Wall -Wextra -Wno-unused-parameter -o ptest.sim ptest.c && ls -la ptest
