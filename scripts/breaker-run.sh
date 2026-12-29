#!/usr/bin/env bash
# El «rompedor»: instala el APK x86_64 de depuración en el emulador ya
# levantado y lo somete a una sesión de eventos aleatorios (monkey),
# volcando el logcat y extrayendo los cierres de la app.
#
# Esta lógica vive en UN solo proceso a propósito: la acción
# reactivecircus/android-emulator-runner ejecuta CADA LÍNEA de su campo
# `script:` en un shell separado (/usr/bin/sh -c por línea), así que una
# variable asignada en una línea no existe en la siguiente. La corrida
# 49960149685 murió por eso: el APK existía, pero $APK llegó vacío a
# `adb install`. El workflow solo invoca este archivo en una línea.
#
# El paquete del build `debug` es app.mihonfix.dev (sufijo .dev en
# app/build.gradle.kts); el sufijo .debug es del build nightly.
#
# Uso: breaker-run.sh [eventos]   (default 3000)
set -euo pipefail

EVENTS="${1:-3000}"
PKG="app.mihonfix.dev"

APK="$(ls app/build/outputs/apk/debug/*x86_64*.apk 2>/dev/null | head -1 || true)"
if [ -z "$APK" ] || [ ! -f "$APK" ]; then
    echo "ERROR: no se encontró el APK x86_64 de depuración" >&2
    ls -la app/build/outputs/apk/debug/ >&2 || true
    exit 1
fi
echo "Instalando $APK"
adb install -r "$APK"

if ! adb shell pm list packages | grep -q "package:$PKG"; then
    echo "ERROR: el paquete $PKG no quedó instalado" >&2
    adb shell pm list packages | grep mihonfix >&2 || true
    exit 1
fi
echo "Paquete verificado: $PKG"

adb shell monkey -p "$PKG" -v --throttle 300 --pct-syskeys 0 "$EVENTS" 2>&1 | tee monkey.log || true
adb logcat -d > logcat.txt || true
grep -E "FATAL EXCEPTION|ANR in $PKG|Process $PKG" logcat.txt > crashes.txt || true
echo "== cierres encontrados =="
cat crashes.txt
echo "== fin =="
if grep -qE "FATAL EXCEPTION|ANR in $PKG" crashes.txt; then
    echo "ERROR: el rompedor encontro cierres de la app" >&2
    exit 1
fi
