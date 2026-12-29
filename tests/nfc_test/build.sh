#!/bin/bash
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

# Builds and tests r930tag.apk. Usage: bash tests/nfc_test/build.sh <new work dir>
set -e
H=$(cd "$(dirname "$0")" && pwd)
W=$1
mkdir "$W"
B=~/Android/Sdk/build-tools/36.0.0
J=$(ls -d ~/Android/Sdk/platforms/*/android.jar | sort -V | tail -1)
javac -encoding UTF-8 -d $W/t $H/src/r930/tag/Tag.java $H/test/T.java
java -cp $W/t r930.tag.T
$B/aapt2 compile --dir $H/res -o $W/res.zip
$B/aapt2 link -I $J --manifest $H/AndroidManifest.xml -o $W/a.apk $W/res.zip
javac -encoding UTF-8 -nowarn -source 11 -target 11 -cp $J -d $W/c $H/src/r930/tag/*.java 2>&1 | grep -v warning || true
$B/d8 --min-api 30 --release --lib $J --output $W $W/c/r930/tag/*.class
(
  cd $W
  python3 -I -c "import zipfile; zipfile.ZipFile('a.apk','a').write('classes.dex')"
)
$B/zipalign -f 4 $W/a.apk $W/b.apk
[ -f $H/test.keystore ] || keytool -genkeypair -keystore $H/test.keystore -storepass android -keypass android -alias t -dname CN=test -keyalg RSA -validity 10000 2>/dev/null
$B/apksigner sign --ks $H/test.keystore --ks-pass pass:android --out $H/r930tag.apk $W/b.apk
$B/apksigner verify -v $H/r930tag.apk | head -3
$B/aapt2 dump badging $H/r930tag.apk | grep -E "^package|launchable|uses-perm"
ls -l $H/r930tag.apk
