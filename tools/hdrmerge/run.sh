#!/usr/bin/env bash
# Builds and runs the host HDR merge harness against the app's HdrRawMerge.
# Usage: tools/hdrmerge/run.sh [--ghost] out.dng BRK0.dng BRK1.dng ...   |   tools/hdrmerge/run.sh --selftest
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
root="$(cd "$here/../.." && pwd)"
build="${TMPDIR:-/tmp}/hdrmerge-build"
mkdir -p "$build"
javac -d "$build" \
  "$root/app/src/main/java/com/particlesdevs/photoncamera/processing/HdrRawMerge.java" \
  "$here/HdrMergeCli.java"
exec java -Xmx${HDRMERGE_HEAP:-6g} -cp "$build" HdrMergeCli "$@"
