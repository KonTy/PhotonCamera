#!/usr/bin/env python3
"""Analyze a local recording without network services or AI inference.

Use --fps-probe to accept any measured FPS and assess irregular gaps against
the median delivered cadence, rather than interpreting an unmet request as loss.
"""

import argparse
from fractions import Fraction
import hashlib
import json
import math
from pathlib import Path
import statistics
import subprocess
import tempfile

from report_io import write_json


THUMB_WIDTH = 160
THUMB_HEIGHT = 90
MAX_REQUESTED_BITRATE_MBPS = 2147


def require_requested_bitrate_mbps(value):
    if value is None:
        return None
    if (type(value) not in (int, float) or not math.isfinite(value)
            or value <= 0 or value > MAX_REQUESTED_BITRATE_MBPS):
        raise ValueError(
            f"Requested bitrate must be finite and within 1-{MAX_REQUESTED_BITRATE_MBPS} Mbit/s")
    return value


def color_range_mismatch(requested, actual):
    if requested is None:
        return None
    expected = {"limited": "tv", "full": "pc"}[requested]
    if actual == expected:
        return None
    return {"field": "color_range", "requested": expected, "actual": actual}


def video_timing(frames, time_base, target_fps, fps_probe=False):
    tick, rate = Fraction(time_base), Fraction(target_fps)
    if tick <= 0 or rate <= 0 or len(frames) < 2:
        raise ValueError("Positive time base/FPS and at least two decoded frames required")
    points = [frame.get("pts") for frame in frames]
    if any(type(point) is not int for point in points):
        raise ValueError("Decoded PTS missing; no nominal/best-effort timestamp substitution")
    gaps = [(right - left) * tick for left, right in zip(points, points[1:])]
    if any(gap <= 0 for gap in gaps):
        raise ValueError("Decoded PTS are not strictly monotonic")
    reference_rate = 1 / statistics.median(gaps) if fps_probe else rate
    events = []
    estimated_missing = 0
    for index, gap in enumerate(gaps):
        if gap * reference_rate > Fraction(3, 2):
            periods = gap * reference_rate
            nearest = (2 * periods.numerator + periods.denominator) // (
                2 * periods.denominator
            )
            missing = max(0, nearest - 1)
            estimated_missing += missing
            events.append({
                "after_frame_index": index,
                "gap_seconds": float(gap),
                "requested_frame_periods": float(gap * rate),
                "reference_frame_periods": float(periods),
                "estimated_missing_intervals": missing,
            })
    span = (points[-1] - points[0]) * tick
    missing_per_minute = estimated_missing * 60 / span
    sustained = span >= 60
    budget_status = (
        "UNQUALIFIED_FPS_PROBE" if fps_probe else
        "UNQUALIFIED_SHORT_CLIP" if not sustained else
        "EXCEEDS_TIMING_BUDGET" if missing_per_minute > 2 else
        "WITHIN_OBSERVED_TIMING_BUDGET"
    )
    return {
        "decoded_frames": len(points),
        "raw_pts_strictly_monotonic": True,
        "time_base": str(tick),
        "requested_fps": str(rate),
        "observed_fps_first_to_last": float((len(points) - 1) / span),
        "first_pts_seconds": float(points[0] * tick),
        "last_pts_seconds": float(points[-1] * tick),
        "first_to_last_span_seconds": float(span),
        "min_gap_seconds": float(min(gaps)),
        "median_gap_seconds": float(statistics.median(gaps)),
        "max_gap_seconds": float(max(gaps)),
        "gap_reference": "MEDIAN_DECODED_PTS_CADENCE" if fps_probe else "REQUESTED_FPS",
        "gap_reference_fps": float(reference_rate),
        "gaps_over_1_5_requested_periods": sum(gap * rate > Fraction(3, 2) for gap in gaps),
        "gaps_over_1_5_reference_periods": len(events),
        "estimated_missing_frame_intervals": estimated_missing,
        "encoded_delivery_budget": {
            "status": budget_status,
            "estimated_missing_intervals_per_minute": float(missing_per_minute),
            "maximum_intervals_per_minute": 2,
            "minimum_span_seconds": 60,
            "limitation": "A sustained requested-cadence timing screen, not proof of exact "
                          "sensor-drop counts or absence of repeated frame content.",
        },
        "largest_gap_events": sorted(events, key=lambda e: e["gap_seconds"], reverse=True)[:20],
        "limitation": "Gap estimates are not exact sensor-drop counts; jitter/VFR can also cause gaps. "
                     "In FPS-probe mode, requested-cadence differences are not skipped-frame estimates; "
                     "irregular gaps are assessed against median delivered cadence.",
    }


