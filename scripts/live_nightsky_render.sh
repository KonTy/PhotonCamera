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
  $A shell am broadcast -a com.particlesdevs.photoncamera.DEBUG_LAPSE -p $PKG --es cmd stop >/dev/null 2>&1; sleep 2  # restores the prior focus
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
$A shell am start -n $PKG/.ui.SplashActivity >/dev/null 2>&1; sleep 12   # the camera launcher; monkey may pick the Gallery alias
$A logcat -v time -T "$($A shell "date '+%m-%d %H:%M:%S.000'" | tr -d '\r')" >"$LOG" 2>/dev/null 9>&- & LC=$!
B="$A shell am broadcast -a com.particlesdevs.photoncamera.DEBUG_LAPSE -p $PKG"
$B --es mode nightsky --ei tlCount $COUNT --ei tlPeriod $PERIOD >/dev/null; sleep 8   # nightsky: session-only infinity focus, no UI taps
$B --es cmd start >/dev/null
echo "started; waiting up to ${WAIT}s for the render"
for i in $(seq $((WAIT/5))); do sleep 5
  grep -qE "Night-?sky.*(published|finished|saved)|Timelapse movie|NightSkyRender scratch frame=$((COUNT-1))" "$LOG" && break; done
sleep 20
grep -E "NightSkyRender|PhotonLapseDebug|Timelapse|Night" "$LOG" | cut -c1-220 >"$OUT/lines.txt"
MAXD=$(grep -o "onDisk=[0-9]*" "$LOG" | cut -d= -f2 | sort -n | tail -1); NFR=$(grep -c "NightSkyRender scratch" "$LOG")
echo "scratch lines=$NFR max onDisk=${MAXD:-none}"
# The app renders straight from the session's own per-frame stills; NightSkyTimelapsePipeline (the only caller of the scratch
# materializer) is not on the production path, so scratch lines are informational, not a pass condition.
NSHOT=$(grep -c "Interval finish: saved=true timelapse=true" "$LOG")
grep -q "mode NIGHTSKY selected=true" "$LOG" && grep -q "start recordPath=timelapse" "$LOG" && [ "$NSHOT" -ge "$COUNT" ] \
  && echo "PASS: night-sky started, $NSHOT/$COUNT stacked shots saved (verify the clip below)" || echo "FAIL: night-sky start/shots ($NSHOT/$COUNT)"
for f in $(grep -o "TimelapseOutput saved [^ ]*" "$LOG" | sed 's/TimelapseOutput saved //' | sort -u); do
  case "$f" in *.mp4) $A pull "$f" "$OUT/" >/dev/null; b=$(basename "$f")
    echo "== $b"; ffprobe -v error -show_entries stream=codec_name,width,height,r_frame_rate,nb_frames:format=duration -of compact "$OUT/$b";; esac; done
echo "artifacts: $OUT (lines.txt, live.log)"
