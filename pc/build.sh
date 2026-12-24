#!/bin/sh
# DM32 工具箱 PC 版 · 构建（Linux / macOS）
# 用法: JAVA_HOME=/path/to/jdk17 ./build.sh
set -e
cd "$(dirname "$0")"

if [ -z "$JAVA_HOME" ]; then
  JAVA_HOME=$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")
fi
JAVAC="$JAVA_HOME/bin/javac"
JAR="$JAVA_HOME/bin/jar"

rm -rf out dist
mkdir -p out dist

"$JAVAC" -encoding UTF-8 -cp lib/jSerialComm-2.11.0.jar -d out src/proto/*.java src/*.java

rm -rf build
mkdir -p build
cp -r out/* build/
mkdir -p build/assets/firmware build/assets/i18n
cp assets/firmware/catalog.json build/assets/firmware/
cp assets/i18n/*.tsv build/assets/i18n/
( cd build && "$JAR" xf ../lib/jSerialComm-2.11.0.jar && \
  rm -f META-INF/*.SF META-INF/*.RSA META-INF/*.DSA META-INF/MANIFEST.MF )

"$JAR" cfm dist/dm32-pc.jar MANIFEST.MF -C build .
rm -rf build
echo "OK -> dist/dm32-pc.jar"
