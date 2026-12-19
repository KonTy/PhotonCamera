#!/usr/bin/env python3
"""Record the current canonical camera UI configuration; never change preferences.

Requires explicit device-test authorization and a verified user-data preservation
before invocation. Retains every new recording, including partial output.
"""

import argparse
import ast
import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import re
import shlex
import shutil
import subprocess
import time

from report_io import write_json
from operators.operator_paths import (
    OperatorOwnershipLost,
    OperatorRunOwnership,
    run_owned_subprocess,
)


PACKAGE = "com.particlesdevs.photoncamera"


def observe_recording_resources(device, output, pid, seconds, samples, *,
                                endurance=False, remote_output=None, prefix="resource"):
    started = time.monotonic()
    for index, offset in enumerate([*range(0, seconds, 20), seconds]):
        time.sleep(max(0, started + offset - time.monotonic()))
        if device("shell", "pidof", PACKAGE).strip() != pid:
            raise RuntimeError("Resource observation lost the owned recording process")
        texts = {
            "battery": device("shell", "dumpsys", "battery"),
            "thermal": device("shell", "dumpsys", "thermalservice"),
            "memory": device("shell", "dumpsys", "meminfo", pid),
            "storage": device("shell", "df", "-k", "/data"),
        }
        files = {}
        for name, text in texts.items():
            path = output / f"{prefix}-{index:02d}-{name}.txt"
            with path.open("x") as stream:
                stream.write(text)
            files[name] = {"file": path.name, "sha256": hashlib.sha256(path.read_bytes()).hexdigest()}
        level = re.search(r"^\s*level:\s*(\d+)\s*$", texts["battery"], re.M)
        temperature = re.search(r"^\s*temperature:\s*(\d+)\s*$", texts["battery"], re.M)
        thermal = re.search(r"^Thermal Status:\s*(\d+)\s*$", texts["thermal"], re.M)
        if not level or not temperature or not thermal:
            raise ValueError("Required battery/thermal resource fields are missing")
        if not texts["memory"].strip() or "No process found" in texts["memory"]:
            raise ValueError("Owned recording memory report is unavailable")
        storage = texts["storage"].splitlines()
        if len(storage) != 2 or len(storage[1].split()) < 6:
            raise ValueError("Device storage report has an unsupported shape")
        free_bytes = int(storage[1].split()[3]) * 1024
        sample = {
            "elapsedSeconds": time.monotonic() - started, "targetOffsetSeconds": offset,
            "batteryPercent": int(level[1]), "batteryTemperatureTenthsC": int(temperature[1]),
            "thermalStatus": int(thermal[1]), "deviceDataFreeBytes": free_bytes,
            "hostFreeBytes": {path: shutil.disk_usage(path).free for path in ("/", "/mnt/code")},
            "files": files,
        }
        samples.append(sample)
        if endurance:
            activities = device("shell", "dumpsys", "activity", "activities")
            if not re.search(r"\btopResumedActivity=.*\s" + re.escape(PACKAGE) + r"/",
                             activities):
                raise RuntimeError("Endurance observation lost the owned foreground app")
            size = 0
            if remote_output is not None:
                size = int(device("shell", "stat", "-c", "%s", remote_output).strip())
            if size < 0:
                raise ValueError("Recording output has an invalid size")
            sample["recordedBytes"] = size
            sample["transferFilesystemFreeBytes"] = shutil.disk_usage(output).free
            if remote_output is not None and len(samples) > 1:
                if size <= samples[-2]["recordedBytes"]:
                    raise RuntimeError("Owned endurance output stopped growing")
            # Keep room for transfer, preservation and another observation interval.
            required = 25 * 1024**3 + 2 * (size + 2 * 1024**3)
            boundary = (
                "BATTERY_RESERVE" if sample["batteryPercent"] <= 30 else
                "BATTERY_TEMPERATURE" if sample["batteryTemperatureTenthsC"] >= 400 else
                "ANDROID_THERMAL_WARNING" if sample["thermalStatus"] > 0 else
                "DEVICE_STORAGE_RESERVE" if free_bytes < 27 * 1024**3 else
                "HOST_STORAGE_RESERVE" if any(
                    free < 25 * 1024**3 for free in sample["hostFreeBytes"].values()) else
                "TRANSFER_PRESERVATION_RESERVE"
                if sample["transferFilesystemFreeBytes"] < required else None)
            sample["safetyBoundary"] = boundary
            if boundary:
                return boundary
        elif sample["batteryPercent"] <= 30 or sample["batteryTemperatureTenthsC"] >= 400:
            raise RuntimeError("Recording reached the battery/temperature safety boundary")
        if any(free < 25 * 1024**3 for free in sample["hostFreeBytes"].values()):
            raise RuntimeError("Recording reached the host storage safety boundary")
    return "DURATION_CAP" if endurance and seconds else None


