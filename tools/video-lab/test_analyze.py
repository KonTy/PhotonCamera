import importlib.util
import errno
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

import report_io


SPEC = importlib.util.spec_from_file_location("analyzer", Path(__file__).with_name("analyze.py"))
A = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(A)


class ReportPersistenceTests(unittest.TestCase):
    def test_out_of_space_never_publishes_partial_or_truncates_previous_receipt(self):
        def partial_write(value, stream, **kwargs):
            stream.write('{"incomplete":')
            raise OSError(errno.ENOSPC, "No space left on device")

        for existing in (False, True):
            for operation in ("write", "fsync", "replace"):
                with self.subTest(existing=existing, operation=operation):
                    with tempfile.TemporaryDirectory() as directory:
                        target = Path(directory) / "report.json"
                        if existing:
                            report_io.write_json(target, {"status": "PENDING"})
                        before = target.read_bytes() if existing else None
                        failed = {
                            "write": ("json.dump", partial_write),
                            "fsync": ("os.fsync", OSError(errno.ENOSPC, "No space left")),
                            "replace": ("os.replace", OSError(errno.ENOSPC, "No space left")),
                        }[operation]
                        with patch("report_io." + failed[0], side_effect=failed[1]):
                            with self.assertRaises(OSError) as raised:
                                report_io.write_json(target, {"status": "COMPLETE"})
                        self.assertEqual(raised.exception.errno, errno.ENOSPC)
                        if existing:
                            self.assertEqual(target.read_bytes(), before)
                            self.assertEqual(json.loads(target.read_text()), {"status": "PENDING"})
                        else:
                            self.assertFalse(target.exists())
                        self.assertEqual(list(Path(directory).iterdir()),
                                         [target] if existing else [])


class VideoTimingTests(unittest.TestCase):
    def timing(self, points, fps="30"):
        return A.video_timing([{"pts": p} for p in points], "1/90000", fps)

    def test_exact_short_capture_cadence(self):
        result = self.timing([4437 + i * 2999 for i in range(267)])
        self.assertAlmostEqual(result["observed_fps_first_to_last"], 30.0100033344)
        self.assertEqual(result["estimated_missing_frame_intervals"], 0)

    def test_one_missing_interval(self):
        result = self.timing([0, 3000, 9000, 12000])
        self.assertEqual(result["estimated_missing_frame_intervals"], 1)
        self.assertEqual(result["gaps_over_1_5_requested_periods"], 1)

    def test_several_missing_intervals(self):
        self.assertEqual(self.timing([0, 3000, 15000])["estimated_missing_frame_intervals"], 3)

    def test_sustained_two_per_minute_budget_uses_missing_intervals_not_events(self):
        for missing, status in ((2, "WITHIN_OBSERVED_TIMING_BUDGET"),
                                (3, "EXCEEDS_TIMING_BUDGET")):
            points = [i * 3000 for i in range(1801) if i not in range(10, 10 + missing)]
            result = self.timing(points)
            self.assertEqual(result["gaps_over_1_5_requested_periods"], 1)
            self.assertEqual(result["estimated_missing_frame_intervals"], missing)
            self.assertEqual(result["encoded_delivery_budget"]["status"], status)
            self.assertEqual(
                result["encoded_delivery_budget"]["estimated_missing_intervals_per_minute"],
                missing,
            )

    def test_delivery_budget_normalizes_actual_span_and_does_not_round_up(self):
        points = [i * 3000 for i in range(2701) if i not in (10, 11, 12)]
        budget = self.timing(points)["encoded_delivery_budget"]
        self.assertEqual(budget["estimated_missing_intervals_per_minute"], 2)
        self.assertEqual(budget["status"], "WITHIN_OBSERVED_TIMING_BUDGET")
        points[-1] -= 1
        self.assertEqual(self.timing(points)["encoded_delivery_budget"]["status"],
                         "EXCEEDS_TIMING_BUDGET")

    def test_short_zero_gap_clip_and_sustained_probe_cannot_qualify_budget(self):
        self.assertEqual(self.timing([i * 3000 for i in range(1800)])
                         ["encoded_delivery_budget"]["status"], "UNQUALIFIED_SHORT_CLIP")
        result = A.video_timing([{"pts": i * 3000} for i in range(1801)],
                                "1/90000", "240", fps_probe=True)
        self.assertEqual(result["estimated_missing_frame_intervals"], 0)
        self.assertEqual(result["encoded_delivery_budget"]["status"], "UNQUALIFIED_FPS_PROBE")

    def test_boundary_and_just_above(self):
        self.assertEqual(self.timing([0, 4500])["gaps_over_1_5_requested_periods"], 0)
        self.assertEqual(self.timing([0, 4501])["gaps_over_1_5_requested_periods"], 1)

    def test_rational_requested_fps(self):
        result = self.timing([0, 3003, 6006], "30000/1001")
        self.assertAlmostEqual(result["observed_fps_first_to_last"], 30000 / 1001)

    def test_probe_500_delivered_60_is_not_skipped_frames(self):
        result = A.video_timing([{"pts": i * 1500} for i in range(61)],
                                "1/90000", "500", fps_probe=True)
        self.assertEqual(result["observed_fps_first_to_last"], 60)
        self.assertEqual(result["gap_reference"], "MEDIAN_DECODED_PTS_CADENCE")
        self.assertEqual(result["estimated_missing_frame_intervals"], 0)
        self.assertEqual(result["gaps_over_1_5_reference_periods"], 0)
        self.assertEqual(result["gaps_over_1_5_requested_periods"], 60)

    def test_probe_still_detects_irregular_delivered_cadence(self):
        result = A.video_timing([{"pts": p} for p in (0, 3000, 6000, 12000, 15000)],
                                "1/90000", "500", fps_probe=True)
        self.assertEqual(result["gap_reference_fps"], 30)
        self.assertEqual(result["estimated_missing_frame_intervals"], 1)
        self.assertEqual(result["gaps_over_1_5_reference_periods"], 1)

    def test_nonmonotonic_missing_and_short_rejected(self):
        for points in ([0], [0, None], [0, 0], [2, 1], [True, 3000]):
            with self.subTest(points=points), self.assertRaises(ValueError):
                self.timing(points)

    def test_nonpositive_rate_and_time_base(self):
        for base, fps in (("0", "30"), ("-1", "30"), ("1/90000", "0")):
            with self.assertRaises(ValueError):
                A.video_timing([{"pts": 0}, {"pts": 1}], base, fps)


