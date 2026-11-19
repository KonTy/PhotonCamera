from pathlib import Path
from pathlib import Path
from operator_paths import evidence_root

SOURCE_DIRECTORY = Path(__file__).resolve().parent
import ast
from copy import deepcopy
import hashlib
import json
from pathlib import Path
import re
import tempfile
import unittest


out = evidence_root()
source = SOURCE_DIRECTORY / "reconcile-camera-sdr462.py"
tree = ast.parse(source.read_text())
helper = next(node for node in tree.body
              if isinstance(node, ast.FunctionDef) and node.name == "verify_endurance_timeline")
namespace = {"hashlib": hashlib, "re": re}
exec(compile(ast.Module(body=[helper], type_ignores=[]), str(source), "exec"), namespace)
verify = namespace["verify_endurance_timeline"]
log_helper = next(node for node in tree.body
                  if isinstance(node, ast.FunctionDef)
                  and node.name == "verify_retained_diagnostic_log_exception")
namespace.update(Path=Path, json=json)
exec(compile(ast.Module(body=[log_helper], type_ignores=[]), str(source), "exec"), namespace)
verify_log = namespace["verify_retained_diagnostic_log_exception"]
directory = (out / "camera-basics-27290-main-sdr10-8k60-200M-continuous544"
             / "01-1x-sdr10-200M" / "1x-7680x4320-60-main10-sdr-(input-precision-unknown)")
capture = json.loads((directory / "capture.json").read_text())


class EnduranceReconciliation(unittest.TestCase):
    def test_actual_complete_raw_timeline_and_first_reserve_crossing(self):
        report = verify(capture, directory, 3600)
        self.assertEqual(report["observationSamples"], 157)
        self.assertEqual(report["lastObservationOffsetSeconds"], 3120)
        self.assertEqual(report["stopReason"], "TRANSFER_PRESERVATION_RESERVE")
        self.assertGreater(report["finalTransferReservationRequiredBytes"],
                           report["finalTransferFilesystemFreeBytes"])
        self.assertEqual(report["androidThermalStatuses"], [0])
        self.assertEqual(report["peakBatteryC"], 39.0)
        self.assertLess(report["currentHalRangesC"]["cpu"][1], 70)
        self.assertTrue(report["cachedTemperaturesExcluded"])

    def test_missing_twenty_second_observation_is_rejected(self):
        changed = deepcopy(capture)
        del changed["recordingResourceSamples"][40]
        with self.assertRaises(AssertionError):
            verify(changed, directory, 3600)

    def test_incorrect_stop_attribution_is_rejected(self):
        changed = deepcopy(capture)
        changed["enduranceStopReason"] = "BATTERY_TEMPERATURE"
        with self.assertRaises(AssertionError):
            verify(changed, directory, 3600)

    def test_hidden_earlier_host_boundary_is_rejected(self):
        changed = deepcopy(capture)
        changed["recordingResourceSamples"][50]["hostFreeBytes"]["/"] = 24 * 1024**3
        changed["recordingResourceSamples"][50]["safetyBoundary"] = "HOST_STORAGE_RESERVE"
        with self.assertRaises(AssertionError):
            verify(changed, directory, 3600)

    def test_non_growing_output_is_rejected(self):
        changed = deepcopy(capture)
        changed["recordingResourceSamples"][1]["recordedBytes"] = (
            changed["recordingResourceSamples"][0]["recordedBytes"])
        with self.assertRaises(AssertionError):
            verify(changed, directory, 3600)

    def test_resource_hash_mismatch_is_rejected(self):
        changed = deepcopy(capture)
        changed["recordingResourceSamples"][0]["files"]["thermal"]["sha256"] = "0" * 64
        with self.assertRaises(AssertionError):
            verify(changed, directory, 3600)

    def test_cumulative_elapsed_time_cannot_go_backwards(self):
        changed = deepcopy(capture)
        changed["recordingResourceSamples"][20]["elapsedSeconds"] = 1
        with self.assertRaises(AssertionError):
            verify(changed, directory, 3600)

    def test_cap_ending_does_not_claim_a_safety_limit(self):
        changed = deepcopy(capture)
        changed["requestedSeconds"] = 3120
        changed["enduranceStopReason"] = "DURATION_CAP"
        changed["enduranceReachedSafetyBoundary"] = False
        last = changed["recordingResourceSamples"][-1]
        last["transferFilesystemFreeBytes"] = 25 * 1024**3 + 2 * (
            last["recordedBytes"] + 2 * 1024**3)
        last["safetyBoundary"] = None
        report = verify(changed, directory, 3120)
        self.assertEqual(report["stopReason"], "DURATION_CAP")
        self.assertFalse(report["physicalQualityOrUnpluggedBatteryLifeQualified"])


