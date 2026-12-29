#!/bin/bash
# Builds HatTrick-<version>.apk without Gradle.
#
# Needs: JDK 17 (JAVA_HOME, or javac on PATH) and an Android SDK with the
# android-35 platform and build-tools 35 (aapt2, d8, zipalign, apksigner).
#
# Everything is read from the environment, nothing is machine-specific:
#   ANDROID_HOME         SDK root (falls back to ANDROID_SDK_ROOT, then ~/Android/Sdk)
#   ANDROID_JAR          explicit android.jar (default: $ANDROID_HOME/platforms/*/android.jar, newest)
#   ANDROID_BUILD_TOOLS  explicit build-tools dir (default: $ANDROID_HOME/build-tools/*/, newest)
#   PP_KEYSTORE          release keystore (default: ~/work/novyra-games.keystore).
#                        Without it the APK is still built, just unsigned.
#   PP_KEYSTORE_PASS     keystore and key password (required when signing; no default)
set -e
cd "$(dirname "$0")"

if [ -n "$JAVA_HOME" ] && [ -x "$JAVA_HOME/bin/javac" ]; then
  export PATH="$JAVA_HOME/bin:$PATH"
elif ! command -v javac >/dev/null 2>&1; then
  echo "error: no JDK found. Set JAVA_HOME to a JDK 17, or put javac on PATH." >&2; exit 1
fi

SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
AJ="${ANDROID_JAR:-}"
[ -n "$AJ" ] || AJ=$(ls -1 "$SDK"/platforms/*/android.jar 2>/dev/null | sort -V | tail -1)
if [ -z "$AJ" ] || [ ! -f "$AJ" ]; then
  echo "error: android.jar not found. Set ANDROID_HOME to your SDK root (looked in $SDK/platforms/*/android.jar) or set ANDROID_JAR." >&2; exit 1
fi
BT="${ANDROID_BUILD_TOOLS:-}"
[ -n "$BT" ] || BT=$(ls -1d "$SDK"/build-tools/*/ 2>/dev/null | sort -V | tail -1)
BT="${BT%/}"
if [ -z "$BT" ] || [ ! -x "$BT/aapt2" ]; then
  echo "error: build-tools not found. Set ANDROID_BUILD_TOOLS, or install build-tools 35 under $SDK/build-tools." >&2; exit 1
fi
echo "android.jar: $AJ"
echo "build-tools: $BT"

rm -rf out/apk && mkdir -p out/apk/classes out/apk/res
"$BT/aapt2" compile --dir res -o out/apk/res.zip
"$BT/aapt2" link -o out/apk/base.apk -I "$AJ" --manifest AndroidManifest.xml -A assets out/apk/res.zip --java out/apk/gen --min-sdk-version 24 --target-sdk-version 34
# A compile error must stop the build: shipping the previous classes.dex from a stale
# out/apk tree would hide it. Only warnings and the bootclasspath note are filtered.
javac_log=$(mktemp)
if ! javac -encoding UTF-8 -source 8 -target 8 -bootclasspath "$AJ" -d out/apk/classes src/ppitch/*.java > "$javac_log" 2>&1; then
  grep -v -e '^Note' -e 'warning' "$javac_log" >&2 || true
  rm -f "$javac_log"
  echo "error: the game did not compile" >&2
  exit 1
fi
rm -f "$javac_log"
"$BT/d8" --release --lib "$AJ" --min-api 24 --output out/apk out/apk/classes/ppitch/*.class
(cd out/apk && cp base.apk unsigned.apk && zip -q -j unsigned.apk classes.dex)
"$BT/zipalign" -f 4 out/apk/unsigned.apk out/apk/aligned.apk

VER=$(grep -o 'versionName="[^"]*"' AndroidManifest.xml | head -1 | cut -d'"' -f2)
OUT=HatTrick-v$VER.apk
KS="${PP_KEYSTORE:-$HOME/work/novyra-games.keystore}"
PASS="${PP_KEYSTORE_PASS:?set PP_KEYSTORE_PASS to sign}"
if [ -f "$KS" ]; then
  "$BT/apksigner" sign --ks "$KS" --ks-pass "pass:$PASS" --key-pass "pass:$PASS" --out "$OUT" out/apk/aligned.apk
  "$BT/apksigner" verify --print-certs "$OUT" | head -3
else
  cp out/apk/aligned.apk "$OUT"
  echo "warning: no keystore at $KS - built $OUT UNSIGNED. Set PP_KEYSTORE to sign it."
fi
ls -la "$OUT"