class RepeatTests(unittest.TestCase):
    def frame(self, value):
        return bytes([value]) * (A.THUMB_WIDTH * A.THUMB_HEIGHT)

    def test_repeated_frozen_candidates(self):
        result = A.repeat_metrics(["a", "a", "a", "b"], [
            self.frame(10), self.frame(10), self.frame(10), self.frame(200),
        ])
        self.assertEqual(result["exact_native_decoded_repeat_pairs"], 2)
        self.assertEqual(result["near_repeat_candidate_pairs"], 2)
        self.assertEqual(result["longest_near_repeat_run_intervals"], 2)

    def test_hash_difference_can_still_be_near_repeat(self):
        result = A.repeat_metrics(["a", "b"], [self.frame(10), self.frame(10)])
        self.assertEqual(result["exact_native_decoded_repeat_pairs"], 0)
        self.assertEqual(result["near_repeat_candidate_pairs"], 1)

    def test_motion_not_flagged(self):
        result = A.repeat_metrics(["a", "b"], [self.frame(10), self.frame(20)])
        self.assertEqual(result["near_repeat_candidate_pairs"], 0)

    def test_bad_frame_counts_and_sizes(self):
        for hashes, frames in ((["a"], [self.frame(0)]), (["a", "b"], [self.frame(0)]),
                               (["a", "b"], [b"x", b"y"])):
            with self.assertRaises(ValueError):
                A.repeat_metrics(hashes, frames)

    def test_invalid_thresholds(self):
        with self.assertRaises(ValueError):
            A.repeat_metrics(["a", "b"], [self.frame(0)] * 2, -1)


class AudioTests(unittest.TestCase):
    def test_contiguous_aac(self):
        result = A.audio_timing(
            [{"pts": i * 1024, "nb_samples": 1024} for i in range(3)],
            {"time_base": "1/48000", "sample_rate": "48000"},
        )
        self.assertEqual(result["gaps_above_one_timebase_tick"], 0)
        self.assertEqual(result["samples_per_channel"], 3072)

    def test_gap_and_overlap(self):
        result = A.audio_timing(
            [{"pts": p, "nb_samples": 1024} for p in (0, 2048, 2560)],
            {"time_base": "1/48000", "sample_rate": "48000"},
        )
        self.assertEqual(result["gaps_above_one_timebase_tick"], 1)
        self.assertEqual(result["overlaps_above_one_timebase_tick"], 1)

    def test_invalid_audio_pts(self):
        with self.assertRaises(ValueError):
            A.audio_timing(
                [{"pts": None, "nb_samples": 1024}] * 2,
                {"time_base": "1/48000", "sample_rate": "48000"},
            )


class PixelTests(unittest.TestCase):
    def test_real_10bit420_hlg_description(self):
        result = A.pixel_description(
            {"pix_fmt": "yuv420p10le", "profile": "Main 10", "color_transfer": "arib-std-b67"},
            [{"name": "yuv420p10le", "components": [{"bit_depth": 10}] * 3,
              "flags": {"rgb": 0}, "nb_components": 3, "log2_chroma_w": 1, "log2_chroma_h": 1}],
        )
        self.assertEqual(result["component_bit_depths"], [10])
        self.assertEqual(result["chroma_subsampling"], "4:2:0")
        self.assertEqual(result["hdr_transfer_signalling"], "HLG")

    def test_requested_color_range_requires_exact_ffprobe_domain(self):
        self.assertIsNone(A.color_range_mismatch("limited", "tv"))
        self.assertIsNone(A.color_range_mismatch("full", "pc"))
        self.assertEqual(A.color_range_mismatch("limited", "pc"), {
            "field": "color_range", "requested": "tv", "actual": "pc",
        })
        self.assertIsNone(A.color_range_mismatch(None, "unknown"))


if __name__ == "__main__":
    unittest.main()
