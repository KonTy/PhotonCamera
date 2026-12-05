#!/usr/bin/env bash
# Offline proof for the production stitcher: builds app/src/main/cpp/panorama_core.cpp against a
# host OpenCV 4.x (OPENCV_PREFIX, with stitching built) and stitches synthetic 4096x3072 frames.
# usage: run.sh <photo.jpg> [textureless-photo.jpg]
set -euo pipefail
P=${OPENCV_PREFIX:?set OPENCV_PREFIX to the OpenCV install prefix}
D=$(mktemp -d); H=$(cd "$(dirname "$0")" && pwd); R=$H/../../..
g++ -std=c++14 -O2 -I"$P/include/opencv4" "$H/harness.cpp" "$R/app/src/main/cpp/panorama_core.cpp" -o "$D/harness" \
  -L"$P/lib" -Wl,--start-group -lopencv_stitching -lopencv_calib3d -lopencv_features2d -lopencv_flann \
  -lopencv_imgcodecs -lopencv_imgproc -lopencv_core -Wl,--end-group ${EXTRA_LIBS:--ljpeg -lpng -lz -lpthread -ldl}
for photo in "$@"; do
  mkdir -p "$D/f"; python3 "$H/make_frames.py" "$photo" "$D/f" 30 4
  "$D/harness" "$D/out.jpg" "$D"/f/f*.jpg
done
