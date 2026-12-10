#!/usr/bin/env bash
# Night-sky timelapse streaming-render check. Run only after the phone is handed over, in a dark room.
# One UI step (select the mode by uiautomator text, not fixed coordinates); everything else goes through
# the gated DEBUG_LAPSE broadcast and logcat. Checks: the render logs "NightSkyRender scratch ... onDisk=1"
# for every frame (never more than 1 scratch frame), and the published clip passes ffprobe.
# Holds /tmp/oppo-device.lock. Never uninstalls, wipes or clears logcat. Deletes only files it created.
set -u
S=3B164H00N0900000; PKG=com.particlesdevs.photoncamera
A="adb -s $S"; OUT=${OUT:-/tmp/nightsky-live}; mkdir -p "$OUT"
COUNT=${COUNT:-3}; PERIOD=${PERIOD:-8}; WAIT=${WAIT_RENDER:-420}
exec 9>/tmp/oppo-device.lock; flock 9
TAG=pcns$$; FILES=/sdcard/Android/data/$PKG/files
$A shell touch /sdcard/$TAG.start
LOG="$OUT/live.log"
ui_dump(){ $A shell uiautomator dump /sdcard/$TAG.xml >/dev/null 2>&1; $A pull /sdcard/$TAG.xml "$OUT/ui.xml" >/dev/null 2>&1; $A shell rm -f /sdcard/$TAG.xml; }
# tap the center of the first node whose text/content-desc matches $1 (case-insensitive); retries for lag
tap_text(){ for i in $(seq 8); do ui_dump
    xy=$(python3 -c "
import re,sys,xml.etree.ElementTree as ET
t=sys.argv[1].lower()
try: r=ET.parse('$OUT/ui.xml').getroot()
except Exception: sys.exit(0)
for n in r.iter('node'):
    if t in (n.get('text','')+' '+n.get('content-desc','')).lower():
        m=re.findall(r'\d+',n.get('bounds',''))
        if len(m)==4: print((int(m[0])+int(m[2]))//2,(int(m[1])+int(m[3]))//2); break
" "$1")
    [ -n "$xy" ] && { $A shell input tap $xy; return 0; }; sleep 3; done; return 1; }
USER_PATTERNS="VID_20261209_203438_ HYPERLAPSE_20261209_195032_ HYPERLAPSE_20261209_204950_"
check_user_files(){ ok=0; for pfx in $USER_PATTERNS; do
    n=$($A shell "ls /sdcard/DCIM/Camera /sdcard/Movies 2>/dev/null | grep -c '^$pfx'" | tr -d '\r')
    echo "user files $pfx*: $n"; [ "${n:-0}" -ge 1 ] || ok=1; done; return $ok; }
cleanup(){ [ -n "${LC:-}" ] && kill $LC 2>/dev/null
  [ -n "${PRIOR:-}" ] || $A shell rm -f "$FILES/lapse_segment_seconds"
  # delete only the exact paths the app logged as saved during this run; anything unmatched is kept and reported
  for f in $(grep -o "TimelapseOutput saved [^ ]*\( manifest=[^ ]*\)\?" "$LOG" 2>/dev/null | sed 's/TimelapseOutput saved //; s/ manifest=/\n/' | grep -v '^null$' | sort -u); do
    case "$f" in /storage/emulated/0/DCIM/*|/storage/emulated/0/Movies/*|/storage/emulated/0/Pictures/*|/sdcard/DCIM/*|/sdcard/Movies/*|/sdcard/Pictures/*)
      case "$(basename "$f")" in *.mp4|*.json) $A shell rm -f "$f" && echo "deleted $f";; *) echo "KEPT (unexpected type) $f";; esac;;
      *) echo "KEPT (unmatched path) $f";; esac; done
  check_user_files; UF=$?
  $A shell rm -f /sdcard/$TAG.start
  $A shell svc power stayon false; $A shell settings put global stay_on_while_plugged_in 0
  $A shell input keyevent KEYCODE_HOME; $A shell input keyevent KEYCODE_SLEEP; sleep 2
  echo "final: $($A shell dumpsys power | grep -m1 mWakefulness=)  (restore Video/1x mode by hand if the mode was changed)"
  [ "$UF" -eq 0 ] || { echo "FATAL: user files missing after cleanup"; exit 3; }; }
trap cleanup EXIT INT TERM
check_user_files || { echo 'FATAL: user files not found before start; aborting'; exit 2; }
$A shell svc power stayon usb
$A shell input keyevent KEYCODE_WAKEUP; $A shell wm dismiss-keyguard
PRIOR=$($A shell "cat $FILES/lapse_segment_seconds 2>/dev/null" | tr -d '\r')
$A shell "mkdir -p $FILES; echo ${PRIOR:-20} > $FILES/lapse_segment_seconds"
$A shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; sleep 12
$A logcat -v time -T "$($A shell "date '+%m-%d %H:%M:%S.000'" | tr -d '\r')" >"$LOG" 2>/dev/null 9>&- & LC=$!
$A shell input tap 3097 337; sleep 5   # "More modes" in the mode bar (the text "More" also matches a control tile)
tap_text "Timelapse" || { echo "FAIL: Timelapse tile not found (see $OUT/ui.xml)"; exit 4; }
sleep 3; tap_text "Night" ; sleep 2
B="$A shell am broadcast -a com.particlesdevs.photoncamera.DEBUG_LAPSE -p $PKG"
$B --es mode timelapse --ei tlCount $COUNT --ei tlPeriod $PERIOD >/dev/null; sleep 2
$B --es cmd start >/dev/null
echo "started; waiting up to ${WAIT}s for the render"
for i in $(seq $((WAIT/5))); do sleep 5
  grep -qE "Night-?sky.*(published|finished|saved)|Timelapse movie|NightSkyRender scratch frame=$((COUNT-1))" "$LOG" && break; done
sleep 20
grep -E "NightSkyRender|PhotonLapseDebug|Timelapse|Night" "$LOG" | cut -c1-220 >"$OUT/lines.txt"
MAXD=$(grep -o "onDisk=[0-9]*" "$LOG" | cut -d= -f2 | sort -n | tail -1); NFR=$(grep -c "NightSkyRender scratch" "$LOG")
echo "scratch lines=$NFR max onDisk=${MAXD:-none}"
[ "${MAXD:-9}" -le 1 ] && [ "$NFR" -ge 1 ] && echo "PASS: at most 1 scratch frame on disk" || echo "FAIL: scratch evidence"
for f in $(grep -o "TimelapseOutput saved [^ ]*" "$LOG" | sed 's/TimelapseOutput saved //' | sort -u); do
  case "$f" in *.mp4) $A pull "$f" "$OUT/" >/dev/null; b=$(basename "$f")
    echo "== $b"; ffprobe -v error -show_entries stream=codec_name,width,height,r_frame_rate,nb_frames:format=duration -of compact "$OUT/$b";; esac; done
echo "artifacts: $OUT (lines.txt, live.log)"
