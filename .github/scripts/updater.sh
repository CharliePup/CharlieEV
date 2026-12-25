#!/usr/bin/env bash
# The updater, for real: this copy calls itself 0.3.1, so the newest release on GitHub is an update.
set -u
PKG=com.charliepup.charlieev; M=$PKG/.MainActivity; mkdir -p out
a() { timeout 90 adb "$@"; }
shot() { a exec-out screencap -p > "out/$1.png"; }
a install -r -g test.apk || exit 1
a logcat -c; a shell settings put global hide_error_dialogs 1
a shell appops set $PKG REQUEST_INSTALL_PACKAGES allow
echo "network: $(a shell ping -c 2 -W 3 api.github.com 2>&1 | tail -2 | tr '\n' ' ')" > out/net.txt
sleep 45 # let the emulator settle
a shell am start -W -S -n $M --ez still true --ez open_updates true --es key "$UPDATE_KEY" >/dev/null; sleep 15; shot updates-ready
{ echo "before: $(a shell dumpsys package $PKG | grep -m1 versionName)"
  # Taps a button by its text.
  tap() { a shell uiautomator dump /sdcard/u.xml >/dev/null; b=$(a shell cat /sdcard/u.xml | tr '>' '\n' | grep -iE "text=\"($1)" | head -1 | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | tr -c '0-9' ' '); set -- $b; [ $# -ge 4 ] && a shell input tap $((($1+$3)/2)) $((($2+$4)/2)) && echo "tapped at $b"; }
  tap "Wait"; sleep 3; tap "Install 0"
  # The installer opens once the download is done.
  for i in $(seq 1 12); do sleep 8; tap "Wait" >/dev/null; if a shell dumpsys activity activities | grep -m1 topResumedActivity | grep -qi packageinstaller; then echo "installer open"; break; fi; done
  shot updates-installer; tap "Update\"|Install\""; sleep 30
  echo "after: $(a shell dumpsys package $PKG | grep -m1 versionName)"; a shell dumpsys package $PKG | grep -m2 -i installerPackageName; } > out/update.txt 2>&1
a shell am start -W -n $M --ez still true --ez open_updates true >/dev/null; sleep 10; shot updates-after
a logcat -d | grep -E "CharlieEV|AndroidRuntime" | tail -60 > out/log.txt
grep -q "after:.*0.3.1$" out/update.txt && { echo "::error::It did not update"; exit 1; }
true
