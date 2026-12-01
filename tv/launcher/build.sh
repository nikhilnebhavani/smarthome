#!/bin/bash
# Builds SmartHome.apk without Gradle: aapt2 -> javac -> d8 -> zipalign -> apksigner.
# Usage: ./build.sh            (output: build/SmartHome.apk)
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

rm -rf build && mkdir -p build/gen build/classes

echo "[1/5] resources"
"$BT/aapt2" compile --dir res -o build/res.zip
"$BT/aapt2" link -o build/base.apk -I "$JAR" --manifest AndroidManifest.xml \
  --java build/gen build/res.zip \
  --min-sdk-version 26 --target-sdk-version 34 \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME"

echo "[2/5] java"
"$JAVA_HOME/bin/javac" -source 8 -target 8 -Xlint:-options -encoding UTF-8 \
  -classpath "$JAR" -d build/classes \
  $(find src build/gen -name '*.java')

echo "[3/5] dex"
"$BT/d8" --lib "$JAR" --min-api 26 --release --output build $(find build/classes -name '*.class')

echo "[4/5] package"
cp build/base.apk build/unsigned.apk
(cd build && zip -q -j unsigned.apk classes.dex)
"$BT/zipalign" -f -p 4 build/unsigned.apk build/aligned.apk

echo "[5/5] sign"
# Local self-signed key. Keep launcher.keystore: updates must be signed with the same key.
if [ ! -f launcher.keystore ]; then
  "$JAVA_HOME/bin/keytool" -genkeypair -keystore launcher.keystore -alias launcher \
    -keyalg RSA -keysize 2048 -validity 10000 -storepass android -keypass android \
    -dname "CN=Smart Home Launcher" >/dev/null 2>&1
fi
"$BT/apksigner" sign --ks launcher.keystore --ks-pass pass:android --key-pass pass:android \
  --out build/SmartHome.apk build/aligned.apk

ls -l build/SmartHome.apk