def cadence_lines(logs):
    return [line for line in logs.splitlines()
            if re.search(r"\b(?:VIDEO|VIDEO_LAB)_CADENCE ", line)]


def require_finalized_cadence(lines):
    if len(lines) != 1:
        raise ValueError("Expected one terminal cadence report for this recording")
    fields = dict(re.findall(r"\b(\w+)=([^\s]+)", lines[0]))
    if fields.get("recorder_finalized") != "true":
        raise ValueError("Recorder did not finalize the recording")
    frames = fields.get("active_frames", "")
    if not frames.isdecimal() or int(frames) < 2:
        raise ValueError("Recorder has no usable active-frame cadence")


def raw_summary_lines(logs):
    return [line for line in logs.splitlines() if "mcraw summary: " in line]


def raw_failure_reported(logs):
    return bool(re.search(
        r"\bE\s+(?:RawVideoProcessor|RawApvEncoder|CaptureController)\s*:.*RAW.*(?:failed|unresolved)",
        logs, re.IGNORECASE))


def require_raw_summary(logs):
    lines = raw_summary_lines(logs)
    if len(lines) != 1:
        raise ValueError("Expected one terminal RAW writer summary")
    if raw_failure_reported(logs):
        raise ValueError("RAW capture or writer reported a failure")
    fields = dict(re.findall(r"\b(\w+)=([^\s]+)", lines[0]))
    for field, minimum in (("frames", 2), ("bytes", 1), ("audioWritten", 1)):
        if not fields.get(field, "").isdecimal() or int(fields[field]) < minimum:
            raise ValueError("RAW writer has no usable " + field)


def raw_writer_frames(logs):
    if raw_summary_lines(logs):
        raise RuntimeError("RAW recording ended before the requested Stop")
    if raw_failure_reported(logs):
        raise RuntimeError("RAW capture or writer reported a failure before Stop")
    return max((int(value) for value in re.findall(
        r"mcraw frame ts=\d+ .*?\bwriterFrames=(\d+)", logs)), default=0)


def apv_summary_lines(logs):
    return [line for line in logs.splitlines() if "RAW APV retired: " in line]


def apv_input_modes(logs):
    return set(re.findall(r"RAW APV timing: sourceTimestamp=\d+ input=([^\s]+)", logs))


def apv_gyro_completions(logs):
    return re.findall(r"GCSV written: (\d+) samples\s+\S+\s+(\S+/GYROFLOW\.gcsv)", logs)


def require_apv_gyro(logs, expected_path=None):
    completions = apv_gyro_completions(logs)
    if (re.search(r"\bE\s+Gyro\s*:.*(?:GCSV|Gyroflow)", logs)
            or len(completions) != 1 or int(completions[0][0]) <= 0):
        raise ValueError("APV gyro writer has no unique successful nonempty completion")
    samples, path = completions[0]
    if expected_path is not None:
        suffix = str(PurePosixPath(expected_path).relative_to("/sdcard"))
        if path not in ("/sdcard/" + suffix, "/storage/emulated/0/" + suffix):
            raise ValueError("APV gyro completion belongs to a different recording")
    return {"samples": int(samples), "writerPath": path}


