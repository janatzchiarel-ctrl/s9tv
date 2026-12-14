#!/usr/bin/env bash
# Builds S9TV.apk with the plain Android SDK tools (no Gradle needed).
set -euo pipefail
cd "$(dirname "$0")"

VERSION_CODE=${VERSION_CODE:-1}
VERSION_NAME=${VERSION_NAME:-0.1-test}

BT=""; PLAT=""
SDK=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
if [ -n "$SDK" ]; then
  BT=$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)
  PLAT=$(ls -d "$SDK"/platforms/android-* | sort -V | tail -1)
  echo "build-tools: $BT"; echo "platform: $PLAT"
fi
# Windows (Git Bash): uneltele au extensia .exe / .bat
tool() { for e in "" .exe .bat; do [ -f "$BT/$1$e" ] && { echo "$BT/$1$e"; return; }; done; echo "$BT/$1"; }
AAPT2=${AAPT2:-$(tool aapt2)}
D8=${D8:-$(tool d8)}
ZIPALIGN=${ZIPALIGN:-$(tool zipalign)}
APKSIGNER=${APKSIGNER:-$(tool apksigner)}
ANDROID_JAR=${ANDROID_JAR:-$PLAT/android.jar}

rm -rf build && mkdir -p build/gen build/classes build/dex

echo "== resources"
"$AAPT2" compile --dir res -o build/res.zip
"$AAPT2" link -I "$ANDROID_JAR" --manifest AndroidManifest.xml \
  --min-sdk-version 26 --target-sdk-version 34 \
  --version-code "$VERSION_CODE" --version-name "$VERSION_NAME" \
  -A assets \
  --java build/gen -o build/base.apk build/res.zip

echo "== java"
# Xposed API (DexHooks): stubs only for compiling; LSPosed supplies the real classes.
mkdir -p build/stubs
javac -nowarn -Xlint:-options -source 8 -target 8 -encoding UTF-8 \
  -bootclasspath "$ANDROID_JAR" -d build/stubs $(find xposed-stubs -name '*.java')
javac -nowarn -Xlint:-options -source 8 -target 8 -encoding UTF-8 \
  -bootclasspath "$ANDROID_JAR" -cp build/stubs -d build/classes \
  $(find src build/gen -name '*.java')

if [ "${SKIP_DEX:-0}" = "1" ]; then echo "SKIP_DEX=1 -> stop before dex"; exit 0; fi

echo "== dex"
"$D8" --release --min-api 26 --lib "$ANDROID_JAR" --output build/dex $(find build/classes -name '*.class')

echo "== package + sign"
cp build/base.apk build/unsigned.apk
if command -v zip >/dev/null; then (cd build/dex && zip -q ../unsigned.apk classes.dex)
else JAR=$(command -v jar || ls "${JAVA_HOME:-/nonexistent}"/bin/jar* "/c/Program Files/Java"/*/bin/jar.exe 2>/dev/null | head -1 || true)
  "$JAR" -uf0M build/unsigned.apk -C build/dex classes.dex; fi
"$ZIPALIGN" -f -p 4 build/unsigned.apk build/aligned.apk
"$APKSIGNER" sign --ks keystore.jks --ks-pass pass:s9tvtest --key-pass pass:s9tvtest \
  --out S9TV.apk build/aligned.apk
"$APKSIGNER" verify --print-certs S9TV.apk | head -3
ls -la S9TV.apk
