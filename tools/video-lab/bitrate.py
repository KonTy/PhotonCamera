#!/usr/bin/env python3
"""Inspect local, already-decoded video bitrate without recording or changing the phone."""

import argparse
from fractions import Fraction
import hashlib
import json
import math
from pathlib import Path
import subprocess

from analyze import command_json, require_requested_bitrate_mbps
from report_io import write_json


def exact_integer(value):
    if type(value) not in (int, str):
        raise ValueError("Packet PTS, duration and size must be exact integers")
    return int(value)


def packet_bitrate(packets, time_base):
    tick = Fraction(time_base)
    if tick <= 0 or not packets:
        raise ValueError("A positive video time base and nonempty packets are required")
    rows = [(exact_integer(p["pts"]), exact_integer(p["duration"]), exact_integer(p["size"]),
             "K" in p.get("flags", "")) for p in packets]
    if any(duration <= 0 or size <= 0 for _, duration, size, _ in rows):
        raise ValueError("Video packet duration and size must be positive")
    if len({pts for pts, _, _, _ in rows}) != len(rows):
        raise ValueError("Expected one video packet per unique presentation timestamp")
    first = min(pts for pts, _, _, _ in rows)
    span = (max(pts + duration for pts, duration, _, _ in rows) - first) * tick
    count = math.ceil(span / 5)
    if count > 100_000:
        raise ValueError("Packet timeline exceeds the bounded five-second window report")
    windows = []
    for index in range(count):
        start, end = Fraction(index * 5), min(Fraction((index + 1) * 5), span)
        windows.append({
            "start_seconds": float(start), "end_seconds": float(end),
            "duration_seconds": float(end - start), "full_five_seconds": end - start == 5,
            "packet_count": 0, "bytes": 0, "key_packet_count": 0, "key_packet_bytes": 0,
        })
    for pts, _, size, key in rows:
        window = windows[int((pts - first) * tick // 5)]
        window["packet_count"] += 1
        window["bytes"] += size
        window["key_packet_count"] += int(key)
        window["key_packet_bytes"] += size if key else 0
    for index, window in enumerate(windows):
        duration = min(Fraction((index + 1) * 5), span) - index * 5
        window["video_payload_mbps"] = float(Fraction(window["bytes"] * 8, 1_000_000) / duration)
    total = sum(size for _, _, size, _ in rows)
    return {
        "video_packets": len(rows), "video_payload_bytes": total,
        "packet_span_seconds": float(span), "packet_span_exact_seconds": str(span),
        "video_payload_mbps": float(Fraction(total * 8, 1_000_000) / span),
        "windows": windows,
        "window_assignment": "Whole packet bytes assigned by presentation timestamp; not network-rate measurement",
    }


def inspect(analysis_path, output):
    raw_analysis = analysis_path.read_bytes()
    analysis = json.loads(raw_analysis)
    if (analysis["status"] != "LOCAL_DECODE_ANALYSIS_COMPLETE"
            or analysis["request_mismatches"]
            or analysis["full_video_audio_decode"] not in ("PASS", "VIDEO_PASS_NO_AUDIO_PRESENT")):
        raise ValueError("A completed, request-matching full-video decode report is required")
    source = Path(analysis["input"]).resolve(strict=True)
    with source.open("rb") as stream:
        digest = hashlib.file_digest(stream, "sha256").hexdigest()
    if digest != analysis["capture_sha256"]:
        raise ValueError("Recording no longer matches its full-decode report")
    requested_bitrate = require_requested_bitrate_mbps(
        analysis["video"]["requested_bitrate_mbps"])
    packet_data = command_json(
        ["ffprobe", "-v", "error", "-threads", "1", "-select_streams", "v:0",
         "-show_packets", "-show_entries", "packet=pts,size,duration,flags",
         "-of", "json", str(source)],
        output / "video-packets.json", output / "tool-stderr.log", 1800)
    raw_frames = (analysis_path.parent / "video-frames.json").read_bytes()
    frames = json.loads(raw_frames)["frames"]
    packets = packet_data["packets"]
    points = [frame.get("pts") for frame in frames]
    if any(type(point) is not int for point in points):
        raise ValueError("Decoded frame PTS must be exact integers")
    if (len(packets) != len(frames) or len(frames) != analysis["decoded_timing"]["decoded_frames"]
            or sorted(exact_integer(p["pts"]) for p in packets) != points):
        raise ValueError("Video packet timestamps do not match every decoded frame")
    report = packet_bitrate(packets, analysis["decoded_timing"]["time_base"])
    report.update({
        "status": "LOCAL_PACKET_BITRATE_ANALYSIS_COMPLETE", "input": str(source),
        "capture_sha256": digest, "full_decode_report": str(analysis_path),
        "full_decode_report_sha256": hashlib.sha256(raw_analysis).hexdigest(),
        "decoded_frame_report_sha256": hashlib.sha256(raw_frames).hexdigest(),
        "packet_report_sha256": hashlib.sha256((output / "video-packets.json").read_bytes()).hexdigest(),
        "requested_bitrate_mbps": requested_bitrate,
        "requested_bitrate_known": requested_bitrate is not None,
        "observed_to_requested_ratio": (
            report["video_payload_mbps"] / requested_bitrate
            if requested_bitrate is not None else None
        ),
        "effective_bitrate_conformance": "UNQUALIFIED_BY_PAYLOAD_DIAGNOSTIC",
        "scope": "ENCODED_VIDEO_BYTES_NOT_ENCODER_POLICY_OR_PHYSICAL_QUALITY",
        "limitations": [
            "Requested bitrate and recorder metrics do not establish the encoder's effective rate-control mode.",
            "Window variability alone does not identify a clamp, fallback or scene-dependent encoder cause.",
            "No new capture, decode, physical quality or device-wide qualification is performed.",
        ],
    })
    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--analysis", type=Path, required=True, help="Existing analyze.py report.json")
    parser.add_argument("--output", type=Path, required=True, help="New report directory; never overwritten")
    args = parser.parse_args()
    output = args.output.resolve()
    output.mkdir(parents=True, exist_ok=False)
    try:
        report = inspect(args.analysis.resolve(strict=True), output)
    except (OSError, ValueError, KeyError, TypeError, subprocess.SubprocessError) as error:
        write_json(output / "report.json", {
            "status": "FAILED_NO_QUALIFICATION",
            "error_type": type(error).__name__, "error": str(error),
        })
        raise
    write_json(output / "report.json", report)
    print(json.dumps(report, indent=2))


if __name__ == "__main__":
    main()
