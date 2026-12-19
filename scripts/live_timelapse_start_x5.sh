#!/usr/bin/env bash
# 5 Timelapse start/stop runs on the 1x lens; keeps each run's interval log lines.
# Run only after the phone is handed over. Holds the device lock. Never uninstalls or clears logcat.
set -u
S=3B164H00N0900000; PKG=com.particlesdevs.photoncamera
A="adb -s $S"; N=${N:-5}; RUN=${RUN_SECONDS:-35}
exec 9>/tmp/oppo-device.lock; flock 9
OUT=${OUT:-/tmp/tl-x5}; mkdir -p "$OUT"
TAG=pcx5$$
ui_text(){ $A shell uiautomator dump /sdcard/$TAG.xml >/dev/null 2>&1; $A shell cat /sdcard/$TAG.xml 2>/dev/null; $A shell rm -f /sdcard/$TAG.xml; }
restore_ui(){ # Video mode, 1x lens, JPEG as before the run; confirmed with uiautomator
  $A shell input keyevent KEYCODE_WAKEUP; $A shell wm dismiss-keyguard
  $A shell input tap 3081 650; sleep 3; $A shell input tap 2539 737; sleep 3
  X=$(ui_text); echo "$X" >"$OUT/final-ui.xml"
  echo "ui: timelapse-visible=$(echo "$X" | grep -ci timelapse) video-selected=$(echo "$X" | grep -ci 'selected="true"')"; }
USER_PATTERNS="VID_20261209_203438_ HYPERLAPSE_20261209_195032_ HYPERLAPSE_20261209_204950_"
check_user_files(){ ok=0; for pfx in $USER_PATTERNS; do
    n=$($A shell "ls /sdcard/DCIM/Camera /sdcard/Movies 2>/dev/null | grep -c '^$pfx'" | tr -d '\r')
    echo "user files $pfx*: $n"; [ "${n:-0}" -ge 1 ] || ok=1; done; return $ok; }
cleanup(){ [ -n "${LC:-}" ] && kill $LC 2>/dev/null
  $A shell "rm -f /sdcard/$TAG*.png"
  # delete only regular files newer than the marker matching the exact output patterns; never directories
  for f in $($A shell "find /sdcard/DCIM /sdcard/Movies /sdcard/Pictures -type f -newer /sdcard/$TAG.start \\( -name 'IMG_*' -o -name 'TIMELAPSE_*' -o -name 'HYPERLAPSE_*' -o -name '*.dng' \\) 2>/dev/null" | tr -d '\r'); do $A shell rm -f "$f"; done
  check_user_files; UF=$?
  restore_ui
  $A shell rm -f /sdcard/$TAG.start
  $A shell svc power stayon false; $A shell settings put global stay_on_while_plugged_in 0
  $A shell input keyevent KEYCODE_HOME; $A shell input keyevent KEYCODE_SLEEP; sleep 2
  echo "final: $($A shell dumpsys power | grep -m1 mWakefulness=)"
  [ "$UF" -eq 0 ] || { echo "FATAL: user files missing after cleanup"; exit 3; }; }
trap cleanup EXIT INT TERM
check_user_files || { echo 'FATAL: user files not found before start; aborting'; exit 2; }
$A shell touch /sdcard/$TAG.start
$A shell svc power stayon usb
$A shell input keyevent KEYCODE_WAKEUP; $A shell wm dismiss-keyguard
$A shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 15
shot(){ $A shell screencap -p /sdcard/$TAG$1.png; $A pull /sdcard/$TAG$1.png "$OUT/$1.png" >/dev/null; }
$A shell input tap 2539 737; sleep 4                       # 1x lens
$A shell input tap 3097 337; sleep 1.5                     # More modes
$A shell input swipe 1600 1000 1600 300 500; $A shell input swipe 1600 600 1600 900 400; sleep 1
$A shell input tap 2718 760; sleep 3                       # Timelapse tile
shot mode                                                  # dialog here means lens was not 1x; inspect
pass=0
for i in $(seq $N); do
  $A logcat -v time -T "$($A shell "date '+%m-%d %H:%M:%S.000'" | tr -d '\r')" >"$OUT/run$i.log" 2>/dev/null & LC=$!
  sleep 1; $A shell input tap 2800 810                     # shutter: start
  sleep $RUN; shot start$i
  $A shell input tap 2800 810; sleep 12                    # shutter: stop, let the in-flight shot settle
  shot stop$i; kill $LC 2>/dev/null; LC=
  grep -E "Interval finish|Timelapse abandoned|Timelapse frame could not|did not begin|stopped without|Capture recipe|MODE_MORE rejected" "$OUT/run$i.log" | cut -c1-200 >"$OUT/run$i.lines"
  if grep -q "Interval finish: saved=true" "$OUT/run$i.lines" && ! grep -q "abandoned\|did not begin\|stopped without" "$OUT/run$i.lines"; then r=OK; pass=$((pass+1)); else r=FAIL; fi
  echo "run $i: $r"; sed 's/^/    /' "$OUT/run$i.lines"
done
echo "RESULT $pass/$N clean starts (logs and screenshots in $OUT)"
