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
$A shell am start -n $PKG/.ui.SplashActivity; sleep 4
echo ">>> MANUAL SETUP (once): Settings > enable 'process while recording'; mode Video > Hyperlapse (hike, 10x)."
before=$($A shell ls $D | sort)
# 1. rollover/gapless: record ~70 s => expect 3 parts + remainder, hold phone still then pan
$A shell input tap 2804 815; sleep 70; $A shell input tap 2804 815
sleep 90   # service renders parts and joins
after=$($A shell ls $D | sort)
new=$(comm -13 <(echo "$before") <(echo "$after")); echo "$new" > "$OUT/new_files.txt"
for f in $new; do $A pull "$D/$f" "$OUT/" >/dev/null; done
for f in "$OUT"/HYPERLAPSE_SOURCE_*_part*.mp4; do
  echo "== $f"; ffprobe -v error -show_entries stream=codec_name,width,height,r_frame_rate,start_time,duration:format=duration -of compact "$f"
done
J=$(ls "$OUT"/HYPERLAPSE_2*.mp4 2>/dev/null | tail -1)
echo "== joined $J"
ffprobe -v error -show_entries stream=codec_type,codec_name,width,height,r_frame_rate,start_time,duration,nb_frames -of compact "$J"
# timestamp continuity: no pts gap > 2 frame durations, monotonic, nothing duplicated at joins
ffprobe -v error -select_streams v -show_entries packet=pts_time -of csv=p=0 "$J" | awk '
 NR>1{d=$1-p; if(d<=0)bad++; if(d>max)max=d; if(NR==2||d<min)min=d} {p=$1}
 END{printf "pts: frames=%d min_dt=%.4f max_dt=%.4f nonmonotonic=%d (PASS if nonmonotonic=0 and max_dt<=2*min_dt)\n",NR,min,max,bad}'
# A/V sync (hyperlapse is video-only normally; if an audio stream exists compare starts/durations)
ffprobe -v error -show_entries stream=codec_type,start_time,duration -of compact "$J" | grep -c audio | xargs echo "audio streams:"
# expected duration = sum(part_duration)/speed; compare to joined duration
# 2. 3-axis sign: record 30 s with a deliberate pan. By hand: 0-10 s still, 10-15 s yaw left ~45 deg, 15-20 s still,
#    20-25 s pitch up ~30 deg, 25-30 s still. Then compare joined clip: smoothed output must stay level; the
#    raw source drifts. Log carries gyro samples in the sidecar (yaw/pitch columns).
echo ">>> Do the pan test now (record 30 s hyperlapse, panning as above), press Enter"; read -r _
$A logcat -d | grep -i "lapse\|Hyperlapse" | tail -80 > "$OUT/gyro_log.txt"
echo "If output pans WITH the motion instead of cancelling it, flip the sign in HyperlapseGyroPath.combine yaw/pitch."
# 3. Timelapse frame gaps: record a 20 s timelapse, stop, wait for encode, read the gap summary.
echo ">>> Switch to Timelapse mode, record 20 s, stop, press Enter"; read -r _
sleep 30
$A logcat -d | grep "TimelapseEncodeFrameGaps" | tail -5 | tee "$OUT/frame_gaps.txt"
echo "stalls>0 during encode => processExecutor blocks the camera => move encode into LapseRenderService."
# cleanup: remove only files this run created
for f in $new; do $A shell rm -f "$D/$f"; done
$A shell "rm -f /sdcard/Android/data/$PKG/files/lapse_segment_seconds"
$A shell settings put system screen_off_timeout 60000; $A shell svc power stayon false
$A shell input keyevent KEYCODE_HOME; $A shell input keyevent KEYCODE_SLEEP
