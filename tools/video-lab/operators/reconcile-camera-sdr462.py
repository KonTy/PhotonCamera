from pathlib import Path
from operator_paths import evidence_root

SOURCE_DIRECTORY = Path(__file__).resolve().parent
from fractions import Fraction
import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from analyze import video_timing

out = evidence_root()


def verify_retained_diagnostic_log_exception(preservation, current):
    assert preservation["previousPathsRetained"] is False
    old_raw = Path(preservation["previousManifest"]).read_bytes()
    assert hashlib.sha256(old_raw).hexdigest() == preservation["previousManifestSha256"]
    current_raw = Path(preservation["manifest"]).read_bytes()
    assert hashlib.sha256(current_raw).hexdigest() == preservation["manifestSha256"]
    assert json.loads(current_raw) == current
    previous = json.loads(old_raw)
    for manifest in (previous, current):
        assert manifest["readback_and_device_bookends_verified"]
        assert manifest["device"] == "3B164H00N0900000"
        assert manifest["package"] == "com.particlesdevs.photoncamera"
    before = {(r["scope"], r["path"]): r for r in previous["records"]}
    after = {(r["scope"], r["path"]): r for r in current["records"]}
    assert len(before) == preservation["previousDataRecords"]
    assert len(after) == preservation["dataRecords"]
    missing = before.keys() - after.keys()
    assert len(missing) == 1
    assert missing == {tuple(k) for k in preservation["missingPreviousPaths"]}
    retained = preservation["missingPreviousContentIndependentlyRetained"]
    assert len(retained) == 1
    key = next(iter(missing))
    assert key[0] == "shared"
    assert Path(key[1]).parent == Path("DCIM/PhotonCamera/PhotonLog")
    assert re.fullmatch(r"log-\d{4}-\d{2}-\d{2}\.txt", Path(key[1]).name)
    assert retained[0] == before[key]
    saved = Path(retained[0]["preserved_object"])
    assert saved.is_file() and saved.stat().st_size == retained[0]["bytes"]
    with saved.open("rb") as stream:
        assert hashlib.file_digest(stream, "sha256").hexdigest() == retained[0]["sha256"]
    for key in before.keys() & after.keys():
        if key[0] == "shared" and Path(key[1]).parent != Path("DCIM/PhotonCamera/PhotonLog"):
            assert before[key]["sha256"] == after[key]["sha256"]


