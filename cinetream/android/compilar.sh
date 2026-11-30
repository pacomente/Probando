#!/usr/bin/env bash
# Compila las dos apps de Android y las deja en ../descargas para ofrecerlas desde el servidor (descargar.html).
# Uso:  ./compilar.sh                      → usa el servidor de gradle.properties (Cinetream en Render)
#       ./compilar.sh https://cine.tudominio.com  → las apps abren directo ese servidor
set -euo pipefail
cd "$(dirname "$0")"
SERVIDOR="${1:-}"
./gradlew assembleRelease --no-daemon -q ${SERVIDOR:+-Pcinetream.servidor="$SERVIDOR"}
mkdir -p ../descargas
cp app/build/outputs/apk/celular/release/cinetream-celular-*.apk ../descargas/cinetream-celular.apk
cp tv/build/outputs/apk/release/cinetream-tele-*.apk ../descargas/cinetream-tele.apk
ls -lh ../descargas/*.apk
echo "Listo. Se descargan desde http://<esta-PC>:3500/descargar.html"
