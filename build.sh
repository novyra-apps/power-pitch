#!/bin/bash
set -e
cd ~/pp
export JAVA_HOME=$(echo ~/jdk-17*) PATH=$(echo ~/jdk-17*)/bin:$PATH
SDK=~/android-sdk; BT=$SDK/build-tools/34.0.0; AJ=$SDK/platforms/android-34/android.jar
rm -rf out/apk && mkdir -p out/apk/classes out/apk/res
$BT/aapt2 compile --dir res -o out/apk/res.zip
$BT/aapt2 link -o out/apk/base.apk -I $AJ --manifest AndroidManifest.xml out/apk/res.zip --java out/apk/gen --min-sdk-version 24 --target-sdk-version 34
javac -encoding UTF-8 -source 8 -target 8 -bootclasspath $AJ -d out/apk/classes src/ppitch/*.java 2>&1 | grep -v -e '^Note' -e 'warning' || true
$BT/d8 --release --lib $AJ --min-api 24 --output out/apk out/apk/classes/ppitch/*.class
cd out/apk && cp base.apk unsigned.apk && zip -q -j unsigned.apk classes.dex && cd ../..
$BT/zipalign -f 4 out/apk/unsigned.apk out/apk/aligned.apk
# Sign with the shared Novyra Games release key (kept outside the repo; never generate a new one,
# a fresh key makes every future build unable to install over the previous one).
KS=${PP_KEYSTORE:-$HOME/work/novyra-games.keystore}
[ -f "$KS" ] || { echo "missing release keystore: $KS" >&2; exit 1; }
OUT=PowerPitch-v0.21.apk
$BT/apksigner sign --ks "$KS" --ks-pass pass:novyragames --key-pass pass:novyragames --out $OUT out/apk/aligned.apk
$BT/apksigner verify --print-certs $OUT | head -3 && ls -la $OUT