def require_apv_summary(logs, expected_input):
    lines = apv_summary_lines(logs)
    if len(lines) != 1:
        raise ValueError("Expected one terminal APV writer summary")
    if raw_failure_reported(logs):
        raise ValueError("APV capture or writer reported a failure")
    if apv_input_modes(logs) != {expected_input}:
        raise ValueError("APV input mode differs from the requested ingress")
    fields = dict(re.findall(r"\b(\w+)=([^\s;]+)", lines[0]))
    for field, minimum in (("frames", 2), ("bytes", 1), ("cancelledAtRetirement", 0),
                           ("notReadyDrops", 0), ("queueFullDrops", 0), ("failedDrops", 0)):
        if not fields.get(field, "").isdecimal() or int(fields[field]) < minimum:
            raise ValueError("APV writer has invalid " + field)
    if int(fields["failedDrops"]) != 0 or fields.get("audio") != "FLAC-sidecar":
        raise ValueError("APV writer failed or did not retire its audio sidecar")
    return fields


def apv_writer_frames(logs, expected_input):
    if apv_summary_lines(logs) or raw_summary_lines(logs) or cadence_lines(logs):
        raise RuntimeError("APV recording ended or reported a different writer before Stop")
    if raw_failure_reported(logs):
        raise RuntimeError("APV capture or writer reported a failure before Stop")
    modes = apv_input_modes(logs)
    if modes and modes != {expected_input}:
        raise RuntimeError("APV input mode differs from the requested ingress")
    if not modes:
        return 0
    return max((int(value) for value in re.findall(
        r"RAW APV frame: sourceTimestamp=\d+ frames=(\d+)\b", logs)), default=0)


def require_apv_outputs(paths):
    paths = [PurePosixPath(path) for path in paths]
    names = {"RAW_APV.mp4", "RAW_MIC.flac", "RAW_AV_SYNC.json", "GYROFLOW.gcsv"}
    parents = {path.parent for path in paths}
    if (len(paths) != len(names) or {path.name for path in paths} != names
            or len(parents) != 1
            or any(".." in path.parts for path in paths)
            or next(iter(parents)).parent != PurePosixPath("/sdcard/DCIM/PhotonCamera/Raw")):
        raise ValueError("Expected one complete four-file APV recording directory; all sources retained")


def require_apv_clock(path, frames):
    clock = json.loads(path.read_text())
    if not isinstance(clock, dict):
        raise ValueError("APV clock sidecar is not a recording metadata object")
    audio = clock.get("audio", {})
    if (not isinstance(audio, dict)
            or clock.get("schema") != "photon-raw-av-clock-v1"
            or clock.get("videoFile") != "RAW_APV.mp4"
            or clock.get("audioFile") != "RAW_MIC.flac"
            or (clock.get("cameraTimestampSource") is not None
                and type(clock.get("cameraTimestampSource")) is not int)
            or type(clock.get("cameraClockComparableToBootTime")) is not bool
            or type(clock.get("encodedVideoFrames")) is not int
            or clock["encodedVideoFrames"] != frames
            or clock.get("firstEncodedVideoPtsUs") != 0
            or type(clock.get("firstEncodedCameraTimestampNs")) is not int
            or clock["firstEncodedCameraTimestampNs"] <= 0
            or type(clock.get("sharedBootTimeClockAvailable")) is not bool
            or clock.get("audioVideoSynchronizationQualified") is not False
            or audio.get("timebase") != "CLOCK_BOOTTIME"
            or type(audio.get("sampleRate")) is not int or audio["sampleRate"] <= 0
            or type(audio.get("channels")) is not int or not 1 <= audio["channels"] <= 8
            or type(audio.get("pcmFramesWritten")) is not int
            or audio["pcmFramesWritten"] <= 0
            or type(audio.get("clockPollingEnabled")) is not bool
            or audio["clockPollingEnabled"] is not True
            or type(audio.get("clockPolls")) is not int or audio["clockPolls"] < 0
            or type(audio.get("unavailableClockPolls")) is not int
            or audio["unavailableClockPolls"] < 0
            or audio["unavailableClockPolls"] > audio["clockPolls"]
            or type(audio.get("lastClockStatus")) is not int
            or audio.get("recordingFailed") is not False
            or type(audio.get("hardwareClockAnchorsAvailable")) is not bool
            or type(audio.get("fileSampleZeroMappingVerified")) is not bool):
        raise ValueError("APV clock sidecar does not match the retired video/audio recording")
    expected_shared = (clock["cameraClockComparableToBootTime"]
                       and audio["hardwareClockAnchorsAvailable"] and frames > 0)
    if clock["sharedBootTimeClockAvailable"] != expected_shared:
        raise ValueError("APV shared-clock claim differs from its component evidence")
    if audio["fileSampleZeroMappingVerified"] and (
            audio.get("fileSampleZeroFramePosition") != 0
            or type(audio.get("fileSampleZeroBootTimeNs")) is not int
            or audio["fileSampleZeroBootTimeNs"] <= 0):
        raise ValueError("APV verified sample-zero mapping lacks its exact boot-time anchor")
    if audio["hardwareClockAnchorsAvailable"]:
        integers = (
            "firstHardwareFramePosition", "firstHardwareBootTimeNs",
            "pcmFramesWrittenAtFirstObservation", "lastHardwareFramePosition",
            "lastHardwareBootTimeNs", "pcmFramesWrittenAtLastObservation",
        )
        if any(type(audio.get(field)) is not int for field in integers):
            raise ValueError("APV available hardware anchors lack exact observation fields")
        if (audio["firstHardwareFramePosition"] < 0
                or audio["lastHardwareFramePosition"] < audio["firstHardwareFramePosition"]
                or audio["firstHardwareBootTimeNs"] <= 0
                or audio["lastHardwareBootTimeNs"] < audio["firstHardwareBootTimeNs"]
                or audio["pcmFramesWrittenAtFirstObservation"] < 0
                or audio["pcmFramesWrittenAtLastObservation"]
                    < audio["pcmFramesWrittenAtFirstObservation"]
                or audio["pcmFramesWrittenAtLastObservation"] > audio["pcmFramesWritten"]):
            raise ValueError("APV hardware anchors are not monotonic within the retained PCM")
    return clock


