#!/usr/bin/env bash
# Împachetează modulul Magisk în magisk/s9tv-system.zip
set -euo pipefail
cd "$(dirname "$0")/s9tv-system"
OUT=../s9tv-system.zip; rm -f "$OUT"
if command -v zip >/dev/null; then zip -qr "$OUT" .
else JAR=$(command -v jar || ls "/c/Program Files/Java"/*/bin/jar.exe 2>/dev/null | head -1 || true); "$JAR" -cfM "$OUT" .; fi
echo "OK: $(cd ..; pwd)/s9tv-system.zip"
