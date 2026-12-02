#!/usr/bin/env python3
"""Create a finite, explicit recording matrix; no row is assumed tested."""

import argparse
import csv
import itertools
import json
from pathlib import Path

from report_io import write_json


COLORS = {
    "sdr8": {"bit_depth": 8, "transfer": "sdr", "camera_input": "STANDARD"},
    "sdr10": {"bit_depth": 10, "transfer": "sdr", "camera_input": "STANDARD_PRECISION_UNKNOWN"},
    "hlg10": {"bit_depth": 10, "transfer": "hlg", "camera_input": "EXACT_HLG10"},
    "hdr10": {"bit_depth": 10, "transfer": "pq", "camera_input": "EXACT_HDR10"},
}


def cases():
    rows = []
    for resolution, fps, color, bitrate, chroma in itertools.product(
        ("8k", "4k"), (30, 60, 50, 24), COLORS, (50, 100, 130, 160, 200),
        ("420", "422", "444"),
    ):
        width, height = (7680, 4320) if resolution == "8k" else (3840, 2160)
        rows.append({
            "id": f"{resolution}-{fps}-{color}-{bitrate}m-{chroma}",
            "width": width, "height": height, "fps": fps,
            "color": color, **COLORS[color],
            "requested_bitrate_mbps": bitrate,
            "chroma": {"420": "4:2:0", "422": "4:2:2", "444": "4:4:4"}[chroma],
            "status": "PENDING" if chroma == "420" else "NOT_IMPLEMENTED_IN_CURRENT_HEVC_BACKEND",
            "motion_stimulus": "UNKNOWN; user unavailable to aim phone at a moving scene",
            "actual_recording_tested": False,
            "reason": (
                "HEVC Main/Main10 route; public profile selection does not request RExt422/444. "
                "AVC range-profile probes are a separate route, not proven device-impossible."
                if chroma != "420" else None
            ),
            "evidence": [],
        })
    if len({r["id"] for r in rows}) != len(rows):
        raise ValueError("Duplicate recording matrix IDs")
    return rows


def write_csv(rows, path):
    fields = (
        "id", "width", "height", "fps", "color", "bit_depth", "transfer",
        "requested_bitrate_mbps", "chroma", "status", "actual_recording_tested", "reason",
    )
    with path.open("x", newline="") as output:
        writer = csv.DictWriter(output, fieldnames=fields, extrasaction="ignore")
        writer.writeheader()
        writer.writerows(rows)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, required=True, help="New matrix directory")
    args = parser.parse_args()
    args.output.mkdir(parents=True, exist_ok=False)
    rows = cases()
    manifest = {
        "scope": "Initial finite grid, not every possible real-valued bitrate or FPS",
        "lens": "main1x",
        "audio": "original MIC stereo48kHz AAC",
        "case_count": len(rows),
        "current_backend_pending_cases": sum(r["status"] == "PENDING" for r in rows),
        "not_implemented_backend_cases": sum(r["status"] != "PENDING" for r in rows),
        "policy": [
            "No success/failure inference from a different resolution/FPS/color/bitrate case.",
            "Advertised limits alone do not reject experimental requests.",
            "No silent parameter fallback or retry; preserve all partial captures.",
            "Actual output depth, chroma, HDR tags and measured cadence must be inspected.",
            "Stop batch on changed boot/service ownership, unsafe thermal state or low storage.",
            "Freeze claims remain inconclusive without a known moving stimulus.",
        ],
        "cases": rows,
    }
    write_json(args.output / "matrix.json", manifest)
    write_csv(rows, args.output / "matrix.csv")
    print(json.dumps({key: value for key, value in manifest.items() if key != "cases"}, indent=2))


if __name__ == "__main__":
    main()
