#!/usr/bin/env bash
# Fetches the local speech model (whisper.cpp ggml, quantized, DE-first) into
# android/app/src/main/assets/models/. The model is not committed (see .gitignore).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
DEST="$ROOT/android/app/src/main/assets/models"
mkdir -p "$DEST"
FILE="ggml-small-q5_1.bin"
URL="https://huggingface.co/ggerganov/whisper.cpp/resolve/main/$FILE"
# Pinned hash of the q5_1 small model (multilingual); a mismatch means a broken or wrong download.
SHA256="ae85e4a935d7a567bd102fe55afc16bb595bdb618e11b2fc7591bc08120411bb"

sha256_of() {
  if command -v sha256sum >/dev/null 2>&1; then
    sha256sum "$1" | awk '{print $1}'
  else
    shasum -a 256 "$1" | awk '{print $1}'
  fi
}

CACHED="$HOME/.drift-tc/$FILE"
# Only trust the cache if it matches; a corrupt cached download would fail every build.
if [ -f "$CACHED" ] && [ "$(sha256_of "$CACHED")" = "$SHA256" ]; then
  cp -f "$CACHED" "$DEST/$FILE"
else
  # Download to .part: an interrupted curl must never look like a finished model
  # (build-android.sh only checks that the final file exists).
  PART="$DEST/$FILE.part"
  rm -f "$PART"
  curl -L -s -o "$PART" "$URL"
  mv -f "$PART" "$DEST/$FILE"
fi

ACTUAL="$(sha256_of "$DEST/$FILE")"
if [ "$ACTUAL" != "$SHA256" ]; then
  rm -f "$DEST/$FILE"
  echo "ERROR: SHA-256 mismatch for $FILE (got $ACTUAL, want $SHA256) – file deleted." >&2
  exit 1
fi
# Keep the verified file so the next build does not download it again.
mkdir -p "$HOME/.drift-tc"
cp -f "$DEST/$FILE" "$CACHED"
ls -lh "$DEST/$FILE"
