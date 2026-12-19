#!/usr/bin/env bash
# Synthetic host check of the native panorama stitch (needs a host OpenCV 4/5 with stitching).
set -euo pipefail
root=$(cd "$(dirname "$0")/.." && pwd)
cpp=$root/app/src/main/cpp
inc=${OPENCV_INCLUDE:-/usr/include/opencv5}
libs=$(ls /usr/lib/libopencv_*.so | grep -E "core|imgproc|imgcodecs|stitching|geometry|flann|features|calib|3d|detect|dnn|photo" | tr '\n' ' ')
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
g++ -std=c++17 -O1 -I"$cpp" -I"$inc" -include opencv2/imgproc.hpp -include opencv2/geometry/2d.hpp \
    "$root/app/src/test/native/panorama_host_check.cpp" "$cpp/panorama_core.cpp" $libs -o "$out/check"
"$out/check"
