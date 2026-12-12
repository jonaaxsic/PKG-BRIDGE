#!/usr/bin/env bash
set -e
cd "$(dirname "$0")"
if [ -x ./gradlew ]; then G=./gradlew; else G=gradle; fi
$G assembleRelease
cp app/build/outputs/apk/release/app-release.apk PKG-BRIDGE-V1.0.1.apk
echo "Listo: PKG-BRIDGE-V1.0.1.apk"
