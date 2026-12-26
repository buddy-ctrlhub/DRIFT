#!/bin/bash
# Guard before a website deploy: the APK is a build artifact and is not in the
# repo, so without it the download link on the site is dead.
set -euo pipefail
P=$(cd "$(dirname "$0")/.." && pwd)
APK="$P/website/drift-1.0.1.apk"
[ -f "$APK" ] || { echo "missing $APK - copy the built APK into website/ before deploying" >&2; exit 1; }
echo "ok: $(du -h "$APK" | cut -f1) $APK"
