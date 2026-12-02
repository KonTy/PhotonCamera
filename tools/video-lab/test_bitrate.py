import importlib.util
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import json


SPEC = importlib.util.spec_from_file_location("bitrate", Path(__file__).with_name("bitrate.py"))
B = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(B)


class PacketBitrateTests(unittest.TestCase):
    def test_rational_boundary_reordered_packets_and_partial_tail_conserve_bytes(self):
        packets = [
            {"pts": pts, "duration": 1, "size": size, "flags": flags}
            for pts, size, flags in ((15, 30, "__"), (0, 100, "K_"), (14, 20, "__"), (17, 40, "__"))
        ]
        result = B.packet_bitrate(packets, "1/3")
        self.assertEqual(result["packet_span_exact_seconds"], "6")
        self.assertEqual(result["video_payload_bytes"], 190)
        first, last = result["windows"]
        self.assertEqual((first["bytes"], last["bytes"]), (120, 70))
        self.assertEqual((first["key_packet_bytes"], last["key_packet_bytes"]), (100, 0))
        self.assertTrue(first["full_five_seconds"])
        self.assertFalse(last["full_five_seconds"])
        self.assertAlmostEqual(first["video_payload_mbps"], 120 * 8 / 5_000_000)
        self.assertAlmostEqual(last["video_payload_mbps"], 70 * 8 / 1_000_000)

    def test_negative_origin_and_empty_windows_do_not_shorten_the_timeline(self):
        result = B.packet_bitrate([
            {"pts": -5, "duration": 1, "size": 100},
            {"pts": 10, "duration": 1, "size": 100},
        ], "1")
        self.assertEqual(result["packet_span_seconds"], 16)
        self.assertEqual([w["bytes"] for w in result["windows"]], [100, 0, 0, 100])
        self.assertAlmostEqual(result["video_payload_mbps"], 0.0001)

    def test_invalid_packet_evidence_is_rejected(self):
        good = {"pts": 0, "duration": 1, "size": 100}
        for packets, time_base in (
                ([], "1"), ([good], "0"), ([good, good], "1"),
                ([{**good, "size": 0}], "1"), ([{**good, "duration": -1}], "1")):
            with self.subTest(packets=packets, time_base=time_base):
                with self.assertRaises(ValueError):
                    B.packet_bitrate(packets, time_base)

    def test_non_integer_packet_evidence_is_not_silently_truncated(self):
        good = {"pts": 0, "duration": 1, "size": 100}
        for field in good:
            for value in (1.5, True):
                with self.subTest(field=field, value=value):
                    with self.assertRaises(ValueError):
                        B.packet_bitrate([{**good, field: value}], "1")
        self.assertEqual(B.packet_bitrate([
            {"pts": "0", "duration": "1", "size": "100"},
        ], "1")["video_payload_bytes"], 100)

    def test_requested_bitrate_metadata_is_finite_positive_and_not_bool(self):
        self.assertIsNone(B.require_requested_bitrate_mbps(None))
        for value in (0, -1, 2147.1, float("nan"), float("inf"), True, False, "50"):
            with self.subTest(value=value):
                with self.assertRaises(ValueError):
                    B.require_requested_bitrate_mbps(value)
        self.assertEqual(B.require_requested_bitrate_mbps(50), 50)
        self.assertEqual(B.require_requested_bitrate_mbps(50.5), 50.5)
        self.assertEqual(B.require_requested_bitrate_mbps(2147), 2147)

    def test_changed_media_is_rejected_before_any_probe(self):
        with tempfile.TemporaryDirectory() as name:
            root = Path(name)
            media = root / "video.mp4"
            media.write_bytes(b"changed")
            analysis = root / "report.json"
            analysis.write_text(json.dumps({
                "status": "LOCAL_DECODE_ANALYSIS_COMPLETE", "request_mismatches": [],
                "full_video_audio_decode": "PASS", "input": str(media), "capture_sha256": "0" * 64,
            }))
            with patch.object(B, "command_json") as probe:
                with self.assertRaisesRegex(ValueError, "no longer matches"):
                    B.inspect(analysis, root)
                probe.assert_not_called()

    def test_invalid_requested_bitrate_is_rejected_before_any_probe(self):
        with tempfile.TemporaryDirectory() as name:
            root = Path(name)
            media = root / "video.mp4"
            media.write_bytes(b"unchanged")
            analysis = root / "report.json"
            analysis.write_text(json.dumps({
                "status": "LOCAL_DECODE_ANALYSIS_COMPLETE", "request_mismatches": [],
                "full_video_audio_decode": "PASS", "input": str(media),
                "capture_sha256": B.hashlib.sha256(media.read_bytes()).hexdigest(),
                "video": {"requested_bitrate_mbps": True},
            }))
            with patch.object(B, "command_json") as probe:
                with self.assertRaisesRegex(ValueError, "Requested bitrate"):
                    B.inspect(analysis, root)
                probe.assert_not_called()


if __name__ == "__main__":
    unittest.main()
