#!/usr/bin/env bash
set -u
PKG=com.charliepup.charlieev; fail=0
a() { timeout 90 adb "$@"; }
a install -r -g test.apk || exit 1
a logcat -c
a shell settings put global hide_error_dialogs 1
shot() { a exec-out screencap -p > "out/$1.png"; a shell pidof $PKG >/dev/null || { echo "::error::Closed on $1"; fail=1; }; }
a shell cmd uimode night yes
M=$PKG/.MainActivity; C=$PKG/.CarPreviewActivity
go() { a shell am start -W -S -n "$@" >/dev/null; }
go $M --ez still true --ez demo true; sleep 20; shot dash
a shell settings put secure immersive_mode_confirmations confirmed
for s in 34 67 100; do go $M --ez still true --ei scroll $s; sleep 16; shot dash-$s; done
go $M --ez still true --es tab INSPECT; sleep 9; a shell input tap 250 860; sleep 9; shot inspect
go $M --ez still true --es tab SESSIONS; sleep 9; shot sessions
a shell input tap 400 1500; sleep 4; shot session
a shell input swipe 500 1800 500 300 300; sleep 2; a shell input swipe 500 1800 500 700 300; sleep 2; shot session-2
go $M --ez still true --es tab SESSIONS; sleep 7; a shell input tap 985 260; sleep 2; a shell input tap 850 330; sleep 3; shot signals; a shell input tap 400 1000; sleep 4; shot signal
go $M --ez still true --es tab SETTINGS; sleep 6; shot settings
go $C; sleep 18; shot car-driving
a shell input tap 1200 60; sleep 12; shot car-battery
go $C --ez demo true --ez charge true; sleep 5; go $C; sleep 14; shot car-charging
go $M --ez still true; sleep 18; shot dash-charging
a shell cmd uimode night no; sleep 2
go $M --ez still true --ez demo true; sleep 18; shot dash-day
go $C; sleep 14; shot car-day
# Without the demo and without an adapter, as on a first start.
a shell pm clear $PKG; a shell am start -W -n $PKG/.MainActivity --ez still true; sleep 8; shot first-start
# The updater, for real: this copy calls itself 0.3.1, so the newest release is an update (there is none before the first).
a shell appops set $PKG REQUEST_INSTALL_PACKAGES allow
a shell am start -W -S -n $M --ez still true --ez open_updates true >/dev/null; sleep 6; shot updates-setup
a shell am start -W -S -n $M --ez still true --ez open_updates true --es key "$UPDATE_KEY" >/dev/null; sleep 12; shot updates-ready
{ echo "before: $(a shell dumpsys package $PKG | grep -m1 versionName)"
  # Taps a button by its text.
  tap() { a shell uiautomator dump /sdcard/u.xml >/dev/null; b=$(a shell cat /sdcard/u.xml | tr '>' '\n' | grep -iE "text=\"($1)" | head -1 | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | tr -c '0-9' ' '); set -- $b; [ $# -ge 4 ] && a shell input tap $((($1+$3)/2)) $((($2+$4)/2)) && echo "tapped at $b"; }
  tap "Install 0"; sleep 25; shot updates-installer; tap "Update|Install"; sleep 25
  echo "after: $(a shell dumpsys package $PKG | grep -m1 versionName)"; a shell dumpsys package $PKG | grep -m2 -i installerPackageName; } > out/update.txt 2>&1
a shell am start -W -n $M --ez still true --ez open_updates true >/dev/null; sleep 10; shot updates-after
a logcat -d -b crash > out/crash.log; a logcat -d | grep -iE "charlieev|AndroidRuntime" | tail -150 > out/app.log
grep -q "$PKG" out/crash.log && { echo "::error::Crash"; cat out/crash.log; fail=1; }
exit $fail
