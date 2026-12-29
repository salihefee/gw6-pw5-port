#!/bin/bash
# Copyright (C) 2026 Salih Efe Ergür
# SPDX-License-Identifier: GPL-3.0-only

# Laptop: the touch bezel app, tested and signed. Needs Gradle 9.9 (or its path in GRADLE), Java 21
# and, the first time, the internet.
#   install:  adb install -r <new apk>
#   allow it (only if it is not part of the system): adb shell pm grant r930.bezel android.permission.WRITE_SECURE_SETTINGS
# Does something only on a system whose r930touch knows the touch bezel.
set -e
apk=$(realpath -m "${1:?usage: build.sh <new apk>}")
cd "$(dirname "$0")"
sdk=${ANDROID_HOME:-$HOME/Android/Sdk}
export ANDROID_HOME=$sdk JAVA_HOME=${JAVA_HOME:-/usr/lib/jvm/java-21-openjdk}
keys=$PWD/../../secrets/bezel_app.jks
if [ ! -e "$keys" ]; then
  mkdir -p -m 700 "$(dirname "$keys")"
  keytool -genkeypair -keystore "$keys" -storepass android -alias bezel -keyalg RSA -keysize 2048 \
    -validity 20000 -dname CN=r930.bezel
  chmod 600 "$keys"
fi
"${GRADLE:-gradle}" --console=plain -q assembleRelease testDebugUnitTest
tools=$(ls -d "$sdk"/build-tools/* | sort -V | tail -1)
"$tools/apksigner" sign --ks "$keys" --ks-pass pass:android --out "$apk" \
  app/build/outputs/apk/release/app-release-unsigned.apk
rm -f "$apk.idsig"
ls -l "$apk"
