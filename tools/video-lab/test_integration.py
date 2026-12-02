from fractions import Fraction
import hashlib
import importlib.util
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest


SPEC = importlib.util.spec_from_file_location("analyzer", Path(__file__).with_name("analyze.py"))
A = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(A)


class LocalDecodeTests(unittest.TestCase):
    def generate(self, source, visual, options, codec="ffv1"):
        subprocess.run(
            ["ffmpeg", "-nostdin", "-v", "error", "-filter_threads", "1",
             "-f", "lavfi", "-i", visual, "-t", "1", "-an",
             "-c:v", codec, "-threads", "1", *options, str(source)],
            check=True, timeout=30,
        )

    def analyze(self, source, output, *extra):
        args = A.parser().parse_args([
            str(source), "--output", str(output), "--target-fps", "30",
            "--timeout", "30", *extra,
        ])
        output.mkdir()
        return A.analyze(args, output)

    def test_bitrate_cli_links_real_decode_packets_and_media_without_overwriting(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            source = root / "moving.mkv"
            self.generate(source, "testsrc2=s=160x90:r=30", ["-pix_fmt", "yuv420p"])
            analysis = root / "analysis"
            subprocess.run(
                [sys.executable, "-B", str(Path(__file__).with_name("analyze.py")), str(source),
                 "--output", str(analysis), "--target-fps", "30", "--timeout", "30"],
                check=True, capture_output=True, timeout=45,
            )
            output = root / "bitrate"
            command = [
                sys.executable, "-B", str(Path(__file__).with_name("bitrate.py")),
                "--analysis", str(analysis / "report.json"), "--output", str(output),
            ]
            result = subprocess.run(command, check=True, capture_output=True, text=True, timeout=30)
            raw_report = (output / "report.json").read_bytes()
            report = json.loads(raw_report)
            self.assertEqual(json.loads(result.stdout), report)
            self.assertEqual(report["status"], "LOCAL_PACKET_BITRATE_ANALYSIS_COMPLETE")
            self.assertEqual(report["video_packets"], 30)
            for key, path in (
                    ("capture_sha256", source),
                    ("full_decode_report_sha256", analysis / "report.json"),
                    ("decoded_frame_report_sha256", analysis / "video-frames.json"),
                    ("packet_report_sha256", output / "video-packets.json")):
                self.assertEqual(report[key], hashlib.sha256(path.read_bytes()).hexdigest())
            repeated = subprocess.run(command, capture_output=True, timeout=30)
            self.assertNotEqual(repeated.returncode, 0)
            self.assertEqual((output / "report.json").read_bytes(), raw_report)

    def test_bitrate_cli_rejects_changed_media_frames_and_failed_decode_with_receipts(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            source = root / "moving.mkv"
            self.generate(source, "testsrc2=s=160x90:r=30", ["-pix_fmt", "yuv420p"])
            original_media = source.read_bytes()
            analysis = root / "analysis"
            original_report = self.analyze(source, analysis)
            frame_path = analysis / "video-frames.json"
            original_frames = frame_path.read_bytes()
            for failure in (
                    "changed-media", "changed-frame-pts", "fractional-frame-pts", "failed-decode"):
                with self.subTest(failure=failure):
                    source.write_bytes(original_media)
                    frame_path.write_bytes(original_frames)
                    report = dict(original_report)
                    if failure == "changed-media":
                        source.write_bytes(b"no longer the analyzed recording")
                    elif failure in ("changed-frame-pts", "fractional-frame-pts"):
                        frames = json.loads(original_frames)
                        frames["frames"][0]["pts"] += (
                            0.5 if failure == "fractional-frame-pts" else 1)
                        frame_path.write_text(json.dumps(frames))
                    else:
                        report["full_video_audio_decode"] = "FAILED"
                    (analysis / "report.json").write_text(json.dumps(report))
                    output = root / failure
                    result = subprocess.run(
                        [sys.executable, "-B", str(Path(__file__).with_name("bitrate.py")),
                         "--analysis", str(analysis / "report.json"), "--output", str(output)],
                        capture_output=True, timeout=30,
                    )
                    self.assertNotEqual(result.returncode, 0)
                    failure_report = json.loads((output / "report.json").read_text())
                    self.assertEqual(failure_report["status"], "FAILED_NO_QUALIFICATION")
                    self.assertEqual(failure_report["error_type"], "ValueError")
                    self.assertNotIn("capture_sha256", failure_report)

    def test_lossless_static_scene_has_repeats_but_no_timing_gaps(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            source = root / "static.mkv"
            self.generate(source, "color=c=gray:s=160x90:r=30", ["-pix_fmt", "yuv420p"])
            report = self.analyze(source, root / "result")
            self.assertEqual(report["decoded_timing"]["estimated_missing_frame_intervals"], 0)
            self.assertEqual(report["repeated_frame_candidates"]["exact_native_decoded_repeat_pairs"], 29)
            self.assertFalse(any((root / "result").glob("decoded-local-*")))
            rows = [
                line.split(",")
                for line in (root / "result/native-frame-sha256.txt").read_text().splitlines()
                if line.strip() and not line.startswith("#")
            ]
            tick_line = next(
                line for line in (root / "result/native-frame-sha256.txt").read_text().splitlines()
                if line.startswith("#tb 0:")
            )
            tick = Fraction(tick_line.split(":", 1)[1].strip())
            expected = json.loads((root / "result/video-frames.json").read_text())["frames"]
            original_tick = Fraction(
                json.loads((root / "result/streams.json").read_text())["streams"][0]["time_base"]
            )
            self.assertEqual(
                [int(row[2]) * tick for row in rows],
                [frame["pts"] * original_tick for frame in expected],
            )

    def test_intentionally_missing_frames_are_detected(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            source = root / "gapped.mkv"
            self.generate(
                source, "testsrc2=s=160x90:r=30",
                ["-vf", "select=not(eq(n\\,3)+eq(n\\,7))", "-fps_mode", "passthrough",
                 "-pix_fmt", "yuv420p"],
            )
            report = self.analyze(source, root / "result")
            self.assertEqual(report["decoded_timing"]["decoded_frames"], 28)
            self.assertEqual(report["decoded_timing"]["estimated_missing_frame_intervals"], 2)
            self.assertEqual(report["decoded_timing"]["gaps_over_1_5_requested_periods"], 2)

    def test_sustained_missing_frames_fail_budget_despite_passing_average_rate(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            source = root / "sustained-gapped.mkv"
            subprocess.run(
                ["ffmpeg", "-nostdin", "-v", "error", "-filter_threads", "1",
                 "-f", "lavfi", "-i", "testsrc2=s=160x90:r=30", "-t", "61", "-an",
                 "-vf", "select=not(between(n\\,10\\,12))", "-fps_mode", "passthrough",
                 "-c:v", "ffv1", "-threads", "1", "-pix_fmt", "yuv420p", str(source)],
                check=True, timeout=30,
            )
            report = self.analyze(source, root / "result")
            self.assertEqual(report["request_mismatches"], [])
            self.assertEqual(report["decoded_timing"]["estimated_missing_frame_intervals"], 3)
            self.assertEqual(report["decoded_timing"]["encoded_delivery_budget"]["status"],
                             "EXCEEDS_TIMING_BUDGET")

    def test_close_distinct_source_pts_are_not_rounded_into_duplicate_dts(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            source = root / "close-pts.mp4"
            self.generate(
                source, "testsrc2=s=160x90:r=30",
                ["-vf", "settb=1/90000,setpts=if(eq(N\\,4)\\,9001\\,N*3000)",
                 "-fps_mode", "passthrough", "-enc_time_base", "1/90000",
                 "-video_track_timescale", "90000", "-pix_fmt", "yuv420p",
                 "-x265-params", "pools=none:frame-threads=1:log-level=error:bframes=0"],
                codec="libx265",
            )
            report = self.analyze(source, root / "result")
            frames = json.loads((root / "result/video-frames.json").read_text())["frames"]
            self.assertEqual([frame["pts"] for frame in frames[3:5]], [9000, 9001])
            self.assertEqual(report["decoded_timing"]["decoded_frames"], 30)
            self.assertTrue(report["decoded_timing"]["raw_pts_strictly_monotonic"])
            self.assertEqual((root / "result/tool-stderr.log").read_text(), "")
            self.assertEqual(report["repeated_frame_candidates"]["frames_compared"], 30)

    def test_10bit_hlg_tags_are_not_confused_with_sensor_hdr_proof(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            source = root / "ten-bit.mkv"
            self.generate(
                source, "testsrc2=s=160x90:r=30",
                ["-vf", "format=yuv420p10le,setparams=color_primaries=bt2020:"
                 "color_trc=arib-std-b67:colorspace=bt2020nc",
                 "-pix_fmt", "yuv420p10le", "-color_trc", "arib-std-b67",
                 "-color_primaries", "bt2020", "-colorspace", "bt2020nc",
                 "-x265-params", "pools=none:frame-threads=1:log-level=error"],
                codec="libx265",
            )
            report = self.analyze(
                source, root / "result", "--expect-bit-depth", "10",
                "--expect-chroma", "4:2:0", "--expect-transfer", "hlg",
            )
            self.assertEqual(report["request_mismatches"], [])
            pixels = report["video"]["pixels_and_color"]
            self.assertEqual(pixels["component_bit_depths"], [10])
            self.assertEqual(pixels["hdr_transfer_signalling"], "HLG")
            self.assertIn("do not establish native sensor", pixels["limitation"])

    def test_unexpected_subsampling_is_reported_instead_of_passed(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            source = root / "444.mkv"
            self.generate(source, "testsrc2=s=160x90:r=30", ["-pix_fmt", "yuv444p"])
            report = self.analyze(source, root / "result", "--expect-chroma", "4:2:0")
            self.assertEqual(report["status"], "DECODED_WITH_REQUEST_MISMATCHES")
            self.assertEqual(report["request_mismatches"], [
                {"field": "chroma", "requested": "4:2:0", "actual": "4:4:4"},
            ])

    def test_nominal_request_60_cannot_pass_actual_30(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            source = root / "thirty.mkv"
            self.generate(source, "testsrc2=s=160x90:r=30", ["-pix_fmt", "yuv420p"])
            report = self.analyze(source, root / "result", "--target-fps", "60")
            self.assertEqual(report["status"], "DECODED_WITH_REQUEST_MISMATCHES")
            self.assertEqual(report["request_mismatches"][0]["field"], "average_fps")
            self.assertGreater(report["decoded_timing"]["estimated_missing_frame_intervals"], 0)

    def test_fps_probe_accepts_500_requested_and_60_delivered(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            source = root / "sixty.mkv"
            self.generate(source, "testsrc2=s=160x90:r=60", ["-pix_fmt", "yuv420p"])
            report = self.analyze(source, root / "result", "--target-fps", "500", "--fps-probe")
            self.assertEqual(report["status"], "LOCAL_DECODE_ANALYSIS_COMPLETE")
            self.assertEqual(report["request_mismatches"], [])
            self.assertEqual(report["fps_request_deviation"]["requested"], 500)
            self.assertAlmostEqual(report["fps_request_deviation"]["actual"], 60, delta=0.1)
            self.assertEqual(report["decoded_timing"]["estimated_missing_frame_intervals"], 0)

    def test_actual_mono_cannot_pass_requested_stereo(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            source = root / "mono.mkv"
            subprocess.run(
                ["ffmpeg", "-nostdin", "-v", "error", "-filter_threads", "1",
                 "-f", "lavfi", "-i", "testsrc2=s=160x90:r=30",
                 "-f", "lavfi", "-i", "sine=frequency=440:sample_rate=48000",
                 "-t", "1", "-c:v", "ffv1", "-threads", "1",
                 "-c:a", "aac", "-ac", "1", str(source)],
                check=True, timeout=30,
            )
            report = self.analyze(
                source, root / "result", "--require-audio", "--expect-audio-channels", "2",
                "--expect-audio-sample-rate", "48000",
            )
            self.assertEqual(report["status"], "DECODED_WITH_REQUEST_MISMATCHES")
            self.assertEqual(report["request_mismatches"], [
                {"field": "audio_channels", "requested": 2, "actual": 1},
            ])


if __name__ == "__main__":
    unittest.main()
