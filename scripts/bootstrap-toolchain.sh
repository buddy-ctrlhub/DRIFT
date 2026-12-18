#!/usr/bin/env bash
set -euo pipefail
export ANDROID_HOME="${ANDROID_HOME:-$HOME/android-sdk}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export ANDROID_NDK_HOME="${ANDROID_NDK_HOME:-$ANDROID_HOME/ndk/26.3.11579264}"
export PATH="$HOME/.cargo/bin:$ANDROID_HOME/cmdline-tools/latest/bin:$ANDROID_HOME/platform-tools:$PATH"

missing=()
have() { command -v "$1" >/dev/null 2>&1 || missing+=("$1"); }

# Rust
if ! command -v cargo >/dev/null 2>&1; then
  echo "Installing Rust..."
  curl https://sh.rustup.rs -sSf | sh -s -- -y --profile minimal
  . "$HOME/.cargo/env"
fi
have cargo; have rustc; have rustup

# Rust android target
if command -v rustup >/dev/null 2>&1; then
  if ! rustup target list --installed | grep -q aarch64-linux-android; then
    echo "Adding aarch64-linux-android target..."
    rustup target add aarch64-linux-android
  fi
fi

# cargo-ndk
if ! command -v cargo-ndk >/dev/null 2>&1; then
  echo "Installing cargo-ndk..."
  cargo install cargo-ndk --locked
fi
have cargo-ndk

# JDK
if ! command -v javac >/dev/null 2>&1; then
  echo "Installing JDK 17..."
  if command -v apk >/dev/null 2>&1; then
    apk --wait 240 add openjdk17-jdk
  else
    echo "Install JDK 17 manually" >&2; missing+=(javac)
  fi
fi
have javac; have java

# Android cmdline tools / sdkmanager
mkdir -p "$ANDROID_HOME"
if [ ! -x "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" ]; then
  echo "Installing Android cmdline-tools..."
  tmp=$(mktemp -d)
  curl -fsSL -o "$tmp/cmdline-tools.zip" "https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip"
  mkdir -p "$ANDROID_HOME/cmdline-tools"
  unzip -q -o "$tmp/cmdline-tools.zip" -d "$ANDROID_HOME/cmdline-tools"
  rm -rf "$ANDROID_HOME/cmdline-tools/latest"
  mv "$ANDROID_HOME/cmdline-tools/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest"
  rm -rf "$tmp"
fi
export PATH="$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
have sdkmanager || true

# SDK packages
if command -v sdkmanager >/dev/null 2>&1; then
  for pkg in "platform-tools" "platforms;android-36" "build-tools;36.0.0" "ndk;26.3.11579264"; do
    case "$pkg" in
      platforms\;android-36) [ -d "$ANDROID_HOME/platforms/android-36" ] || { yes | sdkmanager --sdk_root="$ANDROID_HOME" "$pkg"; } ;;
      build-tools\;36.0.0) [ -d "$ANDROID_HOME/build-tools/36.0.0" ] || { yes | sdkmanager --sdk_root="$ANDROID_HOME" "$pkg"; } ;;
      ndk\;26.3.11579264) [ -d "$ANDROID_HOME/ndk/26.3.11579264" ] || { yes | sdkmanager --sdk_root="$ANDROID_HOME" "$pkg"; } ;;
      platform-tools) [ -d "$ANDROID_HOME/platform-tools" ] || { yes | sdkmanager --sdk_root="$ANDROID_HOME" "$pkg"; } ;;
    esac
  done
fi

# Gradle (use wrapper in project; install gradle if no wrapper yet)
if ! command -v gradle >/dev/null 2>&1 && [ ! -x "$PWD/android/gradlew" ]; then
  echo "Gradle wrapper will be created with the android project (Task 3). System gradle optional."
fi

echo "=== versions ==="
command -v cargo >/dev/null && cargo --version || true
command -v rustc >/dev/null && rustc --version || true
command -v javac >/dev/null && javac -version 2>&1 || true
command -v sdkmanager >/dev/null && echo "sdkmanager: ok" || echo "sdkmanager: MISSING"
[ -d "$ANDROID_HOME/platforms/android-36" ] && echo "android-36: ok" || echo "android-36: MISSING"
[ -d "$ANDROID_HOME/ndk/26.3.11579264" ] && echo "ndk 26.3.11579264: ok" || echo "ndk: MISSING"
[ -d "$ANDROID_HOME/build-tools/36.0.0" ] && echo "build-tools 36.0.0: ok" || echo "build-tools: MISSING"

if [ ${#missing[@]} -gt 0 ]; then
  echo "MISSING: ${missing[*]}" >&2
  exit 1
fi
echo "Toolchain ready."