class PreservedDiagnosticException(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        saved = self.root / "diagnostic-object"
        saved.write_bytes(b"diagnostic")
        log = dict(scope="shared", path="DCIM/PhotonCamera/PhotonLog/log-2026-11-06.txt",
                   preserved_object=str(saved), bytes=10,
                   sha256=hashlib.sha256(saved.read_bytes()).hexdigest())
        photo = dict(scope="shared", path="DCIM/Camera/user.jpg", sha256="photo")
        self.before = dict(device="3B164H00N0900000", package="com.particlesdevs.photoncamera",
                           readback_and_device_bookends_verified=True, records=[log, photo])
        self.after = deepcopy(self.before)
        self.after["records"] = [photo]
        self.receipt = dict(previousPathsRetained=False, previousDataRecords=2, dataRecords=1,
                            previousManifest=str(self.root / "before.json"),
                            manifest=str(self.root / "after.json"),
                            missingPreviousPaths=[["shared", log["path"]]],
                            missingPreviousContentIndependentlyRetained=[deepcopy(log)])
        self.write_manifests()

    def write_manifests(self):
        for field, data in (("previousManifest", self.before), ("manifest", self.after)):
            path = Path(self.receipt[field])
            path.write_text(json.dumps(data))
            self.receipt[field + "Sha256"] = hashlib.sha256(path.read_bytes()).hexdigest()

    def test_exact_missing_diagnostic_with_verified_surviving_content_passes(self):
        verify_log(self.receipt, self.after)

    def test_missing_user_media_cannot_be_treated_as_diagnostic_expiry(self):
        self.before["records"][0]["path"] = "DCIM/Camera/missing-user.mp4"
        self.receipt["missingPreviousPaths"][0][1] = "DCIM/Camera/missing-user.mp4"
        self.receipt["missingPreviousContentIndependentlyRetained"][0]["path"] = (
            "DCIM/Camera/missing-user.mp4")
        self.write_manifests()
        with self.assertRaises(AssertionError):
            verify_log(self.receipt, self.after)

    def test_additional_missing_photo_is_rejected(self):
        self.after["records"] = []
        self.receipt["dataRecords"] = 0
        self.write_manifests()
        with self.assertRaises(AssertionError):
            verify_log(self.receipt, self.after)

    def test_changed_surviving_photo_is_rejected(self):
        self.after["records"] = [dict(scope="shared", path="DCIM/Camera/user.jpg",
                                      sha256="different")]
        self.write_manifests()
        with self.assertRaises(AssertionError):
            verify_log(self.receipt, self.after)

    def test_corrupted_saved_diagnostic_is_rejected(self):
        Path(self.receipt["missingPreviousContentIndependentlyRetained"][0][
            "preserved_object"]).write_bytes(b"tampered!!")
        with self.assertRaises(AssertionError):
            verify_log(self.receipt, self.after)

    def test_changed_manifest_or_substituted_copy_is_rejected(self):
        original = deepcopy(self.receipt)
        self.receipt["previousManifestSha256"] = "0" * 64
        with self.assertRaises(AssertionError):
            verify_log(self.receipt, self.after)
        self.receipt = original
        self.receipt["missingPreviousContentIndependentlyRetained"][0][
            "preserved_object"] = str(self.root / "substituted")
        with self.assertRaises(AssertionError):
            verify_log(self.receipt, self.after)


if __name__ == "__main__":
    unittest.main()
