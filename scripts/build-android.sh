#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/android-sdk}"
export ANDROID_NDK_HOME="${ANDROID_NDK_HOME:-$ANDROID_HOME/ndk/26.3.11579264}"
export PATH="$HOME/.cargo/bin:$ANDROID_HOME/platform-tools:$PATH"

echo "==> build rust core (arm64-v8a)"
cd "$ROOT/core"
cargo ndk -t arm64-v8a -o "$ROOT/android/app/src/main/jniLibs" build --release

echo "==> generate kotlin uniffi bindings"
# generate bindings from built library using uniffi-bindgen if available, else via library metadata
LIB="$ROOT/core/target/aarch64-linux-android/release/libdrift_core.so"
OUT="$ROOT/android/app/src/main/java"
mkdir -p "$OUT"
if command -v uniffi-bindgen >/dev/null 2>&1; then
  uniffi-bindgen generate --library "$LIB" --language kotlin --out-dir "$OUT"
else
  cargo run --bin uniffi-bindgen -- generate --library "$LIB" --language kotlin --out-dir "$OUT"
fi

echo "==> gradle assembleDebug"
cd "$ROOT/android"
./gradlew :app:assembleDebug

echo "APK: $ROOT/android/app/build/outputs/apk/debug/app-debug.apk"