def repeat_metrics(hashes, thumbnails, mad_threshold=0.5, changed_threshold=0.01):
    if not 0 <= mad_threshold <= 255 or not 0 <= changed_threshold <= 1:
        raise ValueError("Invalid repeat-comparison thresholds")
    if len(hashes) != len(thumbnails) or len(hashes) < 2:
        raise ValueError("Hash/thumbnail counts must agree and contain at least two frames")
    frame_bytes = THUMB_WIDTH * THUMB_HEIGHT
    if any(len(frame) != frame_bytes for frame in thumbnails):
        raise ValueError("Truncated comparison frame")
    exact_pairs, near_pairs, mean_differences = [], [], []
    longest_run = current_run = 0
    for index in range(1, len(hashes)):
        if hashes[index] == hashes[index - 1]:
            exact_pairs.append(index)
        differences = [
            abs(a - b) for a, b in zip(thumbnails[index - 1], thumbnails[index])
        ]
        mean = sum(differences) / frame_bytes
        changed = sum(delta > 2 for delta in differences) / frame_bytes
        mean_differences.append(mean)
        if mean <= mad_threshold and changed <= changed_threshold:
            near_pairs.append(index)
            current_run += 1
            longest_run = max(longest_run, current_run)
        else:
            current_run = 0
    return {
        "frames_compared": len(hashes),
        "exact_native_decoded_repeat_pairs": len(exact_pairs),
        "first_exact_repeat_frame_indices": exact_pairs[:20],
        "near_repeat_candidate_pairs": len(near_pairs),
        "first_near_repeat_frame_indices": near_pairs[:20],
        "longest_near_repeat_run_intervals": longest_run,
        "median_adjacent_luma_mean_absolute_difference": statistics.median(mean_differences),
        "comparison": {
            "thumbnail": f"{THUMB_WIDTH}x{THUMB_HEIGHT} grayscale8",
            "mean_absolute_difference_max": mad_threshold,
            "fraction_pixels_differing_by_more_than_2_max": changed_threshold,
            "exact_hash": "SHA256 of native-format decoded frames",
        },
        "limitation": (
            "Repeated imagery is not proof of dropped sensor frames. Static scenes can "
            "legitimately match; lossy encoding can hide repeated source images. "
            "Use a continuously moving scene/counter to assess freezes. "
            "Downscaled comparisons do not measure sensor bit precision."
        ),
    }


def audio_timing(frames, stream):
    if len(frames) < 2:
        raise ValueError("At least two decoded audio frames required")
    tick = Fraction(stream["time_base"])
    sample_rate = int(stream["sample_rate"])
    points = [frame.get("pts") for frame in frames]
    counts = [frame.get("nb_samples") for frame in frames]
    if tick <= 0 or sample_rate <= 0:
        raise ValueError("Invalid audio time base/sample rate")
    if any(type(p) is not int for p in points) or any(
        type(count) is not int or count <= 0 for count in counts
    ):
        raise ValueError("Missing decoded audio PTS/sample count")
    if any(right <= left for left, right in zip(points, points[1:])):
        raise ValueError("Decoded audio PTS are not strictly monotonic")
    residuals = [
        (right - left) * tick - Fraction(count, sample_rate)
        for left, right, count in zip(points, points[1:], counts)
    ]
    return {
        "decoded_frames": len(frames),
        "samples_per_channel": sum(counts),
        "decoded_sample_duration_seconds": sum(counts) / sample_rate,
        "raw_pts_strictly_monotonic": True,
        "first_pts_seconds": float(points[0] * tick),
        "last_frame_end_seconds": float(points[-1] * tick + Fraction(counts[-1], sample_rate)),
        "gaps_above_one_timebase_tick": sum(delta > tick for delta in residuals),
        "overlaps_above_one_timebase_tick": sum(delta < -tick for delta in residuals),
        "max_absolute_continuity_error_seconds": float(max(map(abs, residuals))),
    }


