#!/usr/bin/env bash
# Instala el APK en el emulador y fotografía las pantallas principales con datos reales.
set -x
PKG=com.garcy.pisossegovia
APK=$(ls PisosSegovia-*.apk | head -1)
mkdir -p capturas
adb install -r "$APK"
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS || true
shot() { sleep "$2"; adb exec-out screencap -p > "capturas/$1.png"; }
open() { adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es screen "$1"; }
open lista;     shot 1-lista 25
adb shell input swipe 540 1800 540 600 400; shot 2-lista-abajo 4
open mapa;      shot 3-mapa 25
open ficha;     shot 4-ficha 20
adb shell input swipe 540 1900 540 500 400; shot 5-ficha-2 4
adb shell input swipe 540 1900 540 500 400; shot 6-ficha-3 4
adb shell input swipe 540 1900 540 500 400; shot 7-ficha-4 4
open favoritos; shot 8-favoritos 12
open ajustes;   shot 9-ajustes 12
adb shell input swipe 540 1800 540 500 400; shot 10-ajustes-2 4
adb logcat -d -s AndroidRuntime:E | tail -50 > capturas/errores.txt || true
ls -la capturas