def require_transfer_space(output, size):
    # Reserve both the inspection copy and the subsequent preserved data object.
    if shutil.disk_usage(output).free - 2 * size < 25 * 1024**3:
        raise ValueError("Recording transfer and preservation would cross the 25 GiB host floor")

def acknowledge_preview_warning(nodes, tap):
    warning = [row for row in nodes
               if row.get("resource-id") == PACKAGE + ":id/eight_k_preview_warning_hide"]
    if not warning:
        return False
    buttons = [row for row in nodes if row.get("resource-id") == "android:id/button1"]
    if len(warning) != 1 or len(buttons) != 1 or buttons[0].get("enabled") != "true":
        raise ValueError("Ambiguous8K preview warning; recording controls untouched")
    if warning[0].get("checked") != "false":
        raise ValueError("Preview warning suppression changed outside this recorder")
    tap(buttons[0])
    return True


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--adb", type=Path, required=True)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--ui-helper", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--expected-hud", required=True)
    parser.add_argument("--seconds", type=int, default=10)
    parser.add_argument("--sample-resources", action="store_true")
    parser.add_argument("--endurance-until-limit", action="store_true",
                        help="Observe an authorized MP4 run until a safety boundary or explicit duration cap")
    parser.add_argument("--container", choices=("mp4", "mcraw", "apv"), default="mp4")
    parser.add_argument("--apv-input", choices=("rgb10", "p210"))
    parser.add_argument("--retire-with-home", action="store_true",
                        help="Retire a RAW recording through app lifecycle/Home instead of shutter Stop")
    args = parser.parse_args()
    if (args.container == "apv") != (args.apv_input is not None):
        parser.error("--apv-input is required only with --container apv")
    if args.endurance_until_limit and (
            not args.sample_resources or args.container != "mp4" or not 60 < args.seconds <= 3600):
        parser.error("Endurance requires sampled MP4 and an explicit61-3600second cap")
    if args.retire_with_home and (args.container not in ("mcraw", "apv")
                                  or args.endurance_until_limit or args.sample_resources):
        parser.error("--retire-with-home requires an ordinary RAW/APV interval without resource sampling")
    if not args.endurance_until_limit and not 3 <= args.seconds <= 60:
        raise ValueError("Recording interval must be between 3 and 60 seconds")
    if args.sample_resources and (
            args.container != "mp4" or (args.seconds != 60 and not args.endurance_until_limit)):
        parser.error("Resource sampling requires an explicit sixty-second MP4 recording")
    args.output.mkdir(parents=True, exist_ok=False)
    ownership = OperatorRunOwnership.from_environment().install_cancellation_handlers()
    child_environment = ownership.export_environment(dict(os.environ))
    adb = [str(args.adb), "-s", args.serial]
    started = time.monotonic()
    report = {"canonicalPackage": PACKAGE, "requestedSeconds": args.seconds,
              "settingsChangedByRecorder": False, "container": args.container,
              "enduranceUntilLimit": args.endurance_until_limit,
              "result": "INCOMPLETE"}
    report["operatorOwnership"] = ownership.receipt()
    raw = args.container in ("mcraw", "apv")
    apv = args.container == "apv"
    report["retirementMethod"] = "HOME_LIFECYCLE" if args.retire_with_home else "SHUTTER_STOP"
    terminal_lines = apv_summary_lines if apv else raw_summary_lines if raw else cadence_lines
    summary_key = "apvSummary" if apv else "rawSummary" if raw else "cadence"
    if apv:
        report["expectedApvInput"] = args.apv_input
    progress_logs = {}

    def retain_progress(logs):
        for line in logs.decode(errors="replace").splitlines():
            if re.search(r"\b(?:RAW APV (?:timing|frame): |mcraw frame ts=)", line):
                progress_logs[line] = None

    def require_terminal(logs):
        if apv:
            require_apv_summary(logs, args.apv_input)
            require_apv_gyro(logs)
        elif raw:
            require_raw_summary(logs)
        else:
            require_finalized_cadence(cadence_lines(logs))

    def writer_frames(logs):
        return apv_writer_frames(logs, args.apv_input) if apv else raw_writer_frames(logs)

    def command(argv, timeout=30):
        if argv[:len(adb) + 1] == adb + ["shell"]:
            argv = adb + ["shell", shlex.join(argv[len(adb) + 1:])]
        return run_owned_subprocess(
            ownership, argv, operation="device or child command",
            timeout=timeout, check=True, stdout=subprocess.PIPE,
            stderr=None).stdout

    def device(*argv, timeout=30):
        return command(adb + list(argv), timeout=timeout).decode()

    def recording_logs():
        logs = command(adb + ["shell", "logcat", "-d", "--pid=" + pid,
                              "-T", since, "-v", "threadtime"], timeout=5)
        retain_progress(logs)
        return logs

    def require_owned_foreground():
        same_process = device("shell", "pidof", PACKAGE).strip() == pid
        activities = device("shell", "dumpsys", "activity", "activities")
        foreground = re.search(
            r"\btopResumedActivity=.*\s" + re.escape(PACKAGE) + r"/", activities)
        if not same_process or not foreground:
            raise RuntimeError("Cannot safely control recording: owned foreground app is unverified")

    def ui(label):
        ownership.require_active("UI observer child")
        # The supplied maintained observer must target this exact device.
        source = args.ui_helper.read_text()
        if f'"{args.serial}"' not in source:
            raise ValueError("UI observer is not bound to the selected device")
        timeout = 10 if raw and active else 30
        text = run_owned_subprocess(
            ownership, ["python3", "-B", str(args.ui_helper)],
            operation="UI observer child", timeout=timeout, check=True,
            env=child_environment, stdout=subprocess.PIPE).stdout.decode()
        (args.output / (label + ".txt")).write_text(text)
        return [ast.literal_eval(line) for line in text.splitlines() if line.startswith("{")]

    def shutter(nodes):
        matches = [row for row in nodes
                   if row.get("resource-id") == PACKAGE + ":id/shutter_button"]
        if len(matches) != 1 or matches[0]["enabled"] != "true":
            raise ValueError("No unique enabled canonical shutter")
        return matches[0]

    def tap(node):
        bounds = [int(value) for value in re.findall(r"\d+", node["bounds"])]
        if len(bounds) != 4:
            raise ValueError("Malformed shutter bounds")
        device("shell", "input", "tap", str((bounds[0] + bounds[2]) // 2),
               str((bounds[1] + bounds[3]) // 2))

    def videos():
        folder = "/sdcard/DCIM/PhotonCamera/Raw" if raw else "/sdcard/DCIM/Camera"
        if apv:
            return set(device("shell", "find", folder, "-maxdepth", "2",
                              "-type", "f").splitlines())
        return set(device("shell", "find", folder, "-maxdepth", "1",
                          "-type", "f", "-name", "*." + args.container).splitlines())

    def stopped(nodes):
        return shutter(nodes)["content-desc"] == "Record video"

    ownership.require_active("recording preflight")
    before = videos()
    since = device("shell", "date", "+%m-%d %H:%M:%S.000").strip()
    pid = device("shell", "pidof", PACKAGE).strip()
    if not pid.isdigit():
        raise ValueError("Canonical app must already be running")
    report["pid"] = int(pid)
    report["sinceDeviceTime"] = since
    active = False
    requested_start = False
    logs = b""
    report["newOutputs"] = []
    try:
        nodes = ui("before")
        hud = [row["text"] for row in nodes
               if row.get("resource-id") == PACKAGE + ":id/capture_configuration_hud"]
        if hud != [args.expected_hud] or not stopped(nodes):
            raise ValueError("Actual UI configuration/shutter differs from the requested case")
        report["hud"] = hud[0]
        audio = device("shell", "dumpsys", "media.audio_policy")
        if not re.search(r"^\s*Inputs \(0\):\s*$", audio, re.M):
            raise ValueError("Audio capture is already active")
        if args.endurance_until_limit:
            report["endurancePreflightSamples"] = []
            boundary = observe_recording_resources(
                device, args.output, pid, 0, report["endurancePreflightSamples"],
                endurance=True, prefix="preflight-resource")
            if boundary:
                raise ValueError("Endurance preflight safety boundary: " + boundary)
        active = True
        requested_start = True
        initial_shutter = shutter(nodes)
        tap(initial_shutter)
        if raw:
            # RAW updates prevent UiAutomator from reaching idle while recording.
            for _ in range(30 if apv else 10):
                logs = recording_logs()
                frames = writer_frames(logs.decode(errors="replace"))
                if frames:
                    break
                time.sleep(0.2)
            else:
                raise RuntimeError("RAW writer did not produce a frame before the observation deadline")
            report["rawStartWriterFrames"] = frames
            deadline = time.monotonic() + args.seconds
            last_frames = frames
            for _ in range((args.seconds + 1) // 2):
                time.sleep(min(2, max(0, deadline - time.monotonic())))
                logs = recording_logs()
                last_frames = writer_frames(logs.decode(errors="replace"))
                if time.monotonic() >= deadline:
                    break
            if last_frames <= frames:
                raise RuntimeError("RAW writer made no progress during the requested interval")
            require_owned_foreground()
            report["rawBeforeStopWriterFrames"] = last_frames
            report["activeObservation"] = "OWNED_PROCESS_WRITER_LOG_PROGRESS"
            if args.retire_with_home:
                device("shell", "input", "keyevent", "KEYCODE_HOME")
                report["homeRetirementRequested"] = True
                active = False
            else:
                tap(initial_shutter)
        else:
            nodes = ui("after-start")
            if acknowledge_preview_warning(nodes, tap):
                report["previewWarningAcknowledgedWithoutSuppression"] = True
                nodes = ui("after-warning")
            active = shutter(nodes)["content-desc"] == "Stop recording"
            report["uiRecordingObserved"] = active
            if not active:
                raise RuntimeError("Canonical app did not enter recording")
            startup = recording_logs()
            (args.output / "startup-logcat.txt").write_bytes(startup)
            report["startupCaptureLog"] = {
                "file": "startup-logcat.txt", "sha256": hashlib.sha256(startup).hexdigest()}
            if args.sample_resources:
                report["recordingResourceSamples"] = []
                remote_output = None
                if args.endurance_until_limit:
                    outputs = videos() - before
                    if len(outputs) != 1:
                        raise ValueError("Endurance requires one unique owned recording output")
                    remote_output = outputs.pop()
                boundary = observe_recording_resources(
                    device, args.output, pid, args.seconds, report["recordingResourceSamples"],
                    endurance=args.endurance_until_limit, remote_output=remote_output)
                if args.endurance_until_limit:
                    report["enduranceStopReason"] = boundary
                    report["enduranceReachedSafetyBoundary"] = boundary != "DURATION_CAP"
            else:
                time.sleep(args.seconds)
            nodes = ui("before-stop")
            active = shutter(nodes)["content-desc"] == "Stop recording"
            if not active:
                raise RuntimeError("Recording ended before the requested interval; shutter was not tapped again")
            tap(shutter(nodes))
        if not args.retire_with_home:
            nodes = ui("after-stop")
            active = not stopped(nodes)
            if active:
                raise RuntimeError("Canonical shutter has not returned to idle")
        for _ in range(10):
            audio = device("shell", "dumpsys", "media.audio_policy")
            logs = command(adb + ["shell", "logcat", "-d", "--pid=" + pid,
                                  "-T", since, "-v", "threadtime"]).decode(errors="replace")
            if (re.search(r"^\s*Inputs \(0\):\s*$", audio, re.M) and terminal_lines(logs)
                    and (not apv or apv_gyro_completions(logs))):
                break
            time.sleep(1)
        else:
            raise RuntimeError("No complete APV video/audio/gyro retirement evidence" if apv
                               else "No terminal recorder report and/or audio writer still active")
        if args.retire_with_home:
            for _ in range(30):
                camera = device("shell", "dumpsys", "media.camera")
                if "Active Camera Clients:\n[]" in camera:
                    report["cameraReleased"] = True
                    break
                time.sleep(.5)
            else:
                report["cameraReleased"] = False
                ownership.revoke("Home lifecycle left the owned camera active")
                report["restorationPending"] = True
                report["retirementUnverified"] = True
                raise OperatorOwnershipLost(
                    "Home lifecycle did not release the owned camera")
        report["audioReleased"] = True
        report[summary_key] = terminal_lines(logs)
        require_terminal(logs)
        report["result"] = "CAPTURE_RETIRED_REQUIRES_DECODE"
    except (KeyboardInterrupt, subprocess.TimeoutExpired, OperatorOwnershipLost) as error:
        ownership.revoke("record operator interrupted or revoked: " + type(error).__name__)
        report["operatorOwnership"] = ownership.receipt()
        raise
    finally:
        transfers_complete = False
        try:
            if ownership.active:
                if active:
                    report["retirementRequiresFurtherVerification"] = True
                    try:
                        nodes = ui("retirement-check")
                        if shutter(nodes)["content-desc"] == "Stop recording":
                            tap(shutter(nodes))
                            report["emergencyNormalStopRequested"] = True
                    except (KeyboardInterrupt, subprocess.TimeoutExpired, OperatorOwnershipLost):
                        raise
                    except (subprocess.CalledProcessError, OSError, ValueError,
                            SyntaxError) as error:
                        report["retirementObserverError"] = str(error)
                        require_owned_foreground()
                        device("shell", "input", "keyevent", "KEYCODE_HOME")
                        report["emergencyHomeRequested"] = True
                for _ in range(10 if requested_start else 1):
                    logs = command(adb + ["shell", "logcat", "-d", "--pid=" + pid,
                                          "-T", since, "-v", "threadtime"])
                    if not requested_start:
                        break
                    audio = device("shell", "dumpsys", "media.audio_policy")
                    report["audioReleased"] = bool(
                        re.search(r"^\s*Inputs \(0\):\s*$", audio, re.M))
                    lines = terminal_lines(logs.decode(errors="replace"))
                    report[summary_key] = lines
                    report["terminalCadenceObserved"] = len(lines) == 1
                    if apv:
                        report["gyroRetirementObserved"] = len(apv_gyro_completions(
                            logs.decode(errors="replace"))) == 1
                    report["retirementRequiresFurtherVerification"] = not (
                        report["audioReleased"] and report["terminalCadenceObserved"]
                        and (not apv or report["gyroRetirementObserved"]))
                    if not report["retirementRequiresFurtherVerification"]:
                        break
                    time.sleep(1)
                if report.get("emergencyHomeRequested"):
                    camera = device("shell", "dumpsys", "media.camera")
                    report["cameraReleased"] = "Active Camera Clients:\n[]" in camera
                    if not report["cameraReleased"]:
                        report["retirementRequiresFurtherVerification"] = True
                pending_retirement = report.get(
                    "retirementRequiresFurtherVerification", False)
                if pending_retirement:
                    ownership.revoke(
                        "recording writer retirement remains unverified")
                    report["restorationPending"] = True
                    report["retirementUnverified"] = True
                    if report["result"] == "CAPTURE_RETIRED_REQUIRES_DECODE":
                        raise RuntimeError(
                            "Terminal cadence/audio/gyro retirement evidence became unavailable")
                else:
                    for remote in sorted(videos() - before):
                        report["newOutputs"].append({
                            "devicePath": remote,
                            "localPath": str(args.output / Path(remote).name),
                            "transferred": False})
                    if report["result"] == "CAPTURE_RETIRED_REQUIRES_DECODE":
                        require_terminal(logs.decode(errors="replace"))
                    if raw and requested_start:
                        require_terminal(logs.decode(errors="replace"))
                    if apv and requested_start:
                        require_apv_outputs(
                            [entry["devicePath"] for entry in report["newOutputs"]])
                        gyro = next(
                            entry for entry in report["newOutputs"]
                            if Path(entry["devicePath"]).name == "GYROFLOW.gcsv")
                        report["apvGyroCompletion"] = require_apv_gyro(
                            logs.decode(errors="replace"), gyro["devicePath"])
                        total_size = sum(
                            int(device("shell", "stat", "-c", "%s",
                                       entry["devicePath"]).strip())
                            for entry in report["newOutputs"])
                        require_transfer_space(args.output, total_size)
                    for entry in report["newOutputs"]:
                        remote, local = entry["devicePath"], Path(entry["localPath"])
                        size = int(device("shell", "stat", "-c", "%s", remote).strip())
                        entry["bytes"] = size
                        require_transfer_space(args.output, size)
                        run_owned_subprocess(
                            ownership, adb + ["pull", remote, str(local)],
                            operation="recording output transfer",
                            timeout=3600 if args.endurance_until_limit else 90,
                            check=True)
                        remote_hash = device(
                            "shell", "sha256sum", remote,
                            timeout=1800 if args.endurance_until_limit else 30).split()[0]
                        with local.open("rb") as stream:
                            local_hash = hashlib.file_digest(
                                stream, "sha256").hexdigest()
                        if remote_hash != local_hash:
                            raise ValueError("Recording transfer hash mismatch")
                        entry.update(
                            sha256=local_hash, bytes=local.stat().st_size,
                            transferred=True)
                    if args.container == "mcraw" and len(report["newOutputs"]) != 1:
                        raise ValueError(
                            "Expected one new RAW container; all outputs retained")
                    if apv and requested_start:
                        fields = require_apv_summary(
                            logs.decode(errors="replace"), args.apv_input)
                        report["apvClockMetadata"] = require_apv_clock(
                            args.output / "RAW_AV_SYNC.json", int(fields["frames"]))
                transfers_complete = not pending_retirement
        except (KeyboardInterrupt, subprocess.TimeoutExpired, OperatorOwnershipLost) as error:
            ownership.revoke(
                "record finalization interrupted or revoked: "
                + type(error).__name__)
            report["restorationPending"] = True
            if report.get("retirementRequiresFurtherVerification", active):
                report["retirementUnverified"] = True
            raise
        except (RuntimeError, subprocess.CalledProcessError, OSError, ValueError,
                SyntaxError, AssertionError) as error:
            if report.get("retirementRequiresFurtherVerification", active):
                ownership.revoke(
                    "recording writer retirement became ambiguous: "
                    + str(error))
                report["restorationPending"] = True
                report["retirementUnverified"] = True
            raise
        finally:
            report["operatorOwnership"] = ownership.receipt()
            if not transfers_complete:
                report["result"] = "INCOMPLETE"
            if not ownership.active:
                report["restorationPending"] = True
                if requested_start and (
                        report.get(
                            "retirementRequiresFurtherVerification", active)):
                    report["retirementUnverified"] = True
            if raw:
                # Archived progress must never substitute for fresh retirement evidence.
                retain_progress(logs if isinstance(logs, bytes) else logs.encode())
                progress = "".join(line + "\n" for line in progress_logs).encode()
                (args.output / "progress-logcat.txt").write_bytes(progress)
                report["rawProgressLog"] = {
                    "file": "progress-logcat.txt", "lines": len(progress_logs),
                    "sha256": hashlib.sha256(progress).hexdigest()}
            (args.output / "logcat.txt").write_bytes(
                logs if isinstance(logs, bytes) else logs.encode())
            report["elapsedSeconds"] = time.monotonic() - started
            write_json(args.output / "capture.json", report)
            print(json.dumps(report, indent=2))


if __name__ == "__main__":
    main()
