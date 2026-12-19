import contextlib
import hashlib
import io
import json
import os
from pathlib import Path
import shlex
import subprocess
import tempfile
import time
import unittest
from unittest.mock import patch, Mock

import record


class RecordingTest(unittest.TestCase):
    def test_resource_observation_retains_samples_and_stops_at_safety_boundary(self):
        gib = 1024**3
        def device(*args):
            if args == ("shell", "pidof", record.PACKAGE):
                return "123"
            if args == ("shell", "dumpsys", "battery"):
                return "level: 34\ntemperature: 285\n"
            if args == ("shell", "dumpsys", "thermalservice"):
                return "Thermal Status: 0\n"
            if args == ("shell", "dumpsys", "meminfo", "123"):
                return "TOTAL PSS: 123456\n"
            if args == ("shell", "df", "-k", "/data"):
                return "Filesystem 1K-blocks Used Available Use% Mounted on\n/dev/data 100 20 80 20% /data\n"
            raise AssertionError(args)
        with tempfile.TemporaryDirectory() as directory, \
                patch.object(record.time, "monotonic", return_value=0), \
                patch.object(record.time, "sleep"), \
                patch.object(record.shutil, "disk_usage") as usage:
            usage.return_value.free = 26 * gib
            samples = []
            record.observe_recording_resources(device, Path(directory), "123", 60, samples)
            self.assertEqual([row["targetOffsetSeconds"] for row in samples], [0, 20, 40, 60])
            for sample in samples:
                for retained in sample["files"].values():
                    path = Path(directory) / retained["file"]
                    self.assertEqual(hashlib.sha256(path.read_bytes()).hexdigest(), retained["sha256"])
        with tempfile.TemporaryDirectory() as directory, \
                patch.object(record.time, "monotonic", return_value=0), \
                patch.object(record.time, "sleep"), \
                patch.object(record.shutil, "disk_usage") as usage:
            usage.return_value.free = 25 * gib - 1
            samples = []
            with self.assertRaisesRegex(RuntimeError, "storage safety boundary"):
                record.observe_recording_resources(device, Path(directory), "123", 60, samples)
            self.assertEqual(len(samples), 1)

    def test_resource_observation_rejects_changed_process_and_missing_telemetry(self):
        with tempfile.TemporaryDirectory() as directory, patch.object(record.time, "sleep"):
            with self.assertRaisesRegex(RuntimeError, "owned recording process"):
                record.observe_recording_resources(Mock(return_value="456"),
                                                   Path(directory), "123", 60, [])
        with tempfile.TemporaryDirectory() as directory, patch.object(record.time, "sleep"):
            device = Mock(side_effect=["123", "", "", "", ""])
            with self.assertRaisesRegex(ValueError, "fields are missing"):
                record.observe_recording_resources(device, Path(directory), "123", 60, [])

    def test_ordinary_resource_observation_treats_thirty_percent_as_boundary(self):
        gib = 1024**3
        def device(*args):
            responses = {
                ("shell", "pidof", record.PACKAGE): "123",
                ("shell", "dumpsys", "battery"): "level: 30\ntemperature: 285\n",
                ("shell", "dumpsys", "thermalservice"): "Thermal Status: 0\n",
                ("shell", "dumpsys", "meminfo", "123"): "TOTAL PSS: 123456\n",
                ("shell", "df", "-k", "/data"):
                    "Filesystem 1K-blocks Used Available Use% Mounted on\n"
                    "/dev/data 100 20 80 20% /data\n",
            }
            return responses[args]
        with tempfile.TemporaryDirectory() as directory, \
                patch.object(record.time, "sleep"), \
                patch.object(record.shutil, "disk_usage", return_value=Mock(free=26 * gib)):
            with self.assertRaisesRegex(RuntimeError, "battery/temperature safety boundary"):
                record.observe_recording_resources(
                    device, Path(directory), "123", 60, [])

    def test_endurance_observation_stops_before_resource_reserves_are_consumed(self):
        gib = 1024**3
        cases = (
            (30, 285, 0, 80, 100, 1, "BATTERY_RESERVE"),
            (34, 400, 0, 80, 100, 1, "BATTERY_TEMPERATURE"),
            (34, 285, 1, 80, 100, 1, "ANDROID_THERMAL_WARNING"),
            (34, 285, 0, 26, 100, 1, "DEVICE_STORAGE_RESERVE"),
            (34, 285, 0, 80, 24, 1, "HOST_STORAGE_RESERVE"),
            (34, 285, 0, 80, 100, 36 * gib, "TRANSFER_PRESERVATION_RESERVE"),
        )
        for battery, temperature, thermal, device_free, host_free, size, boundary in cases:
            with self.subTest(boundary=boundary), tempfile.TemporaryDirectory() as directory:
                responses = {
                    ("shell", "pidof", record.PACKAGE): "123",
                    ("shell", "dumpsys", "battery"): f"level: {battery}\ntemperature: {temperature}",
                    ("shell", "dumpsys", "thermalservice"): f"Thermal Status: {thermal}",
                    ("shell", "dumpsys", "meminfo", "123"): "TOTAL PSS: 123456",
                    ("shell", "df", "-k", "/data"):
                        f"Filesystem 1K-blocks Used Available Use% Mounted on\n"
                        f"/dev/data 999999999 20 {device_free * gib // 1024} 20% /data",
                    ("shell", "dumpsys", "activity", "activities"):
                        f"topResumedActivity=ActivityRecord{{1 u0 {record.PACKAGE}/.Activity t1}}",
                    ("shell", "stat", "-c", "%s", "/recording.mp4"): str(size),
                }
                samples = []
                with patch.object(record.time, "sleep"), \
                        patch.object(record.shutil, "disk_usage", return_value=Mock(free=host_free * gib)):
                    result = record.observe_recording_resources(
                        lambda *args: responses[args], Path(directory), "123", 80, samples,
                        endurance=True, remote_output="/recording.mp4")
                self.assertEqual(result, boundary)
                self.assertEqual(len(samples), 1)
                self.assertEqual(samples[0]["safetyBoundary"], boundary)
                for retained in samples[0]["files"].values():
                    path = Path(directory) / retained["file"]
                    self.assertEqual(hashlib.sha256(path.read_bytes()).hexdigest(), retained["sha256"])

    def test_preview_warning_acknowledges_only_owned_dialog_without_suppression(self):
        tap = Mock()
        hide = {"resource-id": record.PACKAGE + ":id/eight_k_preview_warning_hide",
                "checked": "false"}
        button = {"resource-id": "android:id/button1", "enabled": "true"}
        self.assertFalse(record.acknowledge_preview_warning([button], tap))
        tap.assert_not_called()
        self.assertTrue(record.acknowledge_preview_warning([hide, button], tap))
        tap.assert_called_once_with(button)
        for rows in ([hide], [hide, hide, button], [dict(hide, checked="true"), button]):
            with self.subTest(rows=rows), self.assertRaises(ValueError):
                record.acknowledge_preview_warning(rows, tap)
        self.assertEqual(tap.call_count, 1)

    def test_apv_gyro_completion_requires_exact_device_storage_alias(self):
        suffix = "/DCIM/PhotonCamera/Raw/new/GYROFLOW.gcsv"
        expected = "/sdcard" + suffix
        for root in ("/sdcard", "/storage/emulated/0"):
            result = record.require_apv_gyro(
                "GCSV written: 400 samples -> " + root + suffix, expected)
            self.assertEqual(result["samples"], 400)
        for root in ("/another-storage", "/sdcard/unrelated", "/storage/emulated/10"):
            with self.subTest(root=root), self.assertRaisesRegex(ValueError, "different recording"):
                record.require_apv_gyro(
                    "GCSV written: 400 samples -> " + root + suffix, expected)

    def test_raw_progress_rejects_terminal_and_writer_failure_evidence(self):
        progress = "mcraw frame ts=123 encoded=100B writerFrames=9"
        self.assertEqual(record.raw_writer_frames(progress), 9)
        self.assertEqual(record.raw_writer_frames("mcraw container opened"), 0)
        for terminal in (
            "mcraw summary: frames=9 bytes=900 audioWritten=2",
            "11-12 00:00:00.000 1 1 E RawVideoProcessor: RAW frame encode or write failed",
            "11-12 00:00:00.000 1 1 E CaptureController: RAW drain unresolved; blocked",
        ):
            with self.subTest(terminal=terminal), self.assertRaises(RuntimeError):
                record.raw_writer_frames(progress + "\n" + terminal)

    def test_raw_summary_requires_unique_nonempty_writer_and_audio(self):
        valid = "mcraw summary: frames=20 bytes=12345 audioWritten=2"
        record.require_raw_summary(valid)
        for invalid in (
            "", valid + "\n" + valid,
            "mcraw summary: frames=0 bytes=12345 audioWritten=2",
            "mcraw summary: frames=20 bytes=0 audioWritten=2",
            "mcraw summary: frames=20 bytes=12345 audioWritten=0",
            valid + "\n11-12 00:00:00.000 1 1 E RawVideoProcessor: RAW container finalization failed",
            valid + "\n11-12 00:00:00.000 1 1 E CaptureController: RAW drain unresolved; blocked",
        ):
            with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                record.require_raw_summary(invalid)

    def test_raw_transfer_reserves_inspection_and_preserved_copies(self):
        gib = 1024**3
        with patch.object(record.shutil, "disk_usage") as usage:
            usage.return_value.free = 31 * gib
            record.require_transfer_space(Path("."), 3 * gib)
            usage.return_value.free -= 1
            with self.assertRaisesRegex(ValueError, "25 GiB"):
                record.require_transfer_space(Path("."), 3 * gib)

    def test_terminal_requires_finalized_nonempty_unique_attempt(self):
        for marker in ("VIDEO_CADENCE", "VIDEO_LAB_CADENCE"):
            valid = f"{marker} active_frames=20 recorder_finalized=true"
            record.require_finalized_cadence(record.cadence_lines(valid))
            for invalid in (
                "",
                valid + "\n" + valid,
                f"{marker} active_frames=0 recorder_finalized=true",
                f"{marker} active_frames=20 recorder_finalized=false",
                f"{marker} recorder_finalized=true",
            ):
                with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                    record.require_finalized_cadence(record.cadence_lines(invalid))

    def run_recording(self, ends_early=False, cadence=None, container="mp4",
                      new_output=False, pull_fails=False, transfer_space=True,
                      observer_fails=False, foreground=True, retirement_disconnect=False,
                      active_observer_fails=False, raw_stalls=False,
                      apv_input="p210", apv_reported_input=None, apv_files=None,
                      apv_clock_frames=20, apv_gyro=None, seconds=3, startup_logs="",
                      sample_resources=False, resource_battery=34, endurance=False,
                      endurance_stalls=False, retire_with_home=False):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            helper = root / "ui.py"
            helper.write_text('serial = "test-device"\n')
            output = root / "capture"
            ui_calls, taps, finds = [], [], []
            raw_log_reads = []
            home_retirement = [False]
            battery_readings = list(resource_battery) if isinstance(resource_battery, list) else [resource_battery]
            live_stats = []
            native = container in ("mcraw", "apv")
            reported_input = apv_reported_input or apv_input
            gyro_text = ("GCSV written: 400 samples -> "
                         "/storage/emulated/0/DCIM/PhotonCamera/Raw/new/GYROFLOW.gcsv"
                         if apv_gyro is None else apv_gyro)
            if cadence is None:
                cadence = (f"RAW APV timing: sourceTimestamp=123 input={reported_input}\n"
                           "RAW APV retired: frames=20 bytes=12345 cancelledAtRetirement=1 "
                           "notReadyDrops=0 queueFullDrops=2 failedDrops=0; audio=FLAC-sidecar\n"
                           + gyro_text
                           if container == "apv" else
                           "mcraw summary: frames=20 bytes=12345 audioWritten=2"
                           if container == "mcraw"
                           else "VIDEO_CADENCE active_frames=20 recorder_finalized=true")
            log_reads = list(cadence) if isinstance(cadence, list) else [cadence]
            payload = b"recording"
            remote_path = "/sdcard/DCIM/" + (
                "PhotonCamera/Raw" if container == "mcraw" else "Camera") + "/new." + container
            payloads = {remote_path: payload}
            if container == "apv":
                folder = "/sdcard/DCIM/PhotonCamera/Raw/new"
                paths = apv_files if apv_files is not None else [
                    folder + "/" + name for name in
                    ("RAW_APV.mp4", "RAW_MIC.flac", "RAW_AV_SYNC.json", "GYROFLOW.gcsv")]
                clock = {"schema": "photon-raw-av-clock-v1", "videoFile": "RAW_APV.mp4",
                         "audioFile": "RAW_MIC.flac", "encodedVideoFrames": apv_clock_frames,
                         "cameraTimestampSource": 1, "cameraClockComparableToBootTime": True,
                         "firstEncodedVideoPtsUs": 0, "firstEncodedCameraTimestampNs": 1000,
                         "sharedBootTimeClockAvailable": False,
                         "audioVideoSynchronizationQualified": False,
                         "audio": {"timebase": "CLOCK_BOOTTIME", "sampleRate": 48000,
                                   "channels": 2, "pcmFramesWritten": 48000,
                                   "clockPollingEnabled": True, "clockPolls": 20,
                                   "unavailableClockPolls": 20, "lastClockStatus": -3,
                                   "recordingFailed": False,
                                   "hardwareClockAnchorsAvailable": False,
                                   "fileSampleZeroMappingVerified": False}}
                payloads = {path: json.dumps(clock).encode()
                            if Path(path).name == "RAW_AV_SYNC.json" else payload for path in paths}

            def execute(argv, timeout):
                if argv[0] == "python3":
                    index = len(ui_calls)
                    ui_calls.append(index)
                    if (observer_fails and index >= 1
                            or active_observer_fails and len(taps) == 1):
                        raise subprocess.CalledProcessError(1, argv, stderr=b"could not get idle state")
                    if not foreground and index >= 1:
                        return b"{'resource-id': 'another.app:id/button'}"
                    recording = index == 1 or (index == 2 and not ends_early)
                    if native:
                        recording = len(taps) == 1 and not ends_early
                    rows = [
                        {"resource-id": record.PACKAGE + ":id/shutter_button",
                         "enabled": "true", "bounds": "[0,0][100,100]",
                         "content-desc": "Stop recording" if recording else "Record video"},
                        {"resource-id": record.PACKAGE + ":id/capture_configuration_hud",
                         "text": "test configuration"},
                    ]
                    return "\n".join(map(repr, rows)).encode()
                remote = shlex.split(argv[-1])
                if remote[:2] == ["input", "tap"]:
                    taps.append(remote)
                    return b""
                if remote == ["input", "keyevent", "KEYCODE_HOME"]:
                    self.assertTrue(foreground)
                    home_retirement[0] = True
                    return b""
                if remote[:3] == ["dumpsys", "activity", "activities"]:
                    app = record.PACKAGE if foreground else "another.app"
                    return ("topResumedActivity=ActivityRecord{1 u0 " + app + "/.Activity t1}").encode()
                if remote[:2] == ["dumpsys", "media.camera"]:
                    return b"Active Camera Clients:\n[]\n"
                if remote[0] == "find":
                    finds.append(remote)
                    return (("\n".join(sorted(payloads)) + "\n").encode()
                            if new_output and taps and len(finds) > 1 else b"")
                if remote[:3] == ["stat", "-c", "%s"]:
                    if endurance and len(taps) == 1:
                        live_stats.append(1)
                        return str(1 if endurance_stalls else len(live_stats)).encode()
                    return str(len(payloads[remote[-1]])).encode()
                if remote[0] == "sha256sum":
                    return (hashlib.sha256(payloads[remote[-1]]).hexdigest()
                            + "  " + remote[-1]).encode()
                if remote[0] == "date":
                    return b"01-01 01:00:00.000\n"
                if remote[0] == "pidof":
                    if retirement_disconnect and len(ui_calls) > 1:
                        raise subprocess.CalledProcessError(1, argv)
                    return b"123\n"
                if remote[:2] == ["dumpsys", "media.audio_policy"]:
                    return b" Inputs (0):\n"
                if remote == ["dumpsys", "battery"]:
                    battery = battery_readings.pop(0) if len(battery_readings) > 1 else battery_readings[0]
                    return f"level: {battery}\ntemperature: 285\n".encode()
                if remote == ["dumpsys", "thermalservice"]:
                    return b"Thermal Status: 0\n"
                if remote == ["dumpsys", "meminfo", "123"]:
                    return b"TOTAL PSS: 123456\n"
                if remote == ["df", "-k", "/data"]:
                    return b"Filesystem 1K-blocks Used Available Use% Mounted on\n/dev/data 999999999 20 83886080 20% /data\n"
                if remote[0] == "logcat":
                    if home_retirement[0]:
                        return cadence.encode() if isinstance(cadence, str) else cadence[-1].encode()
                    if (not native and len(taps) == 1 and len(ui_calls) == 2
                            and not observer_fails):
                        return startup_logs.encode()
                    if native and len(taps) == 1:
                        raw_log_reads.append(1)
                        if not ends_early or len(raw_log_reads) == 1:
                            frames = 1 if raw_stalls else len(raw_log_reads)
                            return ((f"RAW APV timing: sourceTimestamp=123 input={reported_input}\n"
                                     f"RAW APV frame: sourceTimestamp=123 frames={frames} bytes=100"
                                     if container == "apv" else
                                     f"mcraw frame ts=0 encoded=100B writerFrames={frames}").encode())
                    return (log_reads.pop(0) if len(log_reads) > 1 else log_reads[0]).encode()
                raise AssertionError(argv)

            def pull(argv, check, timeout):
                self.assertEqual(argv[3], "pull")
                self.assertIn(argv[4], payloads)
                if pull_fails:
                    raise subprocess.CalledProcessError(1, argv)
                Path(argv[5]).write_bytes(payloads[argv[4]])

            def owned_process(_ownership, argv, *, timeout, check=False, **_kwargs):
                if len(argv) > 3 and argv[3] == "pull":
                    pull(argv, check, timeout)
                    return subprocess.CompletedProcess(argv, 0)
                return subprocess.CompletedProcess(
                    argv, 0, stdout=execute(argv, timeout), stderr=b"")

            argv = ["record.py", "--adb", "/test/adb", "--serial", "test-device",
                    "--ui-helper", str(helper), "--output", str(output),
                    "--expected-hud", "test configuration", "--seconds", str(seconds),
                    "--container", container]
            if container == "apv":
                argv += ["--apv-input", apv_input]
            if sample_resources:
                argv += ["--sample-resources"]
            if endurance:
                argv += ["--endurance-until-limit"]
            if retire_with_home:
                argv += ["--retire-with-home"]
            with patch("sys.argv", argv), \
                    patch.dict(os.environ, {
                        "PHOTON_CAMERA_OPERATOR_REVOKED_FILE": str(
                            output.with_name("operator-revoked.json")),
                        "PHOTON_CAMERA_OPERATOR_RESERVATION_DEADLINE_NS": str(
                            time.time_ns() + 60 * 1_000_000_000),
                    }), \
                    patch.object(record, "run_owned_subprocess",
                                 side_effect=owned_process), \
                    patch.object(record, "require_transfer_space",
                                 side_effect=None if transfer_space else ValueError("25 GiB")), \
                    patch.object(record.shutil, "disk_usage",
                                 return_value=Mock(free=(64 if endurance else 26) * 1024**3)), \
                    patch.object(record.time, "sleep"), contextlib.redirect_stdout(io.StringIO()):
                if observer_fails and retirement_disconnect:
                    with self.assertRaises(subprocess.CalledProcessError):
                        record.main()
                elif observer_fails and not foreground:
                    with self.assertRaisesRegex(RuntimeError, "owned foreground app is unverified"):
                        record.main()
                elif observer_fails:
                    with self.assertRaises(subprocess.CalledProcessError):
                        record.main()
                elif native and not foreground:
                    with self.assertRaisesRegex(RuntimeError, "owned foreground app is unverified"):
                        record.main()
                elif pull_fails:
                    with self.assertRaises(subprocess.CalledProcessError):
                        record.main()
                elif not transfer_space:
                    with self.assertRaisesRegex(ValueError, "25 GiB"):
                        record.main()
                elif raw_stalls:
                    with self.assertRaisesRegex(RuntimeError, "RAW writer made no progress"):
                        record.main()
                elif native and ends_early:
                    with self.assertRaisesRegex(RuntimeError, "recording ended"):
                        record.main()
                elif container == "apv" and reported_input != apv_input:
                    with self.assertRaisesRegex((ValueError, RuntimeError), "APV input mode"):
                        record.main()
                elif container == "apv" and apv_files is not None:
                    with self.assertRaisesRegex(ValueError, "four-file APV"):
                        record.main()
                elif container == "apv" and apv_clock_frames != 20:
                    with self.assertRaisesRegex(ValueError, "clock sidecar"):
                        record.main()
                elif container == "apv" and apv_gyro is not None:
                    with self.assertRaisesRegex((ValueError, RuntimeError), "APV.*gyro"):
                        record.main()
                elif (container == "apv" and isinstance(cadence, list)
                      and not record.apv_gyro_completions(cadence[-1])):
                    with self.assertRaisesRegex(RuntimeError, "became unavailable"):
                        record.main()
                elif container == "mcraw" and not new_output:
                    with self.assertRaisesRegex(ValueError, "Expected one new RAW"):
                        record.main()
                elif ends_early:
                    with self.assertRaisesRegex(RuntimeError, "shutter was not tapped again"):
                        record.main()
                elif isinstance(cadence, list) and cadence[-1] == "":
                    with self.assertRaisesRegex(RuntimeError, "became unavailable"):
                        record.main()
                elif "recorder_finalized=false" in cadence:
                    with self.assertRaisesRegex(ValueError, "did not finalize"):
                        record.main()
                elif endurance_stalls:
                    with self.assertRaisesRegex(RuntimeError, "endurance output stopped growing"):
                        record.main()
                elif endurance and isinstance(resource_battery, int) and resource_battery <= 30:
                    with self.assertRaisesRegex(ValueError, "Endurance preflight safety boundary"):
                        record.main()
                elif sample_resources and isinstance(resource_battery, int) and resource_battery < 30:
                    with self.assertRaisesRegex(RuntimeError, "battery/temperature safety boundary"):
                        record.main()
                else:
                    record.main()
            report = json.loads((output / "capture.json").read_text())
            progress = output / "progress-logcat.txt"
            report["_savedProgressLog"] = progress.read_text() if progress.exists() else ""
            startup = output / "startup-logcat.txt"
            report["_savedStartupLog"] = startup.read_text() if startup.exists() else ""
            return taps, report

    def test_startup_configuration_survives_later_ring_buffer_eviction(self):
        config = "VIDEO_LAB initialized;record_only_hdr=true;preview_during_record=false"
        terminal = "VIDEO_LAB_CADENCE active_frames=20 recorder_finalized=true"
        _, report = self.run_recording(cadence=terminal, startup_logs=config,
                                      new_output=True, seconds=60)
        self.assertEqual(report["_savedStartupLog"], config)
        self.assertEqual(report["cadence"], [terminal])
        self.assertEqual(report["result"], "CAPTURE_RETIRED_REQUIRES_DECODE")

    def test_raw_home_lifecycle_requires_terminal_summary_and_camera_release(self):
        taps, report = self.run_recording(
            container="mcraw", new_output=True, retire_with_home=True)
        self.assertEqual(len(taps), 1)
        self.assertEqual(report["retirementMethod"], "HOME_LIFECYCLE")
        self.assertTrue(report["homeRetirementRequested"])
        self.assertTrue(report["cameraReleased"])
        self.assertTrue(report["audioReleased"])
        self.assertFalse(report["retirementRequiresFurtherVerification"])
        self.assertEqual(report["result"], "CAPTURE_RETIRED_REQUIRES_DECODE")

    def test_resource_sampling_runs_inside_owned_capture_and_retires_on_low_battery(self):
        for battery in (34, 29):
            with self.subTest(battery=battery):
                taps, report = self.run_recording(new_output=True, seconds=60,
                                                 sample_resources=True, resource_battery=battery)
                self.assertEqual(len(taps), 2)
                self.assertEqual(len(report["recordingResourceSamples"]), 4 if battery == 34 else 1)
                self.assertTrue(report["audioReleased"])
                self.assertTrue(report["newOutputs"][0]["transferred"])
                if battery == 34:
                    self.assertEqual(report["result"], "CAPTURE_RETIRED_REQUIRES_DECODE")
                else:
                    self.assertEqual(report["result"], "INCOMPLETE")
                    self.assertTrue(report["emergencyNormalStopRequested"])

    def test_endurance_entrypoint_retires_and_preserves_at_boundary_or_duration_cap(self):
        for battery, reason, samples in (
                (34, "DURATION_CAP", 5),
                ([34, 34, 30], "BATTERY_RESERVE", 2)):
            with self.subTest(reason=reason):
                taps, report = self.run_recording(
                    new_output=True, seconds=61, sample_resources=True,
                    resource_battery=battery, endurance=True)
                self.assertEqual(len(taps), 2)
                self.assertEqual(report["enduranceStopReason"], reason)
                self.assertEqual(report["enduranceReachedSafetyBoundary"], reason != "DURATION_CAP")
                self.assertEqual(len(report["recordingResourceSamples"]), samples)
                self.assertEqual(report["recordingResourceSamples"][-1]["targetOffsetSeconds"],
                                 61 if reason == "DURATION_CAP" else 20)
                self.assertEqual(len(report["endurancePreflightSamples"]), 1)
                self.assertTrue(report["audioReleased"])
                self.assertFalse(report["retirementRequiresFurtherVerification"])
                self.assertTrue(report["newOutputs"][0]["transferred"])
                self.assertEqual(report["result"], "CAPTURE_RETIRED_REQUIRES_DECODE")
                self.assertNotIn("emergencyNormalStopRequested", report)

    def test_endurance_preflight_never_taps_record_below_reserve(self):
        taps, report = self.run_recording(
            seconds=80, sample_resources=True, resource_battery=24, endurance=True)
        self.assertEqual(taps, [])
        self.assertEqual(report["newOutputs"], [])
        self.assertEqual(report["endurancePreflightSamples"][0]["batteryPercent"], 24)
        self.assertEqual(report["result"], "INCOMPLETE")

    def test_endurance_stalled_output_is_failure_with_normal_retirement_and_preservation(self):
        taps, report = self.run_recording(
            new_output=True, seconds=80, sample_resources=True, endurance=True,
            endurance_stalls=True)
        self.assertEqual(len(taps), 2)
        self.assertTrue(report["emergencyNormalStopRequested"])
        self.assertTrue(report["audioReleased"])
        self.assertTrue(report["newOutputs"][0]["transferred"])
        self.assertEqual(report["result"], "INCOMPLETE")
        self.assertNotIn("enduranceStopReason", report)

    def test_long_recording_requires_explicit_sampled_mp4_endurance_and_finite_cap(self):
        options = (
            ["--seconds", "61"],
            ["--seconds", "61", "--endurance-until-limit"],
            ["--seconds", "3601", "--endurance-until-limit", "--sample-resources"],
            ["--seconds", "80", "--endurance-until-limit", "--sample-resources",
             "--container", "mcraw"],
        )
        for extra in options:
            with self.subTest(extra=extra), tempfile.TemporaryDirectory() as directory:
                argv = ["record.py", "--adb", "/unused/adb", "--serial", "serial",
                        "--ui-helper", "/unused/helper", "--output", str(Path(directory) / "capture"),
                        "--expected-hud", "unused"] + extra
                with patch("sys.argv", argv), \
                        patch.object(record, "run_owned_subprocess") as command, \
                        contextlib.redirect_stderr(io.StringIO()):
                    with self.assertRaises((ValueError, SystemExit)):
                        record.main()
                    command.assert_not_called()
                self.assertFalse((Path(directory) / "capture").exists())

    def test_sustained_raw_capture_retains_progress_lost_from_final_log_snapshot(self):
        for container in ("mcraw", "apv"):
            with self.subTest(container=container):
                _, report = self.run_recording(
                    container=container, new_output=True, seconds=60)
                progress = report["_savedProgressLog"]
                if container == "apv":
                    self.assertIn("frames=1 bytes=100", progress)
                    self.assertIn("frames=20 bytes=100", progress)
                    self.assertIn("RAW APV timing:", progress)
                else:
                    self.assertIn("writerFrames=1", progress)
                    self.assertIn("writerFrames=20", progress)
                self.assertEqual(len(progress.splitlines()), len(set(progress.splitlines())))
                self.assertNotIn("retired:", progress)
                self.assertNotIn("summary:", progress)
                self.assertNotIn("GCSV written:", progress)
                self.assertEqual(report["rawProgressLog"]["lines"], len(progress.splitlines()))
                self.assertEqual(report["rawProgressLog"]["sha256"],
                                 hashlib.sha256(progress.encode()).hexdigest())
                self.assertEqual(report["result"], "CAPTURE_RETIRED_REQUIRES_DECODE")

    def test_apv_flow_observes_owned_ingress_and_transfers_all_four_sidecars(self):
        for mode in ("rgb10", "p210"):
            with self.subTest(mode=mode):
                taps, report = self.run_recording(
                    container="apv", apv_input=mode, new_output=True, active_observer_fails=True)
                self.assertEqual(len(taps), 2)
                self.assertEqual(report["result"], "CAPTURE_RETIRED_REQUIRES_DECODE")
                self.assertEqual(report["expectedApvInput"], mode)
                self.assertEqual(len(report["newOutputs"]), 4)
                self.assertTrue(all(entry["transferred"] for entry in report["newOutputs"]))
                self.assertEqual(report["activeObservation"], "OWNED_PROCESS_WRITER_LOG_PROGRESS")
                self.assertEqual(report["apvGyroCompletion"]["samples"], 400)
                self.assertFalse(report["apvClockMetadata"]["audioVideoSynchronizationQualified"])
                self.assertFalse(report["apvClockMetadata"]["audio"]["fileSampleZeroMappingVerified"])

    def test_apv_early_end_does_not_restart_the_shutter(self):
        taps, report = self.run_recording(container="apv", new_output=True, ends_early=True)
        self.assertEqual(len(taps), 1)
        self.assertEqual(report["result"], "INCOMPLETE")

    def test_apv_wrong_ingress_retains_every_source_identity_without_promotion(self):
        _, report = self.run_recording(
            container="apv", new_output=True, apv_reported_input="rgb10")
        self.assertEqual(report["result"], "INCOMPLETE")
        self.assertEqual(len(report["newOutputs"]), 4)
        self.assertFalse(any(entry["transferred"] for entry in report["newOutputs"]))

    def test_apv_missing_or_colliding_sidecars_are_not_flattened_or_accepted(self):
        folder = "/sdcard/DCIM/PhotonCamera/Raw/new/"
        complete = [folder + name for name in
                    ("RAW_APV.mp4", "RAW_MIC.flac", "RAW_AV_SYNC.json", "GYROFLOW.gcsv")]
        for files in (complete[:-1], complete + [
                "/sdcard/DCIM/PhotonCamera/Raw/other/RAW_APV.mp4"]):
            with self.subTest(files=files):
                _, report = self.run_recording(container="apv", new_output=True, apv_files=files)
                self.assertEqual(report["result"], "INCOMPLETE")
                self.assertEqual(len(report["newOutputs"]), len(files))
                self.assertFalse(any(entry["transferred"] for entry in report["newOutputs"]))

    def test_apv_mismatched_clock_does_not_promote_successfully_transferred_files(self):
        _, report = self.run_recording(container="apv", new_output=True, apv_clock_frames=19)
        self.assertEqual(report["result"], "INCOMPLETE")
        self.assertTrue(all(entry["transferred"] for entry in report["newOutputs"]))

    def test_apv_stalled_and_foreign_foreground_controls_are_not_accepted(self):
        for options in ({"raw_stalls": True}, {"foreground": False}):
            with self.subTest(options=options):
                _, report = self.run_recording(container="apv", new_output=True, **options)
                self.assertEqual(report["result"], "INCOMPLETE")
                self.assertNotIn("emergencyHomeRequested", report)

    def test_apv_storage_or_transfer_failure_preserves_all_source_identities(self):
        for options in ({"transfer_space": False}, {"pull_fails": True}):
            with self.subTest(options=options):
                _, report = self.run_recording(container="apv", new_output=True, **options)
                self.assertEqual(report["result"], "INCOMPLETE")
                self.assertEqual(len(report["newOutputs"]), 4)
                self.assertFalse(any(entry["transferred"] for entry in report["newOutputs"]))

    def test_apv_progress_requires_timing_ingress_and_rejects_terminal_or_failure(self):
        progress = ("RAW APV timing: sourceTimestamp=123 input=p210\n"
                    "RAW APV frame: sourceTimestamp=123 frames=9 bytes=900")
        self.assertEqual(record.apv_writer_frames(progress, "p210"), 9)
        self.assertEqual(record.apv_writer_frames(progress.splitlines()[1], "p210"), 0)
        for terminal in (
            "RAW APV retired: frames=9 bytes=900",
            "mcraw summary: frames=9 bytes=900 audioWritten=2",
            "VIDEO_CADENCE active_frames=9 recorder_finalized=true",
            "11-13 00:00:00.000 1 1 E RawVideoProcessor: RAW APV finalization failed",
        ):
            with self.subTest(terminal=terminal), self.assertRaises(RuntimeError):
                record.apv_writer_frames(progress + "\n" + terminal, "p210")

    def test_apv_terminal_rejects_failed_frames_or_audio_and_invalid_counters(self):
        valid = ("RAW APV timing: sourceTimestamp=123 input=p210\n"
                 "RAW APV retired: frames=20 bytes=900 cancelledAtRetirement=1 "
                 "notReadyDrops=2 queueFullDrops=3 failedDrops=0; audio=FLAC-sidecar")
        record.require_apv_summary(valid, "p210")
        for invalid in (
            valid + "\n" + valid, valid.replace("frames=20", "frames=0"),
            valid.replace("failedDrops=0", "failedDrops=1"),
            valid.replace("audio=FLAC-sidecar", "audio=none"),
            valid.replace("queueFullDrops=3", "queueFullDrops=-1"),
            valid.replace("input=p210", "input=rgb10"),
        ):
            with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                record.require_apv_summary(invalid, "p210")

    def test_apv_directory_validation_rejects_parent_traversal(self):
        with self.assertRaises(ValueError):
            record.require_apv_outputs([
                "/sdcard/DCIM/PhotonCamera/Raw/../" + name for name in
                ("RAW_APV.mp4", "RAW_MIC.flac", "RAW_AV_SYNC.json", "GYROFLOW.gcsv")])

    def test_apv_ingress_argument_is_explicit_and_exclusive_before_any_device_access(self):
        base = ["record.py", "--adb", "/test/adb", "--serial", "test-device",
                "--ui-helper", "/unused/ui.py", "--output", "/unused/capture",
                "--expected-hud", "test configuration"]
        for options in (["--container", "apv"],
                        ["--container", "mcraw", "--apv-input", "p210"],
                        ["--apv-input", "rgb10"]):
            with self.subTest(options=options), patch("sys.argv", base + options), \
                    patch.object(record, "run_owned_subprocess") as device, \
                    contextlib.redirect_stderr(io.StringIO()), self.assertRaises(SystemExit):
                try:
                    record.main()
                finally:
                    device.assert_not_called()

    def test_apv_clock_rejects_missing_or_failed_audio_and_nonobject_metadata(self):
        clock = {"schema": "photon-raw-av-clock-v1", "videoFile": "RAW_APV.mp4",
                 "audioFile": "RAW_MIC.flac", "encodedVideoFrames": 20,
                 "cameraTimestampSource": 1, "cameraClockComparableToBootTime": True,
                 "firstEncodedVideoPtsUs": 0, "firstEncodedCameraTimestampNs": 1000,
                 "sharedBootTimeClockAvailable": False,
                 "audioVideoSynchronizationQualified": False,
                 "audio": {"timebase": "CLOCK_BOOTTIME", "sampleRate": 48000,
                           "channels": 2, "pcmFramesWritten": 48000,
                           "clockPollingEnabled": True, "clockPolls": 20,
                           "unavailableClockPolls": 20, "lastClockStatus": -3,
                           "recordingFailed": False,
                           "hardwareClockAnchorsAvailable": False,
                           "fileSampleZeroMappingVerified": False}}
        invalid = [[], dict(clock, audio=None),
                   dict(clock, audio={**clock["audio"], "recordingFailed": True}),
                   dict(clock, audio={**clock["audio"], "pcmFramesWritten": 0}),
                   dict(clock, audio={**clock["audio"], "fileSampleZeroMappingVerified": "false"}),
                   dict(clock, audio={**clock["audio"], "fileSampleZeroMappingVerified": True}),
                   dict(clock, audio={**clock["audio"], "clockPolls": 1,
                                     "unavailableClockPolls": 2}),
                   dict(clock, audio={**clock["audio"],
                                     "hardwareClockAnchorsAvailable": True}),
                   dict(clock, audio={**clock["audio"],
                                     "hardwareClockAnchorsAvailable": True,
                                     "firstHardwareFramePosition": 0,
                                     "firstHardwareBootTimeNs": 20,
                                     "pcmFramesWrittenAtFirstObservation": 100,
                                     "lastHardwareFramePosition": 1,
                                     "lastHardwareBootTimeNs": 10,
                                     "pcmFramesWrittenAtLastObservation": 200}),
                   dict(clock, sharedBootTimeClockAvailable=True),
                   dict(clock, videoFile="other.mp4")]
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "clock.json"
            for value in invalid:
                with self.subTest(value=value), self.assertRaises(ValueError):
                    path.write_text(json.dumps(value))
                    record.require_apv_clock(path, 20)

    def test_apv_waits_for_asynchronous_gyro_before_transfer_and_acceptance(self):
        summary = ("RAW APV timing: sourceTimestamp=123 input=p210\n"
                   "RAW APV retired: frames=20 bytes=12345 cancelledAtRetirement=1 "
                   "notReadyDrops=0 queueFullDrops=2 failedDrops=0; audio=FLAC-sidecar")
        gyro = ("\nGCSV written: 400 samples -> "
                "/storage/emulated/0/DCIM/PhotonCamera/Raw/new/GYROFLOW.gcsv")
        _, report = self.run_recording(
            container="apv", new_output=True, cadence=[summary, summary + gyro])
        self.assertEqual(report["result"], "CAPTURE_RETIRED_REQUIRES_DECODE")
        self.assertTrue(report["gyroRetirementObserved"])
        self.assertFalse(report["retirementRequiresFurtherVerification"])

    def test_apv_missing_failed_or_foreign_gyro_fails_closed_without_device_probe(self):
        for gyro in (
            "", "11-13 00:00:00.000 1 1 E Gyro: GCSV write error (disk full)",
            "GCSV written: 400 samples -> /storage/emulated/0/DCIM/PhotonCamera/Raw/other/GYROFLOW.gcsv",
        ):
            with self.subTest(gyro=gyro):
                _, report = self.run_recording(container="apv", new_output=True, apv_gyro=gyro)
                self.assertEqual(report["result"], "INCOMPLETE")
                if "/other/" in gyro:
                    self.assertEqual(len(report["newOutputs"]), 4)
                    self.assertTrue(all(
                        not entry["transferred"]
                        for entry in report["newOutputs"]))
                else:
                    self.assertEqual(report["newOutputs"], [])
                    self.assertTrue(report["restorationPending"])
                    self.assertTrue(report["retirementUnverified"])
                    self.assertFalse(
                        report["operatorOwnership"]["ownershipActive"])

    def test_apv_gyro_completion_must_be_unique_and_nonempty(self):
        valid = "GCSV written: 400 samples -> /sdcard/DCIM/PhotonCamera/Raw/new/GYROFLOW.gcsv"
        for invalid in ("", valid + "\n" + valid, valid.replace("400", "0")):
            with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                record.require_apv_gyro(invalid)

    def test_apv_lost_final_gyro_evidence_revokes_capture_success(self):
        summary = ("RAW APV timing: sourceTimestamp=123 input=p210\n"
                   "RAW APV retired: frames=20 bytes=12345 cancelledAtRetirement=1 "
                   "notReadyDrops=0 queueFullDrops=2 failedDrops=0; audio=FLAC-sidecar")
        gyro = ("\nGCSV written: 400 samples -> "
                "/storage/emulated/0/DCIM/PhotonCamera/Raw/new/GYROFLOW.gcsv")
        _, report = self.run_recording(container="apv", new_output=True,
                                      cadence=[summary + gyro, summary])
        self.assertEqual(report["result"], "INCOMPLETE")
        self.assertTrue(report["retirementRequiresFurtherVerification"])
        self.assertFalse(any(entry["transferred"] for entry in report["newOutputs"]))

    def test_observer_failure_retires_owned_foreground_via_home_and_retains_output(self):
        taps, report = self.run_recording(
            new_output=True, observer_fails=True)
        self.assertEqual(len(taps), 1)
        self.assertEqual(report["result"], "INCOMPLETE")
        self.assertTrue(report["emergencyHomeRequested"])
        self.assertTrue(report["cameraReleased"])
        self.assertTrue(report["audioReleased"])
        self.assertFalse(report["retirementRequiresFurtherVerification"])
        self.assertTrue(report["newOutputs"][0]["transferred"])
        self.assertIn("retirementObserverError", report)

    def test_observer_failure_never_backgrounds_another_foreground_app(self):
        taps, report = self.run_recording(observer_fails=True, foreground=False)
        self.assertEqual(len(taps), 1)
        self.assertEqual(report["result"], "INCOMPLETE")
        self.assertTrue(report["retirementRequiresFurtherVerification"])
        self.assertNotIn("emergencyHomeRequested", report)

    def test_disconnected_retirement_still_persists_failure_receipt(self):
        taps, report = self.run_recording(observer_fails=True, retirement_disconnect=True)
        self.assertEqual(len(taps), 1)
        self.assertEqual(report["result"], "INCOMPLETE")
        self.assertTrue(report["retirementRequiresFurtherVerification"])
        self.assertNotIn("emergencyHomeRequested", report)

    def test_raw_actual_recorder_flow_uses_raw_summary_and_requires_decode(self):
        taps, report = self.run_recording(
            container="mcraw", new_output=True, active_observer_fails=True)
        self.assertEqual(len(taps), 2)
        self.assertEqual(report["result"], "CAPTURE_RETIRED_REQUIRES_DECODE")
        self.assertEqual(len(report["rawSummary"]), 1)
        self.assertNotIn("cadence", report)
        self.assertTrue(report["newOutputs"][0]["transferred"])
        self.assertEqual(report["activeObservation"], "OWNED_PROCESS_WRITER_LOG_PROGRESS")
        self.assertGreater(report["rawBeforeStopWriterFrames"], report["rawStartWriterFrames"])

    def test_raw_early_end_does_not_restart_the_idle_shutter(self):
        taps, report = self.run_recording(container="mcraw", new_output=True, ends_early=True)
        self.assertEqual(len(taps), 1)
        self.assertEqual(report["result"], "INCOMPLETE")
        self.assertNotIn("emergencyNormalStopRequested", report)

    def test_raw_stalled_writer_is_not_a_successful_control(self):
        taps, report = self.run_recording(container="mcraw", new_output=True, raw_stalls=True)
        self.assertEqual(len(taps), 2)
        self.assertEqual(report["result"], "INCOMPLETE")

    def test_raw_stop_does_not_tap_a_foreign_foreground_app(self):
        taps, report = self.run_recording(container="mcraw", new_output=True, foreground=False)
        self.assertEqual(len(taps), 1)
        self.assertEqual(report["result"], "INCOMPLETE")
        self.assertTrue(report["retirementRequiresFurtherVerification"])
        self.assertNotIn("emergencyHomeRequested", report)

    def test_raw_without_output_is_not_capture_success(self):
        _, report = self.run_recording(container="mcraw")
        self.assertEqual(report["result"], "INCOMPLETE")

    def test_failed_transfer_preserves_report_and_device_output_identity(self):
        for container in ("mp4", "mcraw"):
            with self.subTest(container=container):
                _, report = self.run_recording(container=container, new_output=True, pull_fails=True)
                self.assertEqual(report["result"], "INCOMPLETE")
                self.assertIn("new." + container, report["newOutputs"][0]["devicePath"])
                self.assertFalse(report["newOutputs"][0]["transferred"])

    def test_recording_storage_failure_retains_source_without_unsafe_copy(self):
        for container in ("mp4", "mcraw"):
            with self.subTest(container=container):
                _, report = self.run_recording(
                    container=container, new_output=True, transfer_space=False)
                self.assertEqual(report["result"], "INCOMPLETE")
                self.assertIn("new." + container, report["newOutputs"][0]["devicePath"])
                self.assertFalse(report["newOutputs"][0]["transferred"])

    def test_early_failure_never_taps_idle_shutter_again(self):
        taps, report = self.run_recording(ends_early=True)
        self.assertEqual(len(taps), 1)
        self.assertEqual(report["result"], "INCOMPLETE")
        self.assertNotIn("emergencyNormalStopRequested", report)

    def test_normal_recording_stops_once_and_requires_decode(self):
        taps, report = self.run_recording()
        self.assertEqual(len(taps), 2)
        self.assertEqual(report["result"], "CAPTURE_RETIRED_REQUIRES_DECODE")
        self.assertTrue(report["audioReleased"])

    def test_failed_finalization_is_not_capture_success(self):
        taps, report = self.run_recording(
            cadence="VIDEO_CADENCE active_frames=20 recorder_finalized=false")
        self.assertEqual(len(taps), 2)
        self.assertEqual(report["result"], "INCOMPLETE")

    def test_early_failure_retains_delayed_terminal_evidence_without_promoting(self):
        taps, report = self.run_recording(ends_early=True, cadence=[
            "", "VIDEO_CADENCE active_frames=0 recorder_finalized=false"])
        self.assertEqual(len(taps), 1)
        self.assertEqual(report["result"], "INCOMPLETE")
        self.assertTrue(report["audioReleased"])
        self.assertTrue(report["terminalCadenceObserved"])
        self.assertIn("recorder_finalized=false", report["cadence"][0])

    def test_missing_terminal_evidence_is_explicit_not_success(self):
        taps, report = self.run_recording(ends_early=True, cadence="")
        self.assertEqual(len(taps), 1)
        self.assertEqual(report["result"], "INCOMPLETE")
        self.assertFalse(report["terminalCadenceObserved"])
        self.assertTrue(report["retirementRequiresFurtherVerification"])

    def test_lost_final_retirement_evidence_revokes_capture_success(self):
        taps, report = self.run_recording(cadence=[
            "VIDEO_CADENCE active_frames=20 recorder_finalized=true", ""])
        self.assertEqual(len(taps), 2)
        self.assertEqual(report["result"], "INCOMPLETE")
        self.assertTrue(report["retirementRequiresFurtherVerification"])


if __name__ == "__main__":
    unittest.main()