def verify_endurance_timeline(capture, resource_directory, cap):
    assert 61 <= cap <= 3600 and capture["requestedSeconds"] == cap
    assert capture["enduranceUntilLimit"] and capture["audioReleased"]
    assert capture["terminalCadenceObserved"]
    assert not capture["retirementRequiresFurtherVerification"]
    samples = capture["recordingResourceSamples"]
    planned = [*range(0, cap, 20), cap]
    assert samples and len(samples) <= len(planned)
    assert [s["targetOffsetSeconds"] for s in samples] == planned[:len(samples)]
    temperatures = {0: [], 1: [], 3: []}
    sensor_statuses = set()
    previous_elapsed, previous_size = -1, -1
    boundaries = []
    usb_powered = []
    for sample in samples:
        texts = {}
        assert set(sample["files"]) == {"battery", "thermal", "memory", "storage"}
        for name, retained in sample["files"].items():
            path = resource_directory / retained["file"]
            assert path.parent == resource_directory
            payload = path.read_bytes()
            assert hashlib.sha256(payload).hexdigest() == retained["sha256"]
            texts[name] = payload.decode()
        battery = texts["battery"]
        level = int(re.search(r"^\s*level:\s*(\d+)\s*$", battery, re.M)[1])
        temperature = int(re.search(r"^\s*temperature:\s*(\d+)\s*$", battery, re.M)[1])
        usb_powered.append(re.search(r"^\s*USB powered:\s*(true|false)\s*$", battery, re.M)[1] == "true")
        thermal = int(re.search(r"^Thermal Status:\s*(\d+)\s*$", texts["thermal"], re.M)[1])
        free_bytes = int(texts["storage"].splitlines()[1].split()[3]) * 1024
        assert level == sample["batteryPercent"] and temperature == sample["batteryTemperatureTenthsC"]
        assert thermal == sample["thermalStatus"] and free_bytes == sample["deviceDataFreeBytes"]
        assert f"MEMINFO in pid {capture['pid']} [" in texts["memory"]
        assert re.search(r"\bTOTAL PSS:\s*(\d+)", texts["memory"])
        assert sample["elapsedSeconds"] >= sample["targetOffsetSeconds"]
        assert sample["elapsedSeconds"] > previous_elapsed
        assert sample["recordedBytes"] > previous_size
        previous_elapsed, previous_size = sample["elapsedSeconds"], sample["recordedBytes"]
        assert set(sample["hostFreeBytes"]) == {"/", "/mnt/code"}
        required = 25 * 1024**3 + 2 * (sample["recordedBytes"] + 2 * 1024**3)
        conditions = [
            (level <= 30, "BATTERY_RESERVE"),
            (temperature >= 400, "BATTERY_TEMPERATURE"),
            (thermal > 0, "ANDROID_THERMAL_WARNING"),
            (free_bytes < 27 * 1024**3, "DEVICE_STORAGE_RESERVE"),
            (min(sample["hostFreeBytes"].values()) < 25 * 1024**3, "HOST_STORAGE_RESERVE"),
            (sample["transferFilesystemFreeBytes"] < required, "TRANSFER_PRESERVATION_RESERVE"),
        ]
        boundary = next((name for reached, name in conditions if reached), None)
        assert sample["safetyBoundary"] == boundary
        boundaries.append(boundary)
        current = texts["thermal"].split("Current temperatures from HAL:\n", 1)[1]
        current = current.split("Current cooling devices from HAL:", 1)[0]
        sensors = re.findall(
            r"Temperature\{mValue=([-+]?\d+(?:\.\d+)?), mType=(\d+), "
            r"mName=([^,}]+), mStatus=(\d+)\}", current)
        assert all(any(int(kind) == required_kind for _, kind, _, _ in sensors)
                   for required_kind in temperatures)
        for value, kind, _, status in sensors:
            if int(kind) in temperatures:
                temperatures[int(kind)].append(float(value))
                sensor_statuses.add(int(status))
    assert not any(boundaries[:-1])
    reason = boundaries[-1]
    if reason is None:
        assert samples[-1]["targetOffsetSeconds"] == cap
        reason = "DURATION_CAP"
    assert capture["enduranceStopReason"] == reason
    assert capture["enduranceReachedSafetyBoundary"] == (reason != "DURATION_CAP")
    assert capture["newOutputs"][0]["bytes"] >= samples[-1]["recordedBytes"]
    last = samples[-1]
    return {
        "capSeconds": cap, "observationSamples": len(samples),
        "lastObservationOffsetSeconds": last["targetOffsetSeconds"],
        "lastObservationElapsedSeconds": last["elapsedSeconds"],
        "stopReason": reason, "firstSampledBoundaryVerified": True,
        "resourceHashesVerified": True, "recordedOutputGrowthVerified": True,
        "maximumObservationDelaySeconds": max(
            s["elapsedSeconds"] - s["targetOffsetSeconds"] for s in samples),
        "initialBatteryPercent": samples[0]["batteryPercent"],
        "finalBatteryPercent": last["batteryPercent"],
        "peakBatteryC": max(s["batteryTemperatureTenthsC"] for s in samples) / 10,
        "finalBatteryC": last["batteryTemperatureTenthsC"] / 10,
        "androidThermalStatuses": sorted({s["thermalStatus"] for s in samples}),
        "currentHalRangesC": {name: [min(temperatures[kind]), max(temperatures[kind])]
                              for kind, name in ((0, "cpu"), (1, "gpu"), (3, "skin"))},
        "currentHalSensorStatuses": sorted(sensor_statuses),
        "cachedTemperaturesExcluded": True, "usbPoweredThroughout": all(usb_powered),
        "finalDeviceFreeBytes": last["deviceDataFreeBytes"],
        "finalTransferFilesystemFreeBytes": last["transferFilesystemFreeBytes"],
        "finalTransferReservationRequiredBytes":
            25 * 1024**3 + 2 * (last["recordedBytes"] + 2 * 1024**3),
        "captureOperationElapsedSecondsNotVideoDuration": capture["elapsedSeconds"],
        "physicalQualityOrUnpluggedBatteryLifeQualified": False,
    }


