#!/bin/sh
set -e
cd "$(dirname "$0")"
out=$(mktemp -d)
javac -d "$out" $(find java -name '*.java') java-test/*.java
java -cp "$out" ModesTest
rm -rf "$out"
