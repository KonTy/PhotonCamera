import csv
import itertools
import json
import unittest
from pathlib import Path
from tempfile import TemporaryDirectory

from edge_report import FIELDS, rows
from edges import ROOT, ordered_cases, policy_for, remaining, runnable


class EdgeMatrixTest(unittest.TestCase):
    def test_plans_keep_hfr_but_broken_provider_never_runs_it(self):
        cases = ordered_cases("find-x9-ultra.json")
        safe = runnable(cases, policy_for("find-x9-ultra.json"))
        self.assertIn("1280x720:240:hevc:sdr8:15:preview", cases)
        self.assertIn("1280x720:60:hevc:sdr8:15:preview", safe)
        self.assertEqual(max(int(s.split(":")[1]) for s in safe), 60)
        self.assertEqual(runnable(cases, policy_for("default.json")), cases)

    def test_apv_promotion_needs_an_exact_decoded_reference_for_every_permutation(self):
        profile = json.loads(
            (ROOT / "app/video-profiles/find-x9-ultra.json").read_text()
        )
        observed = set()
        for path in (ROOT / "docs").glob("VIDEO_EDGES_*.csv"):
            with path.open() as file:
                for r in csv.DictReader(file):
                    if (
                        r["status"] not in ("short pass", "timing gaps")
                        or r["codec"] != "apv"
                    ):
                        continue
                    self.assertEqual(r["format"], "yuv422p10le")
                    self.assertEqual(r["audio"], "aac")
                    self.assertEqual(r["size"], r["actualSize"])
                    self.assertLessEqual(
                        abs(float(r["fps"]) / int(r["fpsRequested"]) - 1), 0.02
                    )
                    if r["color"] == "hdr10":
                        self.assertEqual(
                            (r["transfer"], r["primaries"]), ("smpte2084", "bt2020")
                        )
                    observed.add(
                        (
                            r["camera"],
                            r["size"],
                            int(r["fpsRequested"]),
                            r["color"],
                            int(r["mbpsRequested"]),
                            r["route"],
                        )
                    )
        self.assertTrue(observed)
        for rule in profile["evidence"]:
            if rule["codec"] != "apv" or rule["result"] != "supported":
                continue
            for key in itertools.product(
                rule["camera"],
                rule["size"],
                rule["fps"],
                rule["color"],
                rule["mbps"],
                [rule["route"]],
            ):
                self.assertIn(key, observed)

    def test_resume_uses_exact_lens_and_route_and_keeps_unattempted_rows(self):
        with TemporaryDirectory() as tmp:
            report = Path(tmp) / "prior.csv"
            report.write_text(
                "camera,size,fpsRequested,codecRequested,color,mbpsRequested,route,status\n"
                "2,7680x4320,60,apv,hdr10,200,preview,start rejected\n"
                "2,7680x4320,60,apv,hdr10,200,recordOnly,untested\n"
            )
            cases = ordered_cases("find-x9-ultra.json")
            self.assertEqual(remaining(cases, [report], "2"), cases[1:])
            self.assertEqual(remaining(cases, [report], "4"), cases)

    def test_priority_and_no_implicit_sdr_hdr_or_fps_inheritance(self):
        cases = ordered_cases("find-x9-ultra.json")
        self.assertEqual(len(set(cases)), len(cases))
        self.assertEqual(cases[0], "7680x4320:60:apv:hdr10:200:preview")
        self.assertIn("3840x2160:120:hevc:sdr10:200:preview", cases[:42])
        with TemporaryDirectory() as tmp:
            data = Path(tmp) / "session.jsonl"
            data.write_text(
                '{"case":"7680x4320:60:apv:hdr10:200:recordOnly","camera":"2","status":"timing gaps","fps":59.9}\n'
            )
            report = list(rows("find-x9-ultra.json", [data], "2", True))
            self.assertEqual(len(report), len(cases))
            self.assertEqual({len(row) for row in report}, {len(FIELDS)})
            self.assertEqual(report[0][7], "untested")
            self.assertEqual(sum(row[7] != "untested" for row in report), 1)
            with self.assertRaises(ValueError):
                list(rows("find-x9-ultra.json", [data], "4", True))
