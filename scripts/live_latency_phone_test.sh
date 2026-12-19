#!/usr/bin/env bash
# Phone checks for shutter latency, Night prewarm/yield, UI smoothness, portrait/aspect cover and slow-mo.
# Usage: live_latency_phone_test.sh {photo|night|gfx|cover|slowmo|all}   (run only when the phone is handed over)
# Holds /tmp/oppo-device.lock, never uninstalls/clears logcat, deletes its own captures, ends with screen off.
# The shutter is tapped at SHUTTER_XY (phone px); a screenshot is saved before every tap (OUT/before_*.png).
set -u
S=${S:-3B164H00N0900000}; PKG=com.particlesdevs.photoncamera
A="adb -s $S"
SHUTTER_XY=${SHUTTER_XY:-2804 815}
OUT=${OUT:-/tmp/latency-live}; mkdir -p "$OUT"
D=/sdcard/DCIM/Camera
PREFS=/data/data/$PKG/shared_prefs
exec 9>/tmp/oppo-device.lock; flock 9
shot() { $A exec-out screencap -p > "$OUT/$1.png"; }
tap() { shot "before_$1"; $A shell input tap $2; }
newfiles() { comm -13 <(echo "$1") <($A shell ls $D | sort); }
wake() {
  $A shell input keyevent KEYCODE_WAKEUP; $A shell wm dismiss-keyguard
  $A shell svc power stayon usb
  $A shell am start -a android.media.action.STILL_IMAGE_CAMERA -p $PKG >/dev/null; sleep 4
}
cleanup() {
  for f in "$@"; do case "$f" in HYPERLAPSE_20261209_195032*|HYPERLAPSE_20261209_204950*|VID_20261209_203438*) ;; *) $A shell rm -f "$D/$f";; esac; done
}
finish() {
  $A shell svc power stayon false
  $A shell settings put global stay_on_while_plugged_in 0
  $A shell input keyevent KEYCODE_HOME
  $A shell input keyevent KEYCODE_SLEEP
  sleep 2
  echo "final: $($A shell dumpsys power | grep -m1 mWakefulness=)"
}
trap finish EXIT INT TERM
errs() { $A logcat -d -v time | grep -E " (E|F)/|FATAL|ANR in" | grep -i "photon" | tail -30 > "$OUT/$1_errors.txt"; echo "photon E/F/ANR lines: $(wc -l < "$OUT/$1_errors.txt") ($OUT/$1_errors.txt)"; }
since() { $A logcat -d -v time | awk -v t="$1" '$0 >= t'; }

photo() {
  echo "== photo shutter-to-save (5 shots)"; wake
  before=$($A shell ls $D | sort); mark=$($A shell date +"%m-%d %H:%M:%S")
  for i in 1 2 3 4 5; do tap "photo$i" "$SHUTTER_XY"; sleep 6; done
  $A logcat -d -v time | awk -v t="$mark" '$0 >= t' | grep -E "ShutterTimeline|programCache" | tee "$OUT/photo_timeline.txt"
  grep -o "saved=[0-9]*ms" "$OUT/photo_timeline.txt" | tr -dc '0-9\n' | awk '{s+=$1;n++} END{if(n)printf "avg saved=%d ms over %d shots (before: ~2995 ms)\n",s/n,n}'
  shot photo_after; errs photo; cleanup $(newfiles "$before")
}
night() {
  echo ">>> Select Night mode by hand-guided screenshot first (mode labels x=1945 landscape), then press Enter"; read -r _
  wake; before=$($A shell ls $D | sort); mark=$($A shell date +"%m-%d %H:%M:%S")
  tap night1 "$SHUTTER_XY"
  for t in $(seq 1 12); do sleep 5; shot "night_progress_$t"; done   # progress bar/notification should show stages
  $A logcat -d -v time | awk -v t="$mark" '$0 >= t' | grep -E "NightStream.*(aiDenoise|prewarm)|ShutterTimeline" | tee "$OUT/night_log.txt"
  grep -o "aiMs=[0-9]*\|loadMs=[0-9]*\|prewarmed=[a-z]*\|yieldMs=[0-9]*" "$OUT/night_log.txt"
  $A shell dumpsys notification --noredact | grep -i -A3 "photon" | grep -i "Denois\|Merging\|Saving" | head -3
  errs night; cleanup $(newfiles "$before")
}
gfx() {
  # Compare UI jank during Night with night_ai_denoise_yield_ms=0 vs 10 (read from Android/data/<pkg>/files/night_ai_denoise_yield_ms, written via adb).
  echo ">>> Night mode must already be selected; run for each yield value"
  for y in 0 10; do
    echo "== yieldMs=$y"
    $A shell "mkdir -p /sdcard/Android/data/$PKG/files; echo $y > /sdcard/Android/data/$PKG/files/night_ai_denoise_yield_ms"
    $A shell am force-stop $PKG; wake
    $A shell dumpsys gfxinfo $PKG reset >/dev/null
    before=$($A shell ls $D | sort); tap "gfx_y$y" "$SHUTTER_XY"; sleep 45
    $A shell dumpsys gfxinfo $PKG | grep -E "Total frames|Janky frames|50th|90th|95th|99th" | tee "$OUT/gfx_y$y.txt"
    $A logcat -d -v time | grep -E "NightStream.*aiDenoise=on" | tail -1 | grep -o "aiMs=[0-9]*\|yieldMs=[0-9]*"
    cleanup $(newfiles "$before")
  done
  $A shell rm -f /sdcard/Android/data/$PKG/files/night_ai_denoise_yield_ms
}
cover() {
  echo "== aspect/mode switch cover + portrait"; wake; mark=$($A shell date +"%m-%d %H:%M:%S")
  echo ">>> Rotate to portrait: "; $A shell settings put system accelerometer_rotation 0; $A shell settings put system user_rotation 0; sleep 3; shot portrait
  $A shell settings put system user_rotation 1; sleep 3; shot landscape
  $A shell settings put system accelerometer_rotation 1
  echo ">>> Change aspect ratio and mode by hand (screenshot-guided), then press Enter"; read -r _
  $A logcat -d -v time | awk -v t="$mark" '$0 >= t' | grep -E "PreviewBlackout" | tee "$OUT/cover_log.txt"
  errs cover
}
slowmo() {
  echo ">>> Select Video > Slow-mo and 120 (then 240) fps by screenshot-guided taps; Enter to record 5 s"; read -r _
  for fps in 120 240; do
    before=$($A shell ls $D | sort); mark=$($A shell date +"%m-%d %H:%M:%S")
    tap "slowmo$fps" "$SHUTTER_XY"; sleep 5; tap "slowmo${fps}_stop" "$SHUTTER_XY"; sleep 4
    $A logcat -d -v time | awk -v t="$mark" '$0 >= t' | grep -iE "highspeed|slow|constrained" | tail -15 | tee "$OUT/slowmo${fps}_log.txt"
    for f in $(newfiles "$before"); do
      $A pull "$D/$f" "$OUT/" >/dev/null
      ffprobe -v error -show_entries stream=codec_name,width,height,r_frame_rate,avg_frame_rate,duration -of compact "$OUT/$f"
    done
    errs "slowmo$fps"; cleanup $(newfiles "$before")
    echo ">>> Switch to 240 fps if not yet, Enter"; read -r _
  done
}
case "${1:-all}" in
  photo) photo;; night) night;; gfx) gfx;; cover) cover;; slowmo) slowmo;;
  all) photo; cover; night; gfx; slowmo;;
  *) echo "usage: $0 {photo|night|gfx|cover|slowmo|all}"; exit 2;;
esac