parser = argparse.ArgumentParser()
parser.add_argument("--batch", type=Path, required=True)
parser.add_argument("--preservation", type=Path, required=True)
parser.add_argument("--output", type=Path, required=True)
parser.add_argument("--continuous-endurance", action="store_true")
parser.add_argument("--preserved-diagnostic-log-expiry", action="store_true")
args = parser.parse_args()
batch_path, preservation_path, destination = args.batch, args.preservation, args.output
assert all(path.is_relative_to(out) for path in (batch_path, preservation_path, destination))
assert not destination.exists()
batch = json.loads(batch_path.read_text())
preservation = json.loads(preservation_path.read_text())
assert batch["version"] == preservation["version"] >= 27286
assert batch["normalSettingsRestored"] and batch["homeCameraAudioIdle"]
assert preservation["independentReadback"]
assert preservation["previousMediaUnchanged"] and preservation["newCaptureObjectsHashMatch"]
assert preservation["dataRecords"] >= preservation["previousDataRecords"]
manifest = json.loads(Path(preservation["manifest"]).read_text())
if args.preserved_diagnostic_log_expiry:
    assert args.continuous_endurance
    assert Path(preservation["previousManifest"]) == Path(batch["baseline"])
    verify_retained_diagnostic_log_exception(preservation, manifest)
else:
    assert preservation["previousPathsRetained"]
records = {(row["scope"], row["path"]): row for row in manifest["records"]}
lenses = {"1x": "2", "0.6x": "3", "3x": "4", "9.8x": "5"}
assert batch["sustainedEightK"]
if args.continuous_endurance:
    cap = batch["continuousEnduranceSecondsCap"]
    assert batch["secondsRequestedPerCase"] == cap and 61 <= cap <= 3600
    assert len(batch["cases"]) == 1
else:
    assert batch["secondsRequestedPerCase"] == 60
