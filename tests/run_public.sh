#!/bin/bash
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

# The tests that need no firmware, no watch and no recordings: a C compiler, Java 17 or newer, Python 3. usage: run_public.sh <new work dir>
set -u
mkdir "${1:?usage: run_public.sh <new work dir>}" || exit 1
W=$(cd "$1" && pwd)
cd "$(dirname "$0")/.." || exit 1
S=src/bridge/shim
hub() {
  mkdir $W/hub
  javac -encoding UTF-8 --release 17 -nowarn -Xlint:-options -d $W/hub $(find $S/test/hub $S/stubs/android/hardware/contexthub -name '*.java') $S/java/com/android/clockwork/healthservices/R930Hub.java 2>$W/hub.log && java -cp $W/hub com.android.clockwork.healthservices.H $W/hubdata
}
nights() { cc -DSIM -g -O1 -fsanitize=address,undefined -w -o $W/sim src/bridge/auto/r930night.c -lpthread && python3 -I src/bridge/auto/test/nights.py $W/sim $W/nightsdata; }
bedtime() { python3 -I src/bridge/auto/test/bedtime.py $W/bed; }
touch_() { bash src/devstate/test/run.sh $W/touch; }
boot() { for b in start lpm name; do bash tests/boot/$b.sh $W/boot_$b || return; done; }
for t in hub nights bedtime touch_ boot; do (
  $t >$W/$t.txt 2>&1
  echo $? >$W/$t.rc
) & done
wait
bad=0
for t in hub nights bedtime touch_ boot; do
  p=$(grep -c '^PASS' $W/$t.txt)
  f=$(grep -c '^FAIL' $W/$t.txt)
  r=$(cat $W/$t.rc)
  [ $f = 0 ] && [ $r = 0 ] && [ $p -gt 0 ] || {
    bad=1
    grep -m5 -E '^FAIL|rror' $W/$t.txt
  }
  echo "${t%_}: $p passed, $f failed, exit code $r"
done; exit $bad
