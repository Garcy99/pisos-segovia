#!/usr/bin/env bash
# Instala el APK en el emulador y fotografía las pantallas principales con datos reales.
set -x
PKG=com.garcy.pisossegovia
APK=$(ls PisosSegovia-*.apk | head -1)
mkdir -p capturas
adb install -r "$APK"
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS || true
shot() { sleep "$2"; adb exec-out screencap -p > "capturas/$1.png"; }
# deslizar según el tamaño real de la pantalla del emulador
SIZE=$(adb shell wm size | grep -o '[0-9]*x[0-9]*' | tail -1); W=${SIZE%x*}; H=${SIZE#*x}
up() { adb shell input swipe $((W/2)) $((H*80/100)) $((W/2)) $((H*25/100)) 500; }
open() { adb shell am force-stop $PKG; adb shell am start -n $PKG/.MainActivity --es screen "$1"; }
open lista;     shot 1-lista 25
up; shot 2-lista-abajo 4
open mapa;      shot 3-mapa 25
open ficha;     shot 4-ficha 20
up; shot 5-ficha-2 4
up; shot 6-ficha-3 4
up; shot 7-ficha-4 4
for i in 5 6 7 8; do up; shot "7-ficha-$i" 3; done
# Prueba de punta a punta del Catastro con un edificio público (Plaza Mayor 1, Segovia)
tap() { # toca el primer elemento cuyo texto es $1; falla si no está en pantalla
  adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml | tr '>' '\n' | grep -m1 "text=\"$1\"" \
    | sed -E 's/.*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4/' | { read -r a b c d && [ -n "$d" ] && adb shell input tap $(((a+c)/2)) $(((b+d)/2)); }; }
half() { adb shell input swipe $((W/2)) $((H*70/100)) $((W/2)) $((H*40/100)) 500; sleep 1; }
open ficha; sleep 15
for i in $(seq 1 22); do tap "Calle o referencia catastral" && break; half; done
sleep 1; adb shell input text 5438201VL0353N0001SW; sleep 1; adb shell input keyevent 4; sleep 1
for i in 1 2 3; do tap "Buscar" && break; half; done
shot 7-catastro 8
adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml | grep -q "PZ MAYOR 1" && echo "CATASTRO OK" | tee capturas/catastro.txt || echo "CATASTRO FALLA" | tee capturas/catastro.txt
open ficha; sleep 15
for i in $(seq 1 14); do adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml | grep -q 'text="Alrededores"' && break; half; done
half; shot 7-alrededores 1
open favoritos; shot 8-favoritos 12
open ajustes;   shot 9-ajustes 12
up; shot 10-ajustes-2 4
adb logcat -d -s AndroidRuntime:E | tail -50 > capturas/errores.txt || true
ls -la capturas
