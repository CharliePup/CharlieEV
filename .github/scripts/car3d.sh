#!/usr/bin/env bash
# Only the 3D car, on its own: software graphics can take the whole emulator down with them.
set -u
a() { timeout 60 adb "$@"; }
P=com.charliepup.charlieev; mkdir -p out3
a install -r -g test.apk || exit 1
a shell cmd uimode night yes
a logcat -c
a shell am start -W -n $P/.MainActivity --ez demo true; sleep 75
a exec-out screencap -p > out3/car.png
a shell input swipe 300 700 750 700 400; sleep 45; a exec-out screencap -p > out3/turned.png
a shell am start -W -S -n $P/.MainActivity --ez demo true --ez charge true; sleep 90; a exec-out screencap -p > out3/charging.png
a logcat -d | grep -iE "charlieev|filament|AndroidRuntime|DEBUG  " | tail -120 > out3/log.txt
a shell pidof $P > out3/alive.txt
true