def pixel_description(stream, formats):
    name = stream["pix_fmt"]
    matches = [item for item in formats if item["name"] == name]
    if len(matches) != 1:
        raise ValueError(f"No unique FFmpeg pixel-format descriptor for {name}")
    fmt = matches[0]
    depths = sorted({component["bit_depth"] for component in fmt["components"]})
    subsampling = {
        (1, 1): "4:2:0", (1, 0): "4:2:2", (0, 0): "4:4:4",
        (0, 1): "4:4:0", (2, 0): "4:1:1", (2, 2): "4:1:0",
    }.get((fmt.get("log2_chroma_w"), fmt.get("log2_chroma_h")))
    if fmt["flags"]["rgb"] or fmt["nb_components"] < 3:
        subsampling = None
    return {
        "pixel_format": name,
        "component_bit_depths": depths,
        "chroma_subsampling": subsampling,
        "profile": stream.get("profile"),
        "color_range": stream.get("color_range"),
        "color_space": stream.get("color_space"),
        "color_transfer": stream.get("color_transfer"),
        "color_primaries": stream.get("color_primaries"),
        "hdr_transfer_signalling": {
            "arib-std-b67": "HLG", "smpte2084": "PQ",
        }.get(stream.get("color_transfer")),
        "limitation": "Encoded depth/HDR tags do not establish native sensor depth, HDR capture or color accuracy.",
    }


def command_json(argv, path, error_log, timeout):
    with path.open("x") as output, error_log.open("ab") as errors:
        subprocess.run(argv, stdout=output, stderr=errors, check=True, timeout=timeout)
    return json.loads(path.read_text())


