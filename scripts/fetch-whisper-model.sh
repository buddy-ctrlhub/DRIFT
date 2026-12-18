#!/usr/bin/env bash
# Fetches the local speech model (whisper.cpp ggml, quantized, DE-first) into
# android/app/src/main/assets/models/. The model is not committed (see .gitignore).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
DEST="$ROOT/android/app/src/main/assets/models"
mkdir -p "$DEST"
FILE="ggml-base-q5_1.bin"
URL="https://huggingface.co/ggerganov/whisper.cpp/resolve/main/$FILE"
if [ -f "$HOME/.drift-tc/$FILE" ]; then
  cp -f "$HOME/.drift-tc/$FILE" "$DEST/$FILE"
else
  curl -L -s -o "$DEST/$FILE" "$URL"
fi
ls -lh "$DEST/$FILE"
