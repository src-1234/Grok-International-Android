#!/usr/bin/env bash
# 纯命令行构建（不依赖 Gradle）：aapt2 -> javac -> d8 -> zipalign -> apksigner
set -e

SDK=${ANDROID_SDK_ROOT:-$HOME/android-sdk}
BT="$SDK/build-tools/34.0.0"
AJAR="$SDK/platforms/android-34/android.jar"
ROOT="$(cd "$(dirname "$0")" && pwd)"
SRC="$ROOT/app/src/main"
OUT="$ROOT/build"

rm -rf "$OUT"
mkdir -p "$OUT/gen" "$OUT/classes" "$OUT/dex"

"$BT/aapt2" compile --dir "$SRC/res" -o "$OUT/res.zip"
"$BT/aapt2" link -o "$OUT/app.raw.apk" -I "$AJAR" \
  --manifest "$SRC/AndroidManifest.xml" -R "$OUT/res.zip" --java "$OUT/gen" \
  --min-sdk-version 21 --target-sdk-version 34 --version-code 1 --version-name 1.0 --auto-add-overlay

find "$SRC/java" "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
javac -nowarn -source 8 -target 8 -bootclasspath "$AJAR" -classpath "$AJAR" -d "$OUT/classes" @"$OUT/sources.txt"

find "$OUT/classes" -name '*.class' > "$OUT/classes.txt"
"$BT/d8" --lib "$AJAR" --min-api 21 --release --output "$OUT/dex" @"$OUT/classes.txt"

cp "$OUT/app.raw.apk" "$OUT/app.unsigned.apk"
(cd "$OUT/dex" && zip -q -X "$OUT/app.unsigned.apk" classes.dex)
"$BT/zipalign" -f 4 "$OUT/app.unsigned.apk" "$OUT/app.aligned.apk"

KS="$ROOT/signing/grok-release.jks"
if [ ! -f "$KS" ]; then
  mkdir -p "$ROOT/signing"
  keytool -genkeypair -v -keystore "$KS" -alias grok -keyalg RSA -keysize 2048 -validity 10950 \
    -storepass grok2026 -keypass grok2026 -dname "CN=Grok Intl, OU=Mobile, O=Grok, L=Singapore, C=SG"
fi

"$BT/apksigner" sign --ks "$KS" --ks-key-alias grok --ks-pass pass:grok2026 --key-pass pass:grok2026 \
  --v1-signing-enabled true --v2-signing-enabled true --out "$ROOT/Grok-1.0.apk" "$OUT/app.aligned.apk"

ls -lh "$ROOT/Grok-1.0.apk"
