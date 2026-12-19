#!/bin/sh
set -e
cd "$(dirname "$0")"
out=$(mktemp -d)
javac -d "$out" $(find java -name '*.java') java-test/*.java
java -cp "$out" PanoramaCoreTest
java -cp "$out" StitchStagesTest
java -cp "$out" BlendHomographyTest
java -cp "$out" EndToEndStitchTest
java -cp "$out" BundleAdjustWarpTest
java -cp "$out" LatencyTest
java -cp "$out" ControllerTest
rm -rf "$out"
