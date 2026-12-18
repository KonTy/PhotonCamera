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
for args in "3 70 0.38" "6 70 0.38" "5 86 0.35" "7 70 0.40" "2 86 0.40"; do
  mkdir -p "$D/s"; rm -f "$D"/s/*
  echo "== sweep frames/fov/overlap: $args"
  "$D/harness" synth "$D/s" $args ${1:-} || status=1
done
exit $status
