#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"

SDK="${ANDROID_HOME:-$HOME/Android/Sdk}"
ANDROID_JAR="$(ls -1 "$SDK"/platforms/android-*/android.jar | sort -V | tail -n1)"
BT="$(ls -1d "$SDK"/build-tools/* | sort -V | tail -n1)"

rm -rf build/stubs/* build/classes/* build/dex/* build/*.apk
mkdir -p build/stubs build/classes build/dex

javac -source 11 -target 11 -d build/stubs $(find stubs -name '*.java')
javac -source 11 -target 11 -cp "$ANDROID_JAR:build/stubs" -d build/classes $(find src -name '*.java')
"$BT/d8" --min-api 29 --lib "$ANDROID_JAR" --output build/dex $(find build/classes -name '*.class')

"$BT/aapt" package -f -M AndroidManifest.xml -S res -A assets -I "$ANDROID_JAR" -F build/unsigned.apk
(cd build/dex && "$BT/aapt" add ../unsigned.apk classes.dex)
"$BT/zipalign" -f 4 build/unsigned.apk build/aligned.apk

if [ ! -f build/debug.keystore ]; then
  keytool -genkeypair -v -keystore build/debug.keystore -storepass android -alias androiddebugkey \
    -keypass android -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=QuestImmich"
fi

"$BT/apksigner" sign --ks build/debug.keystore --ks-pass pass:android --out QuestImmich.apk build/aligned.apk
echo "BUILT: $(pwd)/QuestImmich.apk"
