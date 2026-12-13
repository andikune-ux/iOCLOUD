#!/usr/bin/env bash
set -euo pipefail

ARTIFACT_DIR="${1:?Usage: prepare-tdlib-runtime.sh <extracted-artifact-dir>}"
APP_MAIN="app/src/main"
GENERATED_JAVA="${2:-app/build/generated/tdlib/java}"

test -s "$ARTIFACT_DIR/java/org/drinkless/tdlib/Client.java"
test -s "$ARTIFACT_DIR/java/org/drinkless/tdlib/TdApi.java"
for abi in arm64-v8a armeabi-v7a; do
  test -s "$ARTIFACT_DIR/jniLibs/$abi/libtdjni.so"
done

mkdir -p "$GENERATED_JAVA/org/drinkless/tdlib" "$APP_MAIN/jniLibs"
cp "$ARTIFACT_DIR/java/org/drinkless/tdlib/"*.java "$GENERATED_JAVA/org/drinkless/tdlib/"
for abi in arm64-v8a armeabi-v7a; do
  mkdir -p "$APP_MAIN/jniLibs/$abi"
  install -m 0644 "$ARTIFACT_DIR/jniLibs/$abi/libtdjni.so" "$APP_MAIN/jniLibs/$abi/libtdjni.so"
done

printf 'TDLib 1.8.70 Java bindings staged as generated sources; JNI staged for Android API 23 (arm64-v8a, armeabi-v7a).\n'
