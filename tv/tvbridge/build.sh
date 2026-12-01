#!/bin/bash
# Builds TVBridge.apk without Gradle, signed with the AOSP *test* platform key.
# The TV's firmware is signed with that same public key (test-keys build), so the app is
# granted INJECT_EVENTS. The key is downloaded from AOSP on first build and is not committed.
# Usage: ./build.sh          (output: build/TVBridge.apk)
set -euo pipefail
cd "$(dirname "$0")"

SDK="${ANDROID_HOME:-$HOME/Library/Android/sdk}"
BT="$SDK/build-tools/34.0.0"
JAR="$SDK/platforms/android-34/android.jar"
# JDK 11: javac 21+ writes MethodParameters entries with null names that crash d8 8.2.
export JAVA_HOME="${BUILD_JDK:-/opt/homebrew/opt/openjdk@11/libexec/openjdk.jdk/Contents/Home}"
export PATH="$JAVA_HOME/bin:$PATH"
VERSION_CODE="${VERSION_CODE:-1}"
VERSION_NAME="${VERSION_NAME:-1.0}"
AOSP="https://android.googlesource.com/platform/build/+/refs/heads/main/target/product/security"
EXPECTED_CERT_SHA256="c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8"

mkdir -p keys
if [ ! -f keys/platform.pk8 ] || [ ! -f keys/platform.x509.pem ]; then
  echo "[0/5] fetching AOSP test platform key"
  curl -sSf "$AOSP/platform.pk8?format=TEXT" | base64 -d > keys/platform.pk8
  curl -sSf "$AOSP/platform.x509.pem?format=TEXT" | base64 -d > keys/platform.x509.pem
fi
got=$(openssl x509 -in keys/platform.x509.pem -noout -fingerprint -sha256 | cut -d= -f2 | tr -d ':' | tr 'A-F' 'a-f')
[ "$got" = "$EXPECTED_CERT_SHA256" ] || { echo "platform cert mismatch: $got"; exit 1; }

[ -f assets/icon.png ] || python3 make_icon.py

rm -rf build && mkdir -p build/gen build/classes

echo "[1/5] resources"
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -o build/base.apk -I "$JAR" --manifest AndroidManifest.xml -A assets \
  --java build/gen build/res.zip \
  --min-sdk-version 28 --target-sdk-version 34 \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME"

echo "[2/5] java"
javac -source 8 -target 8 -Xlint:-options -encoding UTF-8 \
  -classpath "$JAR" -d build/classes $(find src build/gen -name '*.java')

echo "[3/5] dex"
"$BT/d8" --lib "$JAR" --min-api 28 --release --output build $(find build/classes -name '*.class')

echo "[4/5] package"
cp build/base.apk build/unsigned.apk
(cd build && zip -q -j unsigned.apk classes.dex)
"$BT/zipalign" -f -p 4 build/unsigned.apk build/aligned.apk

echo "[5/5] sign (AOSP test platform key)"
"$BT/apksigner" sign --key keys/platform.pk8 --cert keys/platform.x509.pem \
  --out build/TVBridge.apk build/aligned.apk
ls -l build/TVBridge.apk
