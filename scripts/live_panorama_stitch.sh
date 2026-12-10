#!/usr/bin/env bash
# Panorama (backlog row 40) no-tap stitch check via the gated DEBUG_LAPSE broadcast (pano=stitch).
# Scenarios: full (peak RSS/VmHWM), cancel (native cancel latency), home, back, pause (mid-stitch, no crash,
# no leftover temp files). Holds /tmp/oppo-device.lock. Never uninstalls, wipes or clears logcat.
# Deletes only PANORAMA files the app logged (stitch begin ... -> path) in this run; checks the 3 user clips.
set -u
S=3B164H00N0900000; PKG=com.particlesdevs.photoncamera
A="adb -s $S"; OUT=${OUT:-/tmp/pano-live}; mkdir -p "$OUT"
FRAMES=${FRAMES:-8}; W=${W:-4000}; H=${H:-3000}; WAIT=${WAIT_STITCH:-300}
exec 9>/tmp/oppo-device.lock; flock 9
FILES=/sdcard/Android/data/$PKG/files; LOG="$OUT/live.log"; RC=0
USER_PATTERNS="VID_20261209_203438_ HYPERLAPSE_20261209_195032_ HYPERLAPSE_20261209_204950_"
check_user_files(){ ok=0; for pfx in $USER_PATTERNS; do
    n=$($A shell "ls /sdcard/DCIM/Camera /sdcard/Movies 2>/dev/null | grep -c '^$pfx'" | tr -d '\r')
    echo "user files $pfx*: $n"; [ "${n:-0}" -ge 1 ] || ok=1; done; return $ok; }
cleanup(){ [ -n "${LC:-}" ] && kill $LC 2>/dev/null
  [ -n "${PRIOR:-}" ] || $A shell rm -f "$FILES/lapse_segment_seconds"
  # delete only exact paths the app logged as saved; unmatched paths are kept and reported
  for f in $(cat "$OUT"/*.begin 2>/dev/null | sort -u); do
    case "$f" in /storage/emulated/0/DCIM/*|/sdcard/DCIM/*)
      case "$(basename "$f")" in PANORAMA*) $A shell rm -f "$f" "$f.json" && echo "deleted $f (+manifest)";; *) echo "KEPT (unexpected) $f";; esac;;
      *) echo "KEPT (unmatched path) $f";; esac; done
  check_user_files; UF=$?
  $A shell svc power stayon false; $A shell settings put global stay_on_while_plugged_in 0
  $A shell input keyevent KEYCODE_HOME; $A shell input keyevent KEYCODE_SLEEP; sleep 2
  echo "final: $($A shell dumpsys power | grep -m1 mWakefulness=)"
  [ "$UF" -eq 0 ] || { echo "FATAL: user files missing"; exit 3; }; }
trap cleanup EXIT INT TERM
check_user_files || { echo 'FATAL: user files not found; aborting'; exit 2; }
$A shell svc power stayon usb
$A shell input keyevent KEYCODE_WAKEUP; $A shell wm dismiss-keyguard
PRIOR=$($A shell "cat $FILES/lapse_segment_seconds 2>/dev/null" | tr -d '\r')
$A shell "mkdir -p $FILES; echo ${PRIOR:-20} > $FILES/lapse_segment_seconds"
$A shell am start -n $PKG/.ui.SplashActivity >/dev/null 2>&1; sleep 12
$A logcat -v epoch -T 1 >"$LOG" 2>/dev/null 9>&- & LC=$!
B="$A shell am broadcast -a com.particlesdevs.photoncamera.DEBUG_LAPSE -p $PKG"
ts(){ grep -m1 "$1" "$LOG" | awk '{print $1}'; }
wait_for(){ for i in $(seq $WAIT); do tail -n +${M:-1} "$LOG" | grep -q "$1" && return 0; sleep 1; done; return 1; }
pid(){ $A shell pidof $PKG | tr -d '\r'; }
run(){ # name, extra args, action(optional: home|back|pause)
  name=$1; shift; act=${1:-}; shift; extra="$*"; P0=$(pid); : >"$OUT/$name.mark"; M=$(wc -l <"$LOG")
  $B --es pano stitch --ei panoFrames $FRAMES --ei panoW $W --ei panoH $H $extra >/dev/null
  wait_for "PanoDebug.*run=[0-9a-f-]* \(stitch start\|rejected\)" || { echo "$name: FAIL no run started"; RC=1; return; }
  RID=$(tail -n +$M "$LOG" | grep -m1 -o "PanoDebug.*run=[0-9a-f-]* \(stitch start\|rejected\)" | grep -o "run=[0-9a-f-]*" | head -1)
  [ -n "$RID" ] || { echo "$name: FAIL no run id"; RC=1; return; }
  echo "$name: $RID"
  tail -n +$M "$LOG" | grep -q "PanoDebug.*$RID rejected" && { echo "$name: FAIL run rejected"; RC=1; return; }
  case "$act" in
    home) sleep 2; $A shell input keyevent KEYCODE_HOME;;
    back) sleep 2; $A shell input keyevent KEYCODE_BACK;;
    pause) sleep 2; $A shell input keyevent KEYCODE_HOME; sleep 1; $A shell am start -n $PKG/.ui.SplashActivity >/dev/null 2>&1;;
  esac
  wait_for "PanoDebug.*$RID leftover" || { echo "$name: FAIL no leftover line (timeout/crash)"; RC=1; return; }
  tail -n +$M "$LOG" >"$OUT/$name.log"
  grep -o "stitch begin frames=[0-9]* -> [^ ]*" "$OUT/$name.log" | awk '{print $NF}' >"$OUT/$name.begin"
  grep -q "PanoDebug.*$RID rejected" "$OUT/$name.log" && { echo "$name: FAIL run rejected"; RC=1; }
  P1=$(pid); [ "$P0" = "$P1" ] || { echo "$name: FAIL process restarted ($P0 -> $P1)"; RC=1; }
  grep -q "FATAL EXCEPTION" "$OUT/$name.log" && { echo "$name: FAIL crash"; RC=1; }
  grep "PanoDebug.*$RID \(stitch end\|leftover\)" "$OUT/$name.log" | sed "s/^/$name: /"
  grep -q "PanoDebug.*$RID leftover .*workspaceExists=false" "$OUT/$name.log" || { echo "$name: FAIL leftover temp files"; RC=1; }
  $A shell "ls /sdcard/DCIM/Camera | grep -c '\.tmp\.jpg'" | grep -qx 0 || { echo "$name: FAIL tmp.jpg left in DCIM"; RC=1; }
}
run full ""
run cancel "" --el panoCancelMs 1500
c0=$(grep -m1 "PanoDebug.*run=[0-9a-f-]* cancel requested" "$OUT/cancel.log" | awk '{print $1}')
c1=$(grep -m1 "Panorama: stitch stopped" "$OUT/cancel.log" | awk '{print $1}')
if [ -n "$c0" ] && [ -n "$c1" ]; then echo "cancel latency ms: $(python3 -c "print(round(($c1-$c0)*1000))")"
else echo "cancel: FAIL missing cancel/stopped log lines"; RC=1; fi
run home home --el panoCancelMs -1
run back back --el panoCancelMs -1
run pause pause --el panoCancelMs -1
echo "peak: $(grep -h -o 'peakHwmKb=[0-9]*' "$OUT/full.log" | head -1)"
[ $RC -eq 0 ] && echo PASS || echo FAIL
exit $RC