def analyze(args, output):
    requested_bitrate = require_requested_bitrate_mbps(args.requested_bitrate_mbps)
    source = args.input.resolve(strict=True)
    if not source.is_file():
        raise ValueError("Input must be a local regular file")
    error_log = output / "tool-stderr.log"
    base = ["ffprobe", "-v", "error", "-threads", "1"]
    probe = command_json(
        base + ["-show_streams", "-show_format", "-of", "json", str(source)],
        output / "streams.json", error_log, args.timeout,
    )
    video = [s for s in probe["streams"] if s["codec_type"] == "video"]
    audio = [s for s in probe["streams"] if s["codec_type"] == "audio"]
    if len(video) != 1 or len(audio) > 1:
        raise ValueError("Expected one video stream and at most one audio stream")
    if args.require_audio and not audio:
        raise ValueError("Expected audio stream missing")
    video = video[0]
    formats = command_json(
        base + ["-show_pixel_formats", "-of", "json"],
        output / "pixel-formats.json", error_log, args.timeout,
    )["pixel_formats"]
    pixels = pixel_description(video, formats)
    frames = command_json(
        base + ["-select_streams", "v:0", "-show_frames", "-show_entries",
                "frame=pts,key_frame,pict_type", "-of", "json", str(source)],
        output / "video-frames.json", error_log, args.timeout,
    )["frames"]
    timing = video_timing(frames, video["time_base"], args.target_fps, args.fps_probe)
    audio_result = None
    if audio:
        audio_frames = command_json(
            base + ["-select_streams", "a:0", "-show_frames", "-show_entries",
                    "frame=pts,nb_samples", "-of", "json", str(source)],
            output / "audio-frames.json", error_log, args.timeout,
        )["frames"]
        audio_result = audio_timing(audio_frames, audio[0])
    with tempfile.TemporaryDirectory(prefix="decoded-local-", dir=output) as temp:
        thumbs = Path(temp) / "comparison.gray"
        hashes_path = output / "native-frame-sha256.txt"
        command = [
            "ffmpeg", "-nostdin", "-hide_banner", "-v", "error", "-xerror",
            "-threads", "1", "-filter_threads", "1", "-noautorotate", "-i", str(source),
            "-map", "0:v:0", "-c:v", "rawvideo", "-pix_fmt", video["pix_fmt"],
            "-threads:v", "1", "-fps_mode", "passthrough",
            "-enc_time_base", video["time_base"],
            "-f", "framemd5", "-hash", "sha256", str(hashes_path),
            "-map", "0:v:0", "-vf",
            f"scale={THUMB_WIDTH}:{THUMB_HEIGHT}:flags=area,format=gray",
            "-c:v", "rawvideo", "-threads:v", "1", "-fps_mode", "passthrough",
            "-enc_time_base", video["time_base"],
            "-f", "rawvideo", str(thumbs),
        ]
        if audio:
            command += ["-map", "0:a:0", "-f", "null", "-"]
        with error_log.open("ab") as errors:
            subprocess.run(
                command, stdout=subprocess.DEVNULL, stderr=errors,
                check=True, timeout=args.timeout,
            )
        hashes = [
            line.rsplit(",", 1)[1].strip()
            for line in hashes_path.read_text().splitlines()
            if line.strip() and not line.startswith("#")
        ]
        frame_bytes = THUMB_WIDTH * THUMB_HEIGHT
        if len(hashes) != len(frames) or thumbs.stat().st_size != len(frames) * frame_bytes:
            raise ValueError("Decoded frame counts disagree; no freeze/timing qualification")
        with thumbs.open("rb") as raw:
            thumbnails = [raw.read(frame_bytes) for _ in frames]
        repeats = repeat_metrics(hashes, thumbnails, args.repeat_mad, args.repeat_changed)
    if error_log.read_text().strip():
        raise ValueError("FFmpeg/ffprobe emitted errors; inspect tool-stderr.log")
    mismatches = []
    for label, expected, actual in (
        ("width", args.expect_width, video["width"]),
        ("height", args.expect_height, video["height"]),
        ("bit_depth", args.expect_bit_depth, pixels["component_bit_depths"][0]
         if len(pixels["component_bit_depths"]) == 1 else None),
        ("chroma", args.expect_chroma, pixels["chroma_subsampling"]),
        ("audio_channels", args.expect_audio_channels, audio[0].get("channels") if audio else None),
        ("audio_sample_rate", args.expect_audio_sample_rate,
         int(audio[0]["sample_rate"]) if audio else None),
    ):
        if expected is not None and expected != actual:
            mismatches.append({"field": label, "requested": expected, "actual": actual})
    if args.expect_transfer:
        actual = pixels["hdr_transfer_signalling"] or "SDR_OR_UNSPECIFIED"
        expected = {"hlg": "HLG", "pq": "PQ", "sdr": "SDR_OR_UNSPECIFIED"}[args.expect_transfer]
        if actual != expected:
            mismatches.append({"field": "transfer", "requested": expected, "actual": actual})
        if args.expect_transfer in ("hlg", "pq"):
            if pixels["color_primaries"] != "bt2020":
                mismatches.append({
                    "field": "hdr_primaries", "requested": "bt2020",
                    "actual": pixels["color_primaries"],
                })
            if pixels["color_space"] not in ("bt2020nc", "bt2020c"):
                mismatches.append({
                    "field": "hdr_matrix", "requested": "bt2020nc or bt2020c",
                    "actual": pixels["color_space"],
                })
    color_range = color_range_mismatch(args.expect_color_range, pixels["color_range"])
    if color_range is not None:
        mismatches.append(color_range)
    requested_fps = float(Fraction(args.target_fps))
    fps_deviation = None
    if abs(timing["observed_fps_first_to_last"] / requested_fps - 1) > args.fps_tolerance:
        fps_deviation = {
            "field": "average_fps", "requested": requested_fps,
            "actual": timing["observed_fps_first_to_last"],
            "relative_tolerance": args.fps_tolerance,
        }
        if not args.fps_probe:
            mismatches.append(fps_deviation)
    bitrate = video.get("bit_rate")
    average_mbps = int(bitrate) / 1_000_000 if bitrate not in (None, "N/A") else None
    with source.open("rb") as raw:
        digest = hashlib.file_digest(raw, "sha256").hexdigest()
    return {
        "status": "DECODED_WITH_REQUEST_MISMATCHES" if mismatches else "LOCAL_DECODE_ANALYSIS_COMPLETE",
        "input": str(source),
        "capture_sha256": digest,
        "capture_bytes": source.stat().st_size,
        "analysis_local_only": True,
        "video": {
            "codec": video["codec_name"], "width": video["width"], "height": video["height"],
            "duration_seconds": video.get("duration"), "pixels_and_color": pixels,
            "average_stream_mbps": average_mbps,
            "requested_bitrate_mbps": requested_bitrate,
            "bitrate_note": "VBR can undershoot a requested bitrate; this alone is not proof of a forced fallback.",
        },
        "decoded_timing": timing,
        "repeated_frame_candidates": repeats,
        "audio_stream": audio[0] if audio else None,
        "decoded_audio": audio_result,
        "fps_policy": "MEASURED_FPS_IS_SUCCESS" if args.fps_probe else "STRICT_REQUESTED_FPS",
        "fps_request_deviation": fps_deviation,
        "request_mismatches": mismatches,
        "full_video_audio_decode": "PASS" if audio else "VIDEO_PASS_NO_AUDIO_PRESENT",
        "limits": [
            "No AI inference, upload, external server or network request is used.",
            "No endurance claim from a short clip; nominal container FPS is not observed FPS.",
            "Native sensor resolution and the exact capture/encoder stage of any loss remain unknown.",
        ],
    }


