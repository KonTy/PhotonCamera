#!/usr/bin/env bash
# Offline proof for the production stitcher: builds app/src/main/cpp/panorama_core.cpp against the
# host OpenCV (4.x or 5.x with stitching; OPENCV_INCLUDE/OPENCV_LIB override the system paths) and
# stitches synthetic preview-sized sweeps. usage: run.sh [source-equirect.jpg]
set -euo pipefail
H=$(cd "$(dirname "$0")" && pwd); R=$H/../../..
INC=${OPENCV_INCLUDE:-$(for d in /usr/include/opencv5 /usr/include/opencv4; do [ -d "$d" ] && echo "$d" && break; done)}
LIB=${OPENCV_LIB:-/usr/lib}
if [ -e "$LIB/libopencv_features.so" ]; then  # OpenCV 5 module layout
  LIBS="-lopencv_stitching -lopencv_features -lopencv_geometry -lopencv_imgcodecs -lopencv_imgproc -lopencv_core"
else
  LIBS="-lopencv_stitching -lopencv_calib3d -lopencv_features2d -lopencv_flann -lopencv_imgcodecs -lopencv_imgproc -lopencv_core"
fi
D=$(mktemp -d); trap 'rm -rf "$D"' EXIT
g++ -std=c++17 -O2 -I"$INC" "$H/harness.cpp" "$R/app/src/main/cpp/panorama_core.cpp" -o "$D/harness" -L"$LIB" $LIBS
status=0
run() { mkdir -p "$D/s"; rm -f "$D"/s/*; echo "== $*"; "$@" || status=1; }
SRC=${1:--}
run "$D/harness" synth "$D/s" 20 58 0.89 "$SRC"
for args in "3 70 0.38" "6 70 0.38" "4 86 0.35" "7 70 0.40" "2 86 0.40"; do
  run "$D/harness" synth "$D/s" $args "$SRC"
done
# The on-device grab: landscape screen, letterbox and rounded corners cropped away.
run "$D/harness" synth "$D/s" 4 76 0.39 "$SRC" screen
# The first device build's portrait-rotated frames: must still yield an image, never throw.
run "$D/harness" synth "$D/s" 4 58 0.39 "$SRC" screen-rot270
# Every fallback on its own.
for method in seam gyro; do
  PANORAMA_FORCE_METHOD=$method run "$D/harness" synth "$D/s" 4 76 0.39 "$SRC" screen
done
# Hand-held dips and roll: features (wave correction) and the levelled gyro cameras.
run "$D/harness" synth "$D/s" 5 70 0.55 "$SRC" - tilt
PANORAMA_FORCE_METHOD=gyro run "$D/harness" synth "$D/s" 5 70 0.55 "$SRC" - tilt
PANORAMA_FORCE_METHOD=gyro run "$D/harness" synth "$D/s" 4 76 0.55 "$SRC" screen tilt
# Real kept sweeps (not in the repository: they show the tester's room). Each directory holds a
# kept files/panorama-debug/<ts>/ sweep, upright frames, and optionally expect.txt.
REGRESS=${PANORAMA_REGRESS:-/tmp/opencode/pano-regress}
if [ -d "$REGRESS" ]; then
  for dir in "$REGRESS"/*/; do
    if [ -f "$dir/manifest.json" ]; then
      # Pair residuals belong to the rotation fallback, not OpenCV's global estimator.
      if [ -s "$dir/expect.txt" ]; then
        PANORAMA_FORCE_METHOD=rotation run "$D/harness" replay "${dir%/}"
      else
        run "$D/harness" replay "${dir%/}"
      fi
    fi
  done
fi
exit $status
