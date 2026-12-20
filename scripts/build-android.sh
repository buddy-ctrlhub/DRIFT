#!/usr/bin/env bash
set -euo pipefail
export ANDROID_HOME="${ANDROID_HOME:-$HOME/android-sdk}"
export ANDROID_NDK_HOME="${ANDROID_NDK_HOME:-$ANDROID_HOME/ndk/26.3.11579264}"
export PATH="$ANDROID_HOME/platform-tools:$ANDROID_HOME/cmdline-tools/latest/bin:$HOME/.cargo/bin:$PATH"

ROOT="$(cd "$(dirname "$0")/.." && pwd)"

if [ "${SKIP_WHISPER_BUILD:-0}" != "1" ] && { [ ! -f "$ROOT/android/app/src/main/jniLibs/arm64-v8a/libdrift_whisper.so" ] || [ "${REBUILD_WHISPER:-0}" = "1" ]; }; then
  echo "==> Building whisper.cpp shim for arm64-v8a"
  bash "$ROOT/scripts/build-whisper.sh"
fi
if [ ! -f "$ROOT/android/app/src/main/assets/models/ggml-small-q5_1.bin" ]; then
  echo "==> Fetching local speech model"
  bash "$ROOT/scripts/fetch-whisper-model.sh"
fi

cd "$ROOT/core"
. "$HOME/.cargo/env" 2>/dev/null || true

echo "==> Building Rust core for arm64-v8a"
cargo ndk -t arm64-v8a -o ../android/app/src/main/jniLibs build --release

SO="$ROOT/android/app/src/main/jniLibs/arm64-v8a/libdrift_core.so"
if [ -f "$SO" ]; then
  echo "==> Generating UniFFI Kotlin bindings"
  mkdir -p "$ROOT/android/app/src/main/java"
  cargo run --bin uniffi-bindgen generate --library "$SO" --language kotlin --out-dir "$ROOT/android/app/src/main/java"
else
  echo "WARN: $SO not found, skipping bindgen" >&2
fi

cd "$ROOT/android"
if [ -x ./gradlew ]; then
  echo "==> Gradle assembleDebug (wrapper)"
  ./gradlew assembleDebug
elif command -v gradle >/dev/null 2>&1; then
  echo "==> Gradle assembleDebug (system gradle)"
  gradle assembleDebug
else
  echo "No gradle/gradlew found. Install gradle or generate wrapper." >&2
  exit 1
fi

echo "==> APK:"
ls -lh "$ROOT/android/app/build/outputs/apk/debug/"*.apk 2>/dev/null || true