assert len(batch["cases"]) > 0
rows = []
uncaptured = []
for parent in batch["cases"]:
    requested_fps, bitrate = parent["requestedFps"], parent["requestedBitrateMbps"]
    color = parent["color"]
    if args.continuous_endurance:
        assert parent["lens"] in ("1x", "0.6x", "9.8x")
        assert (requested_fps, bitrate, color) == (60, 200, "sdr10")
    assert requested_fps in (30, 50, 60) and bitrate in (15, 30, 50, 100, 150, 200)
    assert color in ("sdr8", "sdr10", "hlg10", "hdr10")
    hdr = color in ("hlg10", "hdr10")
    assert not hdr or batch["recorderOnlyHdr"]
    if parent["status"] != "CAPTURE_DECODE_REQUEST_PASS":
        uncaptured.append(parent)
        continue
    matrix = json.loads(Path(parent["matrix"]).read_text())
    assert len(matrix["cases"]) == 1
    case = matrix["cases"][0]
    capture = case["capture"]
    if args.continuous_endurance:
        assert case["homeCameraAudioIdleDuringHostDecode"]
    analysis_path = Path(case["analysisReport"])
    analysis = json.loads(analysis_path.read_text())
    assert analysis["full_video_audio_decode"] == "PASS" and not analysis["request_mismatches"]
    assert len(capture["newOutputs"]) == 1
    media = capture["newOutputs"][0]
    path = Path(media["localPath"])
    endurance = (verify_endurance_timeline(capture, path.parent, cap)
                 if args.continuous_endurance else None)
    with path.open("rb") as stream:
        media_hash = hashlib.file_digest(stream, "sha256").hexdigest()
    assert media_hash == media["sha256"] == analysis["capture_sha256"]
    key = ("shared", str(Path(media["devicePath"]).relative_to("/sdcard")))
    assert records[key]["sha256"] == media_hash
    startup = path.parent / capture["startupCaptureLog"]["file"]
    startup_bytes = startup.read_bytes()
    assert hashlib.sha256(startup_bytes).hexdigest() == capture["startupCaptureLog"]["sha256"]
    startup_text = startup_bytes.decode()
    graph = (";record_only_hdr=true;preview_during_record=false;record_only_capture=true"
             if hdr else
             ";record_only_hdr=false;preview_during_record=true;record_only_capture=false")
    assert "routed_camera=" + lenses[parent["lens"]] + graph in startup_text
    assert (f"fps={requested_fps};playback_fps={requested_fps};silent=false;"
            f"bitrate={bitrate * 1000000};color={color};") in startup_text
    frame_data = json.loads((analysis_path.parent / "video-frames.json").read_text())
    frames = frame_data["frames"]
    timing = video_timing(frames, analysis["decoded_timing"]["time_base"], requested_fps)
    assert timing == analysis["decoded_timing"]
    tick = Fraction(timing["time_base"])
    span = (frames[-1]["pts"] - frames[0]["pts"]) * tick
    rate = Fraction(len(frames) - 1, 1) / span
    missing = timing["estimated_missing_frame_intervals"]
    assert span >= 60 and abs(rate - requested_fps) <= Fraction(requested_fps, 50)
    if endurance:
        assert span >= endurance["lastObservationOffsetSeconds"]
    timing_pass = missing * 60 <= 2 * span
    assert len(capture["cadence"]) == 1
    cadence = dict(re.findall(r"(\w+)=(\S+)", capture["cadence"][0]))
    assert cadence["callback_domain"] == "CAMERA2_CAPTURE_RESULTS"
    assert cadence["recorder_finalized"] == "true"
    for name in ("invalid_timestamps", "non_increasing_timestamps", "invalid_frame_numbers",
                 "non_increasing_frame_numbers", "unreliable_buffer_loss_frames",
                 "callbacks_without_recorder_target_proof", "active_capture_failures"):
        assert int(cadence[name]) == 0
    owned_span = int(cadence["sensor_span_ns"])
    losses = int(cadence["active_buffer_losses"])
    assert owned_span >= 60 * 10**9
    owned_pass = losses * 60 * 10**9 <= 2 * owned_span
    assert owned_span == int(cadence["last_sensor_timestamp_ns"]) - int(cadence["first_sensor_timestamp_ns"])
    row_verified = False
    if not hdr and bitrate == 50 and parent["lens"] in ("1x", "3x"):
        rates = set(case["failedSdrEightKRatesAbsentFromWholeFnRow"])
        assert {"24 fps", "240 fps", "30 fps"} <= rates and "50 fps" not in rates
        assert ("60 fps" in rates) == (parent["lens"] == "1x")
        row_verified = True
    if hdr and bitrate == 50:
        rates = set(case["failed8kHdrRatesAbsentFromWholeFnRow"])
        assert {"24 fps", "30 fps", "240 fps"} <= rates and "60 fps" not in rates
        assert ("50 fps" in rates) == (parent["lens"] in ("0.6x", "9.8x"))
        row_verified = True
    if (batch["version"] >= 27287 and bitrate == 200 and parent["lens"] == "3x"
            and color == "sdr10"):
        if batch["version"] >= 27288:
            rates = set(case["failedThreeXSdr10EightK30And60AbsentFromWholeFnRow"])
            assert {"24 fps", "50 fps", "240 fps"} <= rates
            assert not {"30 fps", "60 fps"} & rates
        else:
            rates = set(case["failedThreeXSdr10EightK60AbsentFromWholeFnRow"])
            assert {"24 fps", "30 fps", "50 fps", "240 fps"} <= rates and "60 fps" not in rates
        row_verified = True
    audio = analysis["decoded_audio"]
    assert audio["raw_pts_strictly_monotonic"] and audio["decoded_frames"] > 0
    assert audio["gaps_above_one_timebase_tick"] == audio["overlaps_above_one_timebase_tick"] == 0
    assert analysis["video"]["width"] == 7680 and analysis["video"]["height"] == 4320
    assert analysis["video"]["codec"] == "hevc"
    assert analysis["video"]["pixels_and_color"]["component_bit_depths"] == [8 if color == "sdr8" else 10]
    if hdr:
        pixels = analysis["video"]["pixels_and_color"]
        assert pixels["color_primaries"] == "bt2020" and pixels["color_space"] == "bt2020nc"
        assert pixels["color_transfer"] == ("arib-std-b67" if color == "hlg10" else "smpte2084")
        assert pixels["hdr_transfer_signalling"] == ("HLG" if color == "hlg10" else "PQ")
    resources = []
    samples = capture.get("recordingResourceSamples", [])
    if samples and not args.continuous_endurance:
        assert [row["targetOffsetSeconds"] for row in samples] == [0, 20, 40, 60]
    for sample in samples:
        texts = {}
        for name, retained in sample["files"].items():
            resource_path = path.parent / retained["file"]
            payload = resource_path.read_bytes()
            assert hashlib.sha256(payload).hexdigest() == retained["sha256"]
            texts[name] = payload.decode()
        assert f"MEMINFO in pid {capture['pid']} [" in texts["memory"]
        pss = int(re.search(r"\bTOTAL PSS:\s*(\d+)", texts["memory"])[1])
        temperature = int(re.search(r"^\s*temperature:\s*(\d+)", texts["battery"], re.M)[1])
        thermal = int(re.search(r"^Thermal Status:\s*(\d+)", texts["thermal"], re.M)[1])
        free_bytes = int(texts["storage"].splitlines()[1].split()[3]) * 1024
        assert temperature == sample["batteryTemperatureTenthsC"]
        assert thermal == sample["thermalStatus"]
        assert free_bytes == sample["deviceDataFreeBytes"]
        if not args.continuous_endurance:
            assert temperature < 400 and sample["batteryPercent"] >= 30
            assert min(sample["hostFreeBytes"].values()) >= 25 * 1024**3
        resources.append(dict(offsetSeconds=sample["targetOffsetSeconds"], pssKiB=pss,
                              batteryTemperatureTenthsC=temperature, thermalStatus=thermal,
                              deviceFreeBytes=free_bytes))
    packets = json.loads(subprocess.check_output(
        ["ffprobe", "-v", "error", "-select_streams", "v:0", "-show_packets",
         "-show_entries", "packet=pts,size,duration", "-of", "json", str(path)],
        timeout=1800 if args.continuous_endurance else 120))["packets"]
    assert len(packets) == len(frames)
    packet_span = (max(int(p["pts"]) + int(p["duration"]) for p in packets)
                   - min(int(p["pts"]) for p in packets)) * tick
    packet_mbps = Fraction(sum(int(p["size"]) for p in packets) * 8, 1000000) / packet_span
    rows.append(dict(lens=parent["lens"], color=color, requestedFps=requested_fps,
                     requestedBitrateMbps=bitrate,
                     frames=len(frames), fps=float(rate), spanSeconds=float(span),
                     estimatedMissingIntervals=missing, ownedBufferLosses=losses,
                     ownedSpanNs=owned_span,
                     callbackGapEvents=int(cadence["gaps_above_one_and_half_nominal_periods"]),
                     sustainedDeliveryScreenPass=timing_pass and owned_pass, startupLogHashVerified=True,
                     exactSharedPreviewGraphVerified=not hdr, exactRecorderOnlyGraphVerified=hdr,
                     failedRateRowVerified=row_verified,
                     actualVideoMbps=analysis["video"]["average_stream_mbps"],
                     independentPacketVideoMbps=float(packet_mbps), recordingResources=resources,
                     mediaSha256=media_hash, preservationReceipt=str(preservation_path)))
    if endurance:
        rows[-1]["continuousEndurance"] = endurance
report = dict(scope="BOUNDED_SUSTAINED_FN_VIDEO_NOT_PHYSICAL_QUALITY",
              cases=rows, uncapturedOrFailedCases=uncaptured,
              totalDecodedFrames=sum(row["frames"] for row in rows),
              callbackGapsAreNotEncodedOrPhysicalLossCounts=True,
              physicalQualityQualified=False, widerBitratesQualified=False,
              dataRecords=preservation["dataRecords"], originalBatch=str(batch_path))
if args.continuous_endurance:
    assert len(rows) == 1 and not uncaptured
    report["scope"] = "USB_POWERED_SAFETY_LIMITED_CONTINUOUS_ENDURANCE_NOT_HANDSET_MAXIMUM"
    if args.preserved_diagnostic_log_expiry:
        report["preservationPathException"] = {
            "previousPathsRetained": False,
            "missingPreviousPaths": preservation["missingPreviousPaths"],
            "missingDiagnosticContentFreshlyHashVerified": True,
            "allOtherPreviousPathsRetained": True,
        }
with destination.open("x") as stream:
    json.dump(report, stream, indent=2)
    stream.write("\n")
print(json.dumps(report, indent=2))
