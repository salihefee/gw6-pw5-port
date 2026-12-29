#!/bin/bash
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

# Builds sensortest.apk (heart rate, steps, light, pressure, on-wrist, GPS). usage: bash build.sh
set -e
cd "$(dirname "$0")"
BT=~/Android/Sdk/build-tools/36.0.0
J=~/Android/Sdk/platforms/android-37.0/android.jar
mkdir -p out/c out/d
$BT/aapt2 link -o out/base.apk --manifest AndroidManifest.xml -I $J
javac -encoding UTF-8 -nowarn --release 11 -cp $J -d out/c src/local/sensortest/*.java
$BT/d8 --min-api 33 --lib $J --output out/d out/c/local/sensortest/*.class
cp out/base.apk out/u.apk
python3 -I -c "import zipfile; zipfile.ZipFile('out/u.apk','a',zipfile.ZIP_DEFLATED).write('out/d/classes.dex','classes.dex')"
$BT/zipalign -f 4 out/u.apk out/a.apk
$BT/apksigner sign --ks out/test.jks --ks-pass pass:android --out sensortest.apk out/a.apk 2>/dev/null
unzip -l sensortest.apk | grep -q classes.dex && echo "built sensortest.apk"
