#!/usr/bin/env bash
set -u
PKG=com.charliepup.charlieev; fail=0
a() { timeout 90 adb "$@"; }
a install -r -g out/CharlieEV.apk || exit 1
a logcat -c
shot() { a exec-out screencap -p > "out/$1.png"; a shell pidof $PKG >/dev/null || { echo "::error::Closed on $1"; fail=1; }; }
a shell cmd uimode night yes
a shell am start -W -n $PKG/.MainActivity --ez demo true --es tab LIVE; sleep 25; shot live
for t in BATTERY HISTORY FAULTS SETTINGS; do a shell am start -W -S -n $PKG/.MainActivity --es tab $t; sleep 14
  if [ $t = FAULTS ]; then a shell input tap 300 620; sleep 8; fi
  shot "$(echo $t | tr A-Z a-z)"; done
a shell am start -W -S -n $PKG/.MainActivity --es tab HISTORY; sleep 5; a shell input tap 400 520; sleep 3; shot history-detail
a shell am start -W -S -n $PKG/.CarPreviewActivity; sleep 16; shot car-tiles
a shell input tap 900 500; sleep 14; shot car-battery
a shell cmd uimode night no; sleep 2
a shell am start -W -S -n $PKG/.CarPreviewActivity; sleep 14; shot car-day
a shell am start -W -S -n $PKG/.MainActivity --es tab LIVE; sleep 14; shot live-day
# Without the demo and without an adapter, as on a first start.
a shell pm clear $PKG; a shell am start -W -n $PKG/.MainActivity; sleep 5; shot first-start
a logcat -d -b crash > out/crash.log; a logcat -d | grep -iE "charlieev|AndroidRuntime" | tail -150 > out/app.log
grep -q "$PKG" out/crash.log && { echo "::error::Crash"; cat out/crash.log; fail=1; }
exit $fail
