#!/usr/bin/env bash
# Cross-compiles whisper.cpp + the Drift C shim for Android arm64 and copies the
# shared libraries into android/app/src/main/jniLibs/arm64-v8a/.
# Needs: Android SDK cmake;3.22.1, NDK 26.3.11579264, git. (Git Bash on Windows.)
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
ANDROID_HOME="${ANDROID_HOME:-$HOME/android-sdk}"
NDK="${ANDROID_NDK_HOME:-$ANDROID_HOME/ndk/26.3.11579264}"
CMAKE="${ANDROID_SDK_CMAKE:-$ANDROID_HOME/cmake/3.22.1/bin/cmake.exe}"
[ -f "$CMAKE" ] || CMAKE="$ANDROID_HOME/cmake/3.22.1/bin/cmake"
WHISPER_SRC="${WHISPER_SRC:-$HOME/.drift-tc/whisper.cpp}"
BUILD_DIR="${WHISPER_BUILD_DIR:-$HOME/.drift-tc/whisper-build-android}"
JNI_DIR="$ROOT/android/app/src/main/jniLibs/arm64-v8a"

if [ ! -d "$WHISPER_SRC/include" ]; then
  git clone --depth 1 https://github.com/ggerganov/whisper.cpp "$WHISPER_SRC"
fi
mkdir -p "$BUILD_DIR" "$JNI_DIR"

NINJA="${CMAKE%/*}/ninja.exe"
[ -f "$NINJA" ] || NINJA="${CMAKE%/*}/ninja"

echo "==> CMake configure (arm64-v8a)"
"$CMAKE" -S "$WHISPER_SRC" -B "$BUILD_DIR" -G Ninja \
  -DCMAKE_MAKE_PROGRAM="$NINJA" \
  -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-26 \
  -DCMAKE_BUILD_TYPE=Release -DBUILD_SHARED_LIBS=ON \
  -DWHISPER_BUILD_TESTS=OFF -DWHISPER_BUILD_EXAMPLES=OFF -DWHISPER_BUILD_SERVER=OFF \
  -DWHISPER_ALL_WARNINGS=OFF -DGGML_OPENMP=OFF

echo "==> Build whisper.cpp"
"$CMAKE" --build "$BUILD_DIR" -j 4

find "$BUILD_DIR" -name "*.so" -maxdepth 4 -print

echo "==> Build Drift shim"
CC="$NDK/toolchains/llvm/prebuilt/windows-x86_64/bin/aarch64-linux-android26-clang.cmd"
[ -f "$CC" ] || CC="$NDK/toolchains/llvm/prebuilt/windows-x86_64/bin/aarch64-linux-android26-clang"
LIB_DIRS=$(find "$BUILD_DIR" -name "*.so" -exec dirname {} \; | sort -u | tr '\n' ' ')
LINK_FLAGS=""
for d in $LIB_DIRS; do LINK_FLAGS="$LINK_FLAGS -L\"$d\" -Wl,-rpath-link,\"$d\""; done
eval "$CC" -shared -fPIC -O2 -I"$WHISPER_SRC/include" -I"$WHISPER_SRC/ggml/include" \
  "$ROOT/core/csrc/drift_whisper.c" -o "$JNI_DIR/libdrift_whisper.so" \
  $LINK_FLAGS -lwhisper -lggml -lggml-base -lggml-cpu -Wl,-rpath,'\$ORIGIN'

# copy all whisper/ggml shared libs next to it
find "$BUILD_DIR" -name "*.so" -exec cp -f {} "$JNI_DIR/" \;
ls -lh "$JNI_DIR"
