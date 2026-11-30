#!/bin/bash
set -e
cd "$(dirname "$0")"
SDK=${SDK_ROOT:-$HOME/sdk/root}; BT=$SDK/build-tools/34.0.0; JAR=$SDK/platforms/android-34/android.jar
VC=${VC:-1}; VN=${VN:-1.0}
rm -rf out && mkdir -p out/res out/gen out/cls
$BT/aapt2 compile --dir res -o out/res
$BT/aapt2 link -o out/base.apk -I $JAR --manifest AndroidManifest.xml --min-sdk-version 26 --target-sdk-version 34 --version-code $VC --version-name $VN --java out/gen out/res/*.flat
javac -encoding UTF-8 -nowarn --release 8 -cp $JAR -d out/cls $(find src out/gen -name '*.java') 2>&1 
$BT/d8 --release --min-api 26 --lib $JAR --output out out/cls/com/temzit/books/*.class
cp out/base.apk out/unsigned.apk
(cd out && zip -q unsigned.apk classes.dex)
$BT/zipalign -f 4 out/unsigned.apk out/aligned.apk
$BT/apksigner sign --ks "$KS" --ks-pass pass:"$KSPASS" --key-pass pass:"$KSPASS" --ks-key-alias ${KS_ALIAS:-qari} --out out/Qari.apk out/aligned.apk
$BT/apksigner verify --print-certs out/Qari.apk | head -3
ls -la out/Qari.apk
