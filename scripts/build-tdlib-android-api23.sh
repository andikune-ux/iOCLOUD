#!/usr/bin/env bash
set -euo pipefail
TDLIB_COMMIT="c8828d50f5eac2fc7089ce1089d7ce9095c61b5e"
TDLIB_VERSION="1.8.70"
ANDROID_NDK_VERSION="28.2.13676358"
ANDROID_API_LEVEL="23"
ANDROID_SDK_ROOT="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"
BUILD_ROOT="${RUNNER_TEMP:-$PWD}/iocloud-tdlib-build"
SOURCE_DIR="$BUILD_ROOT/td"
CACHE_DIR="${TDLIB_RUNTIME_CACHE_DIR:-${RUNNER_TEMP:-$PWD}/iocloud-tdlib-runtime-cache}"
OUT_DIR="${1:-$PWD/iocloud-tdlib-api23}"
: "${ANDROID_SDK_ROOT:?ANDROID_SDK_ROOT or ANDROID_HOME must be set}"

verify_runtime() {
  local dir="$1"
  test -s "$dir/java/org/drinkless/tdlib/Client.java"
  test -s "$dir/java/org/drinkless/tdlib/TdApi.java"
  for abi in arm64-v8a armeabi-v7a; do
    test -s "$dir/jniLibs/$abi/libtdjni.so"
  done
  (cd "$dir" && sha256sum -c SHA256SUMS)
}

# A cache hit contains only the ready-to-use JNI libraries and Java bindings.
# This avoids downloading TDLib sources or rebuilding hundreds of C++ objects.
if [[ -s "$CACHE_DIR/SHA256SUMS" ]]; then
  if verify_runtime "$CACHE_DIR"; then
    rm -rf "$OUT_DIR"
    mkdir -p "$OUT_DIR"
    cp -a "$CACHE_DIR/." "$OUT_DIR/"
    echo "Restored verified TDLib $TDLIB_VERSION runtime from Actions cache."
    exit 0
  fi
  echo "Cached TDLib runtime failed verification; rebuilding it."
  rm -rf "$CACHE_DIR"
fi

if [[ ! -d "$SOURCE_DIR/.git" ]]; then
  mkdir -p "$BUILD_ROOT"
  git clone --filter=blob:none https://github.com/tdlib/td.git "$SOURCE_DIR"
fi
git -C "$SOURCE_DIR" fetch --depth=1 origin "$TDLIB_COMMIT"
git -C "$SOURCE_DIR" checkout --detach "$TDLIB_COMMIT"
[[ "$(git -C "$SOURCE_DIR" rev-parse HEAD)" == "$TDLIB_COMMIT" ]]
ANDROID_DIR="$SOURCE_DIR/example/android"
cd "$ANDROID_DIR"
mkdir -p third-party
if [[ ! -d third-party/openssl ]]; then
  ./build-openssl.sh "$ANDROID_SDK_ROOT" "$ANDROID_NDK_VERSION" third-party/openssl
fi
if [[ ! -f tdlib/java/org/drinkless/tdlib/Client.java ]] ||
   [[ ! -f tdlib/libs/arm64-v8a/libtdjni.so ]] ||
   [[ ! -f tdlib/libs/armeabi-v7a/libtdjni.so ]]; then
  ./build-tdlib.sh "$ANDROID_SDK_ROOT" "$ANDROID_NDK_VERSION" third-party/openssl c++_static Java "$ANDROID_API_LEVEL" "arm64-v8a armeabi-v7a"
fi

rm -rf "$OUT_DIR"
mkdir -p "$OUT_DIR/jniLibs" "$OUT_DIR/java"
for abi in arm64-v8a armeabi-v7a; do
  lib="tdlib/libs/$abi/libtdjni.so"
  test -s "$lib"
  "$ANDROID_SDK_ROOT/ndk/$ANDROID_NDK_VERSION/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf" -h "$lib" >/dev/null
  mkdir -p "$OUT_DIR/jniLibs/$abi"
  install -m 0644 "$lib" "$OUT_DIR/jniLibs/$abi/libtdjni.so"
done
cp -R tdlib/java/. "$OUT_DIR/java/"
cat > "$OUT_DIR/BUILD-INFO.txt" <<INFO
TDLib version: $TDLIB_VERSION
TDLib commit: $TDLIB_COMMIT
Android minimum API: $ANDROID_API_LEVEL
Android NDK: $ANDROID_NDK_VERSION
Interface: Java/JNI
ABIs: arm64-v8a, armeabi-v7a
INFO
(
  cd "$OUT_DIR"
  find . -type f ! -name SHA256SUMS -print0 | sort -z | xargs -0 sha256sum > SHA256SUMS
)
verify_runtime "$OUT_DIR"

# Save only final runtime outputs; never cache the large C++ object tree.
rm -rf "$CACHE_DIR"
mkdir -p "$CACHE_DIR"
cp -a "$OUT_DIR/." "$CACHE_DIR/"
echo "Built and cached verified TDLib $TDLIB_VERSION runtime."
