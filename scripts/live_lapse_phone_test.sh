#!/usr/bin/env bash
# Phone test for live lapse segments, 3-axis gyro sign and timelapse frame gaps.
# Run only after the phone is handed over. Holds the device lock. Never uninstalls or clears logcat.
set -u
S=3B164H00N0900000; PKG=com.particlesdevs.photoncamera
A="adb -s $S"
exec 9>/tmp/oppo-device.lock; flock 9
OUT=${OUT:-/tmp/lapse-live}; mkdir -p "$OUT"
D=/sdcard/DCIM/Camera
$A shell settings put system screen_off_timeout 900000
$A shell svc power stayon usb
$A shell input keyevent KEYCODE_WAKEUP; $A shell wm dismiss-keyguard
$A shell "mkdir -p /sdcard/Android/data/$PKG/files; echo 20 > /sdcard/Android/data/$PKG/files/lapse_segment_seconds"
$A shell am start -n $PKG/.ui.SplashActivity; sleep 5
$A logcat -v time >"$OUT/live.log" 2>/dev/null & LC=$!; restore(){ kill $LC 2>/dev/null
  $A shell rm -f /sdcard/Android/data/$PKG/files/lapse_segment_seconds
  $A shell svc power stayon false; $A shell settings put global stay_on_while_plugged_in 0
  $A shell settings put system screen_off_timeout 60000
  $A shell input keyevent KEYCODE_HOME; $A shell input keyevent KEYCODE_SLEEP; sleep 2
  echo "final: $($A shell dumpsys power | grep -m1 mWakefulness=)"; }
trap restore EXIT INT TERM
B="$A shell am broadcast -a com.particlesdevs.photoncamera.DEBUG_LAPSE -p $PKG"
# start recording and wait for the receiver to confirm the record path; fails the run step on mismatch
startrec(){ want=$1; $B --es cmd start >/dev/null
  for i in $(seq 40); do sleep 1; l=$(grep PhotonLapseDebug "$OUT/live.log" | tail -3)
    echo "$l" | grep -q "start recordPath=$want" && { echo "recordPath=$want OK"; return 0; }
    echo "$l" | grep -q "start \(rejected\|mismatch\)" && break; done
  echo "FAIL: record path $want not confirmed"; echo "$l"; return 1; }
dbg(){ $B "$@" >/dev/null; sleep 2; grep PhotonLapseDebug "$OUT/live.log" | tail -1; }
dbg --es cmd status
before=$($A shell ls $D | sort)
# 1. rollover/gapless: ~70 s with 20 s parts, process while recording, then join
dbg --es mode hyperlapse --ei speed 8 --ez pwr true --ez finishLater false --ei segSeconds 20
startrec hyperlapse && { sleep 70; dbg --es cmd stop; }
sleep 120
after=$($A shell ls $D | sort)
new=$(comm -13 <(echo "$before") <(echo "$after")); echo "$new" > "$OUT/new_files.txt"
for f in $new; do $A pull "$D/$f" "$OUT/" >/dev/null; done
{ for f in "$OUT"/VID_*.mp4 "$OUT"/HYPERLAPSE_SOURCE_*.mp4; do
  echo "== $f"; ffprobe -v error -show_entries stream=codec_name,width,height,r_frame_rate,start_time,duration:format=duration -of compact "$f"
done; } 2>&1 | tee "$OUT/parts_analysis.txt"
{ J=$(ls "$OUT"/HYPERLAPSE_2*.mp4 2>/dev/null | tail -1)
echo "== joined $J"
ffprobe -v error -show_entries stream=codec_type,codec_name,width,height,r_frame_rate,start_time,duration,nb_frames -of compact "$J"
ffprobe -v error -select_streams v -show_entries packet=pts_time -of csv=p=0 "$J" | awk '
 NR>1{d=$1-p; if(d<=0)bad++; if(d>max)max=d; if(NR==2||d<min)min=d} {p=$1}
 END{printf "pts: frames=%d min_dt=%.4f max_dt=%.4f nonmonotonic=%d (PASS if nonmonotonic=0 and max_dt<=2*min_dt)\n",NR,min,max,bad}'
ffprobe -v error -show_entries stream=codec_type -of csv=p=0 "$J" | grep -c audio | xargs echo "audio streams:"; } 2>&1 | tee "$OUT/join_analysis.txt"
# 2. Timelapse frame gaps (phone may lie still)
# stop ends capture early and still renders the frames taken (2 or more), so stop only after all shots.
before2=$($A shell ls $D | sort)
dbg --es mode timelapse --ez pwr false --ei tlCount 12 --ei tlPeriod 2
startrec timelapse && { for i in $(seq 180); do sleep 1; grep -q "TimelapseOutput saved" "$OUT/live.log" && break; done; dbg --es cmd stop; }
grep "TimelapseOutput saved" "$OUT/live.log" | tail -1
new2=$(comm -13 <(echo "$before2") <(echo "$($A shell ls $D | sort)"))
grep "TimelapseEncodeFrameGaps" "$OUT/live.log" | tail -5 | tee "$OUT/frame_gaps.txt"
echo "stalls>0 during encode => processExecutor blocks the camera => move encode into LapseRenderService."
# 3. GUIDED PAN (user): record hyperlapse; hold 10 s, yaw left/right 10 s each, pitch up/down 10 s each.
#    dbg --es mode hyperlapse --es cmd start ... --es cmd stop; if output pans WITH motion flip sign in HyperlapseGyroPath.combine.
grep -i "lapse\|hyperlapse\|MediaRecorder\|rollover\|segment" "$OUT/live.log" | grep -v "^$" > "$OUT/lapse_events.txt"
# cleanup (analysis already saved in $OUT/*.txt): delete device clips and host scratch copies
rm -f "$OUT"/VID_*.mp4 "$OUT"/HYPERLAPSE_*.mp4
for f in $new $new2; do $A shell rm -f "$D/$f"; done
dbg --es mode hyperlapse --ez pwr false --ez finishLater false --ei tlCount 1 --ei tlPeriod 30
$A shell "rm -f /sdcard/Android/data/$PKG/files/lapse_segment_seconds"
$A shell settings put system screen_off_timeout 60000; $A shell svc power stayon false
$A shell input keyevent KEYCODE_HOME; $A shell input keyevent KEYCODE_SLEEP
