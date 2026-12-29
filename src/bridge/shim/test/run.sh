#!/bin/bash
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

# tests of the shim source + build + reference check, in parallel
X=${1:?usage: run.sh <work dir>}
mkdir -p $X/sleep/c $X/sleep/o
Q=$(
  cd "$(dirname "$0")/../../../.."
  pwd
)
P=${R930_DATA:-$Q}
cd $Q/src/bridge/shim # Q: the tree this script lies in, P: data
rm -rf $X/tc3
mkdir -p $X/tc3
AJ=$(ls ~/Android/Sdk/platforms/*/android.jar | head -1) # after our stand-ins, for what R930State needs
javac -encoding UTF-8 -source 11 -target 11 -nowarn -cp $AJ -d $X/tc3 java/com/android/clockwork/healthservices/*.java ../sleep/java/com/android/clockwork/healthservices/*.java ../spo2/java/com/android/clockwork/healthservices/*.java $(find test/src -name "*.java") $(find stubs -name "*.java" | grep -vE "SystemProperties|HealthService\.java|BackgroundThread") 2>&1 | grep -vE "^Note|warning"
javac -encoding UTF-8 --release 11 -nowarn -d $X/sleep/c java/com/android/clockwork/healthservices/R930Heart.java $(find stubs/com/google/android -name "*.java") ../sleep/java/com/android/clockwork/healthservices/*.java ../sleep/test/*.java 2>&1 | grep -v "^Note"
java -cp $X/sleep/c com.android.clockwork.healthservices.Sleep $P/logs/diag19/night/nd/n01.bin $X/sleep/o $P/logs/diag22/heart.txt
(
  java -cp $X/tc3:$AJ com.android.clockwork.healthservices.T >$X/t.txt 2>&1
  grep -E "FAIL|Exception|passed" $X/t.txt
) &
(
  java -cp $X/tc3:$AJ com.android.clockwork.healthservices.S $P/logs/diag21/night.bin $X/sleep/o/sleep.bin >$X/s.txt 2>&1
  grep -E "FAIL|Exception|passed" $X/s.txt
) &
(
  rm -rf $X/b3 $X/v3.jar
  rm -f $X/check.txt
  A=$Q/src/power/aod
  python3 -I $A/build.py $P/research/gap/live/wear-service.jar $X/v3.jar $X/b3 >$X/b.txt 2>&1
  tail -1 $X/b.txt
  python3 -I $A/check.py $P/src/bridge/shim/v18_before/wear-service.jar $X/v3.jar $X/b3 | tail -30
) &
(
  java -cp $X/tc3:$AJ com.android.clockwork.healthservices.L >$X/l.txt 2>&1
  grep -E "FAIL|Exception|passed" $X/l.txt
) &
(
  java -cp $X/tc3:$AJ com.android.clockwork.healthservices.G >$X/g.txt 2>&1
  grep -E "FAIL|Exception|passed" $X/g.txt
) &
(
  java -cp $X/tc3:$AJ com.android.clockwork.healthservices.D $P/logs/diag19/night/nd/n01.bin >$X/d.txt 2>&1
  grep -E "FAIL|Exception|passed" $X/d.txt
) &
# saver, Bedtime, battery age and heat limit: own stand-ins, the real R930State and R930Age
(
  rm -rf $X/tc4 $X/age
  mkdir -p $X/tc4 $X/age
  javac -encoding UTF-8 --release 17 -nowarn -Xlint:-options -d $X/tc4 $(find test/state -name "*.java") java/com/android/clockwork/healthservices/R930State.java java/com/android/clockwork/healthservices/R930Water.java java/com/android/clockwork/healthservices/R930Age.java java/com/android/clockwork/healthservices/R930Heat.java 2>&1 | grep -v "^Note"
  java -cp $X/tc4 com.android.clockwork.healthservices.A $X/age >$X/a.txt 2>&1
  grep -E "FAIL|Exception|passed" $X/a.txt
  java -cp $X/tc4 com.android.clockwork.healthservices.B $X/heat $Q/src/bright/display_id_4633128672291735937.xml >$X/h.txt 2>&1
  grep -E "FAIL|Exception|passed" $X/h.txt
  java -cp $X/tc4 com.android.clockwork.healthservices.W >$X/w.txt 2>&1
  grep -E "FAIL|Exception|passed" $X/w.txt
) &
# automatic Bedtime: the hub that R930Hub.java stands in for, and the recorder's side of it
(
  rm -rf $X/tc5 $X/hub
  mkdir -p $X/tc5
  javac -encoding UTF-8 --release 17 -nowarn -Xlint:-options -d $X/tc5 $(find test/hub stubs/android/hardware/contexthub -name "*.java") java/com/android/clockwork/healthservices/R930Hub.java 2>&1 | grep -v "^Note"
  java -cp $X/tc5 com.android.clockwork.healthservices.H $X/hub >$X/hub.txt 2>&1
  grep -E "FAIL|Exception|passed" $X/hub.txt
) &
(
  rm -rf $X/bed
  python3 -I ../auto/test/bedtime.py $X/bed >$X/bed.txt 2>&1
  grep -E "FAIL|Error|passed" $X/bed.txt
) &
# the recorder on the laptop, fed with the real packets of the first night, then the automatic conversion and sending
(
  rm -rf $X/play
  mkdir -p $X/play/hand
  printf '\007' >$X/play/hand/want
  cc -DSIM -g -O1 -fsanitize=address,undefined -w -o $X/nightsim ../auto/r930night.c -lpthread
  printf '60 play 0\n61 wake 0\n9000 end 0\n' >$X/play/s.txt
  ASAN_OPTIONS=detect_leaks=0 SIM_FILE=$X/play/s.txt SIM_REC=$P/logs/diag19/night/nd/n01.bin SIM_WALL=1798345320000 SIM_SPEED=6000 SIM_SHIM=$X/play/hand $X/nightsim $X/play $X/play/hand >$X/play/log.txt 2>&1
  tail -4 $X/play/log.txt
  java -cp $X/tc3:$AJ com.android.clockwork.healthservices.N $(ls $X/play/hand/*.sent) $P/logs/diag21/sleep.bin $X/play $P/logs/diag41/20261228-020949.night >$X/n.txt 2>&1
  grep -E "FAIL|Exception|passed|^--" $X/n.txt | head -40
) &
wait
