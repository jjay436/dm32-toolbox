#!/usr/bin/env bash
set -e
cd "$(dirname "$0")"
BT=/home/user/dm32build/bt34/android-14
JDK=/home/user/dm32build/jdk17/bin
ANDROID_JAR=/home/user/dm32build/sdk/platforms/android-35/android.jar
USB=/home/user/dm32build/usbserial/classes.jar
OUT=build
rm -rf $OUT && mkdir -p $OUT/res $OUT/classes

$BT/aapt2 compile --dir res -o $OUT/res.zip
$BT/aapt2 link -o $OUT/base.apk \
  -I "$ANDROID_JAR" \
  --manifest AndroidManifest.xml \
  -A assets \
  --min-sdk-version 21 --target-sdk-version 33 \
  -R $OUT/res.zip --auto-add-overlay

$JDK/javac -encoding UTF-8 -source 8 -target 8 -nowarn \
  -classpath "$ANDROID_JAR:$USB" \
  -d $OUT/classes src/com/dm32/toolbox/*.java

# 注意：usbserial 的 jar 必须当「程序输入」打进 dex；写成 --classpath 只会参与编译、不会进包，
# 装到手机上就会 NoClassDefFoundError: UsbSerialProber
$BT/d8 --release --min-api 21 --lib "$ANDROID_JAR" \
  --output $OUT $(find $OUT/classes -name '*.class') "$USB"

cd $OUT
cp base.apk unsigned.apk
zip -q -j unsigned.apk classes.dex
cd ..
$BT/zipalign -f -p 4 $OUT/unsigned.apk $OUT/aligned.apk
# 口令从环境变量取（默认还是本机这把）：别再写死在脚本里，脚本是要进公开仓库的
KS=${DM32_KS:-/home/user/dm32build/dm32.keystore}
KSPASS=${DM32_KS_PASS:-android}
$BT/apksigner sign --ks "$KS" --ks-pass "pass:$KSPASS" --key-pass "pass:$KSPASS" \
  --ks-key-alias dm32 --out dm32-native.apk $OUT/aligned.apk
$BT/apksigner verify --print-certs dm32-native.apk | head -4
ls -l dm32-native.apk
