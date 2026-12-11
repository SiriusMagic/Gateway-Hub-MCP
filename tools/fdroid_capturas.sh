#!/usr/bin/env bash
# Capturas reales para F-Droid y para Store: corre las pruebas de pantallas (Roborazzi, sin emulador) y copia las
# elegidas a fastlane/metadata/android/en-US/images/phoneScreenshots/ (en-US es la carpeta que F-Droid usa para todos
# los idiomas que no traen las suyas; Store lee la misma carpeta).
#   tools/fdroid_capturas.sh            # corre las pruebas y copia
#   tools/fdroid_capturas.sh --sin-pruebas   # solo copia lo que ya está en app/build/screenshots/
set -euo pipefail
cd "$(dirname "$0")/.."
SRC="android/app/build/screenshots"
DEST="fastlane/metadata/android/en-US/images/phoneScreenshots"
SHOTS=(chat-assistant assistant-map chat-model settings-home mcp-security node-map)
if [ "${1:-}" != "--sin-pruebas" ]; then
  (cd android && ./gradlew :app:testDebugUnitTest)
fi
mkdir -p "$DEST"
rm -f "$DEST"/*.png
n=1; missing=0
for s in "${SHOTS[@]}"; do
  if [ -f "$SRC/$s.png" ]; then cp "$SRC/$s.png" "$DEST/$n-$s.png"; n=$((n+1)); else echo "Falta $SRC/$s.png"; missing=1; fi
done
echo "Copiadas $((n-1)) capturas a $DEST"
exit $missing