def parser():
    result = argparse.ArgumentParser(description=__doc__)
    result.add_argument("input", type=Path, help="Local recording; never uploaded")
    result.add_argument("--output", type=Path, required=True, help="New report directory; never overwritten")
    result.add_argument("--target-fps", required=True, help="Requested fixed FPS, e.g.30,50,60 or30000/1001")
    result.add_argument("--fps-probe", action="store_true",
                        help="Accept any measured FPS; assess gaps against median delivered cadence")
    result.add_argument("--fps-tolerance", type=float, default=0.02,
                        help="Relative average FPS mismatch threshold; individual gaps remain reported")
    result.add_argument("--requested-bitrate-mbps", type=float)
    result.add_argument("--expect-width", type=int)
    result.add_argument("--expect-height", type=int)
    result.add_argument("--expect-bit-depth", type=int, choices=(8, 10, 12))
    result.add_argument("--expect-chroma", choices=("4:2:0", "4:2:2", "4:4:4"))
    result.add_argument("--expect-transfer", choices=("sdr", "hlg", "pq"))
    result.add_argument("--expect-color-range", choices=("limited", "full"))
    result.add_argument("--require-audio", action="store_true")
    result.add_argument("--expect-audio-channels", type=int)
    result.add_argument("--expect-audio-sample-rate", type=int)
    result.add_argument("--timeout", type=int, default=600, help="Per-tool deadline in seconds")
    result.add_argument("--repeat-mad", type=float, default=0.5)
    result.add_argument("--repeat-changed", type=float, default=0.01)
    return result


def main():
    args = parser().parse_args()
    require_requested_bitrate_mbps(args.requested_bitrate_mbps)
    if Fraction(args.target_fps) <= 0 or args.timeout <= 0 or not 0 <= args.fps_tolerance < 1:
        raise ValueError("Target FPS and timeout must be positive")
    output = args.output.resolve()
    output.mkdir(parents=True, exist_ok=False)
    try:
        report = analyze(args, output)
    except (OSError, ValueError, KeyError, subprocess.SubprocessError) as error:
        report = {
            "status": "FAILED_NO_QUALIFICATION",
            "error_type": type(error).__name__, "error": str(error),
            "analysis_local_only": True,
        }
        write_json(output / "report.json", report)
        raise
    write_json(output / "report.json", report)
    print(json.dumps(report, indent=2))
    if report["request_mismatches"]:
        raise SystemExit(2)


if __name__ == "__main__":
    main()
