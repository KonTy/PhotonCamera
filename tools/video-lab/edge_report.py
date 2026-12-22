"""Combine measured edge results and a complete untested grid without promoting guesses."""

import argparse
import csv
import json
from pathlib import Path

from edges import ordered_cases

FIELDS = [
    "camera",
    "size",
    "fpsRequested",
    "codecRequested",
    "color",
    "mbpsRequested",
    "route",
    "status",
    "actualSize",
    "codec",
    "format",
    "transfer",
    "primaries",
    "fps",
    "mbps",
    "bitrateDeltaPct",
    "seconds",
    "gaps",
    "maxGapMs",
    "audio",
    "avStartMs",
    "avDurationMs",
    "version",
    "sensorFps",
    "bufferLosses",
    "blackSeconds",
]


def rows(profile, paths, camera, full):
    cases = dict.fromkeys(ordered_cases(profile))
    observed = {}
    for path in paths:
        for line in path.read_text().splitlines():
            item = json.loads(line)
            key = item["case"]
            if key not in cases or item["camera"] != camera:
                raise ValueError(f"Unexpected trial: {key}, camera {item['camera']}")
            observed.setdefault(key, []).append(item)
    for spec in cases:
        if spec not in observed and not full:
            continue
        for item in observed.get(spec, [{"status": "untested"}]):
            yield [
                camera,
                *spec.split(":"),
                *[item.get(field, "") for field in FIELDS[7:]],
            ]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--camera", default="2")
    parser.add_argument("--profile", default="find-x9-ultra.json")
    parser.add_argument("--full", action="store_true")
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("inputs", nargs="+", type=Path)
    args = parser.parse_args()
    with args.output.open("x", newline="") as out:
        writer = csv.writer(out, lineterminator="\n")
        writer.writerow(FIELDS)
        writer.writerows(rows(args.profile, args.inputs, args.camera, args.full))


if __name__ == "__main__":
    main()
