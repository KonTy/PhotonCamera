from pathlib import Path
from operator_paths import (
    OperatorOwnershipLost,
    OperatorRunOwnership,
    evidence_root,
    run_owned_subprocess,
)

SOURCE_DIRECTORY = Path(__file__).resolve().parent
import argparse
import ast
import itertools
import json
import os
from pathlib import Path
import re
import shlex
import subprocess
import sys
import time
from types import SimpleNamespace

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from report_io import write_json


parser = argparse.ArgumentParser()
parser.add_argument("--output", type=Path, required=True)
parser.add_argument("--baseline", type=Path)
parser.add_argument("--version", type=int, default=27266)
parser.add_argument("--sustained-8k", action="store_true")
parser.add_argument("--sample-resources", action="store_true")
parser.add_argument("--continuous-endurance-seconds", type=int)
parser.add_argument("--verified-8k-bitrate-mbps", type=int, choices=(15, 30, 50, 100, 150, 200))
parser.add_argument("--lab-record-only-hdr", action="store_true")
parser.add_argument("--verified-record-only-hdr", action="store_true")
parser.add_argument("--preview-warning-ui-only", action="store_true")
parser.add_argument("--stabilization-off", action="store_true")
parser.add_argument("--slow-motion-recorder-only", action="store_true")
parser.add_argument("--slow-motion-regular-session", action="store_true")
parser.add_argument("--color-cell", nargs=2, action="append", metavar=("LENS", "COLOR"))
parser.add_argument("--slow-motion-lens", action="append",
                    choices=("1x", "0.6x", "3x", "9.8x"))
route = parser.add_mutually_exclusive_group()
route.add_argument("--endurance", action="store_true")
route.add_argument("--lab-8k-fps", type=int, choices=(30, 50, 60))
route.add_argument("--lab-fps", type=int, choices=(25, 50, 60, 240, 560))
route.add_argument("--slow-motion-resolution", choices=("1280x720", "1920x1080"))
route.add_argument("--verified-8k60", action="store_true")
route.add_argument("--verified-8k-sdr8-fps", type=int, choices=(30, 50))
route.add_argument("--verified-8k30-colors", action="store_true")
route.add_argument("--verified-8k50-hdr", action="store_true")
route.add_argument("--verified-8k-main10-fps", type=int, choices=(50, 60))
route.add_argument("--verified-color-fps", type=int, choices=(25, 50))
parser.add_argument("--verified-color-resolution",
                    choices=("1280x720", "1920x1080", "3840x2160"))
parser.add_argument("--lab-resolution", choices=("1280x720", "1920x1080", "3840x2160"))
parser.add_argument("--lab-bitrate-mbps", type=int, choices=(50, 100, 200))
parser.add_argument("--colors", nargs="+", choices=("sdr8", "sdr10", "hlg10", "hdr10"),
                    default=("sdr10", "hlg10", "hdr10"))
args = parser.parse_args()
if args.preview_warning_ui_only and (
        not args.verified_record_only_hdr or not args.verified_8k30_colors
        or args.version < 27281 or args.colors != ["hlg10"]
        or args.color_cell != [["1x", "hlg10"]] or args.sustained_8k):
    parser.error("Warning-only UI qualification requires one explicit main8K30 HLG Fn cell with reset support")
lab_trial = args.lab_8k_fps is not None or args.lab_fps is not None
if (args.verified_color_resolution is not None) != (args.verified_color_fps is not None):
    parser.error("Normal Fn color checks require explicit lower rate and resolution")
if args.verified_color_fps is not None and any(color == "sdr8" for color in args.colors):
    parser.error("Normal Fn color qualification requires explicit Main10 SDR/HLG/PQ")
if args.stabilization_off and not args.slow_motion_resolution:
    parser.error("Stabilization-off controls require an explicit slow-motion trial")
if args.slow_motion_recorder_only and not args.slow_motion_resolution:
    parser.error("Encoder-only controls require an explicit slow-motion trial")
if args.slow_motion_regular_session and (
        not args.slow_motion_resolution or not args.slow_motion_recorder_only):
    parser.error("Regular slow motion requires an explicit encoder-only slow-motion trial")
if args.slow_motion_lens and (not args.slow_motion_resolution
        or len(set(args.slow_motion_lens)) != len(args.slow_motion_lens)):
    parser.error("Slow-motion lens subsets require unique explicit rear slow-motion cases")
selected_cells = {tuple(cell) for cell in (args.color_cell or [])}
if args.color_cell and (
        not (args.lab_fps in (25, 50) or args.lab_8k_fps is not None
             or args.verified_8k30_colors or args.verified_8k50_hdr
             or args.verified_8k_sdr8_fps is not None
             or args.verified_8k_main10_fps is not None)
        or args.lab_bitrate_mbps not in (None, 50)
        or len(selected_cells) != len(args.color_cell)
        or any(lens not in ("1x", "0.6x", "3x", "9.8x") or color not in args.colors
               for lens, color in selected_cells)):
    parser.error("Color-cell subsets require unique explicit rear25/50fps or8K cells at50Mbit/s")
if args.slow_motion_resolution and args.colors != ["sdr8"]:
    parser.error("Silent AVC slow-motion trials require explicit SDR8")
if (args.lab_resolution is not None) != (args.lab_fps is not None):
    parser.error("General Lab rates require an explicit bounded Lab resolution")
if args.lab_bitrate_mbps is not None and args.lab_fps is None:
    parser.error("General Lab bitrate override requires explicit Lab rate/resolution")
if args.lab_fps == 60 and args.lab_resolution != "3840x2160":
    parser.error("General60fps Lab trials are bounded to4K")
if args.lab_fps in (240, 560) and args.colors != ["sdr8"]:
    parser.error("Forced240/560fps trials require explicit SDR8 at the bounded resolution")
if args.verified_8k60 and args.colors != ["sdr8"]:
    parser.error("Measured8K60 Fn admission is qualified only for SDR8")
if args.verified_8k_sdr8_fps is not None and args.colors != ["sdr8"]:
    parser.error("Measured8K30/50 SDR8 Fn checks require explicit SDR8")
if args.verified_8k_main10_fps is not None and args.colors != ["sdr10"]:
    parser.error("Measured higher-rate8K Main10 Fn checks require explicit SDR10")
if args.verified_8k50_hdr and (args.version < 27282 or not args.verified_record_only_hdr
        or any(color not in ("hlg10", "hdr10") for color in args.colors)
        or any(lens not in ("0.6x", "9.8x") for lens, _ in selected_cells)):
    parser.error("Measured8K50 HDR Fn checks require27282 and exact ultra/periscope recorder-only HDR50M cells")
if args.verified_record_only_hdr and (not (args.verified_8k30_colors or args.verified_8k50_hdr)
        or any(color not in ("hlg10", "hdr10") for color in args.colors)):
    parser.error("Verified recorder-only HDR requires explicit measured8K30 HDR Fn cases")
if args.verified_8k30_colors and (any(color == "sdr8" for color in args.colors)
        or (not args.verified_record_only_hdr and any(
            color in ("hlg10", "hdr10") for color in args.colors))):
    parser.error("Measured8K30 color Fn checks require SDR10 or explicit recorder-only HDR")
if args.lab_record_only_hdr and (not lab_trial
        or any(color not in ("hlg10", "hdr10") for color in args.colors)):
    parser.error("Recorder-only color trials require explicit HLG10/HDR10 Lab cases")
eight_k = (args.lab_8k_fps is not None or args.verified_8k60 or args.verified_8k30_colors
           or args.verified_8k_sdr8_fps is not None
           or args.verified_8k50_hdr
           or args.verified_8k_main10_fps is not None)
if args.sustained_8k and not eight_k:
    parser.error("Sustained8K checks require an explicit existing8K route")
if args.sample_resources and not args.sustained_8k:
    parser.error("Resource sampling requires sustained8K")
if args.verified_8k_bitrate_mbps is not None and (
        not eight_k or lab_trial or args.verified_8k50_hdr
        or args.preview_warning_ui_only):
    parser.error("Bitrate endpoints require a normal Fn8K route other than exact HDR50 or warning-only checks")
if args.continuous_endurance_seconds is not None and (
        not 60 < args.continuous_endurance_seconds <= 3600 or args.version < 27286
        or not args.sustained_8k or not args.sample_resources
        or args.verified_8k_main10_fps != 60 or args.verified_8k_bitrate_mbps != 200
        or args.colors != ["sdr10"] or len(selected_cells) != 1
        or not selected_cells.issubset({("1x", "sdr10"), ("0.6x", "sdr10"), ("9.8x", "sdr10")})):
    parser.error("Continuous endurance requires one previously demonstrated27286 normal-Fn SDR10 8K60/200M cell, resource sampling and a61-3600second cap")
args.output.mkdir(exist_ok=False)
ownership = OperatorRunOwnership.from_environment().install_cancellation_handlers()
out = evidence_root()
adb = ["/home/blin/Android/Sdk/platform-tools/adb", "-s", "3B164H00N0900000"]
package = "com.particlesdevs.photoncamera"
fingerprint = "OPPO/CPH2841IN/OP627CL1:16/BP2A.250605.015/B.R4T2.29f5fc9-54e8c2-574b37:user/release-keys"
env = ownership.export_environment(
    dict(os.environ, PATH="/home/blin/Android/Sdk/platform-tools:" + os.environ["PATH"]))
baseline_path = args.baseline or out / "camera-basics-27266-apv-preservation.json"
baseline = json.loads(baseline_path.read_text())
assert baseline["version"] == args.version and baseline["dataRecords"] > 0
assert baseline["independentReadback"] and baseline["previousMediaUnchanged"]
assert baseline["homeCameraAudioIdle"]
baseline_manifest = json.loads(Path(baseline["manifest"]).read_text())
assert baseline_manifest["readback_and_device_bookends_verified"]
assert baseline_manifest["device"] == adb[2] and baseline_manifest["package"] == package
assert len(baseline_manifest["records"]) == baseline["dataRecords"]
bitrates = ((15,) if args.slow_motion_resolution else
            (args.lab_bitrate_mbps or 50,) if args.lab_fps is not None else
            (50,) if args.verified_color_fps is not None else
            (args.verified_8k_bitrate_mbps or 50,) if eight_k else
            (50,) if args.endurance else (50, 200))
lenses = (tuple(args.slow_motion_lens) if args.slow_motion_lens else
          ("0.6x", "9.8x") if args.verified_8k50_hdr else
          ("1x", "0.6x", "9.8x") if args.verified_8k60 else
          ("0.6x", "3x", "9.8x") if args.endurance else ("1x", "0.6x", "3x", "9.8x"))
seconds = args.continuous_endurance_seconds or (60 if args.endurance or args.sustained_8k else 3)
cases = [
    dict(lens=lens, color=color, requestedBitrateMbps=bitrate,
         resolution=args.slow_motion_resolution or args.lab_resolution or args.verified_color_resolution or ("7680x4320" if eight_k else "3840x2160"),
         requestedFps=240 if args.slow_motion_resolution else args.lab_fps or args.lab_8k_fps or args.verified_8k_main10_fps or args.verified_8k_sdr8_fps or args.verified_color_fps or (
             50 if args.verified_8k50_hdr else
             30 if args.verified_8k30_colors else 60), status="PENDING")
    for color, bitrate, lens in itertools.product(
        args.colors, bitrates, lenses)
    if not selected_cells or (lens, color) in selected_cells
]
report = dict(version=args.version, baseline=baseline["manifest"], cases=cases,
              scope=("NORMAL_FN_NONMAIN_4K60_MAIN10_SDR_HLG_PQ_ENDURANCE"
                     if args.endurance
                     else "NORMAL_FN_4K60_MAIN10_SDR_HLG_PQ_BITRATE_ENDPOINTS"),
              secondsRequestedPerCase=seconds,
              result="INCOMPLETE")
report["sustainedEightK"] = args.sustained_8k
report["continuousEnduranceSecondsCap"] = args.continuous_endurance_seconds
report["previewWarningUiOnly"] = args.preview_warning_ui_only
report["frameLossPolicyQualified"] = False
report["explicitSubset"] = sorted(selected_cells)
report["operatorOwnership"] = ownership.receipt()
if args.slow_motion_resolution:
    report["scope"] = ("EXPLICIT_REAR_AVC_REGULAR240_SILENT30_PLAYBACK_TRIAL_NO_FN_PROMOTION"
                       if args.slow_motion_regular_session else
                       "EXPLICIT_REAR_AVC_CHS240_SILENT30_PLAYBACK_TRIAL_NO_FN_PROMOTION")
    report["requestedPlaybackFps"] = 30
    report["physicalSensorRateQualified"] = False
    report["encoderOnly"] = args.slow_motion_recorder_only
    report["regularSlowMotion"] = args.slow_motion_regular_session
elif lab_trial:
    report["scope"] = ("EXPLICIT_REGULAR_SESSION_8K_COLOR_RATE_LAB_TRIAL_NO_FN_PROMOTION"
                       if args.lab_8k_fps is not None else
                       "EXPLICIT_REGULAR_SESSION_COLOR_RATE_LAB_TRIAL_NO_FN_PROMOTION")
    report["recorderOnlyHdr"] = args.lab_record_only_hdr
    if args.lab_fps in (240, 560):
        report["unadvertisedRateProbe"] = True
        report["slowMotionRequiresSensorAndPlaybackEvidence"] = True
elif args.verified_8k60:
    report["scope"] = "NORMAL_FN_MEASURED_8K60_SDR8_MAIN_ULTRAWIDE_PERISCOPE"
elif args.verified_8k_sdr8_fps is not None:
    report["scope"] = "NORMAL_FN_MEASURED_REAR_8K30_OR_50_SDR8"
elif args.verified_8k50_hdr:
    report["scope"] = "NORMAL_FN_MEASURED_ULTRA_PERISCOPE_8K50_RECORDER_ONLY_HDR"
    report["recorderOnlyHdr"] = True
elif args.verified_8k30_colors:
    report["scope"] = "NORMAL_FN_MEASURED_REAR_8K30_MAIN10_SDR_OR_EXPLICIT_RECORDER_ONLY_HDR"
    report["recorderOnlyHdr"] = args.verified_record_only_hdr
elif args.verified_8k_main10_fps is not None:
    report["scope"] = "NORMAL_FN_MEASURED_REAR_8K_MAIN10_SDR_HIGHER_RATES"
elif args.verified_color_fps is not None:
    report["scope"] = "NORMAL_FN_MEASURED_REAR_LOWER_RATE_MAIN10_SDR_HLG_PQ"


def save():
    write_json(args.output / "batch.json", report)

def warning_restoration_options(report):
    options = ["--restore-only"]
    if not report.get("previewWarningUiOnly"):
        return options
    assert len(report["cases"]) == 1
    matrix = report["cases"][0].get("matrix")
    if matrix is None:
        return options
    path = Path(matrix)
    if not path.exists():
        return options
    original = json.loads(path.read_text()).get("previewWarningSuppressionBefore")
    if original is not None:
        assert type(original) is bool, "Original warning suppression was not a boolean"
        options += ["--restore-preview-warning-hidden", "true" if original else "false"]
    return options

def device(*argv):
    return run_owned_subprocess(
        ownership, adb + ["shell", shlex.join(argv)],
        operation="batch device command", timeout=40, check=True,
        text=True, stdout=subprocess.PIPE).stdout


def idle():
    camera = device("dumpsys", "media.camera")
    audio = device("dumpsys", "media.audio_policy")
    return ("Active Camera Clients:\n[]" in camera
            and re.search(r"^\s*Inputs \(0\):\s*$", audio, re.M))


def home():
    if not ownership.active:
        report["homeRetirementPending"] = True
        ownership.require_active("owned camera Home retirement")
    device("input", "keyevent", "KEYCODE_HOME")
    for _ in range(60):
        if idle():
            return
        time.sleep(.5)
    ownership.revoke("owned camera or audio failed bounded Home retirement")
    report["homeRetirementPending"] = True
    raise OperatorOwnershipLost(
        "Owned camera/audio failed bounded Home retirement")


def guard():
    assert device("getprop", "ro.serialno").strip() == adb[2]
    assert device("getprop", "ro.build.fingerprint").strip() == fingerprint
    assert "versionCode=" + str(args.version) + " " in device("dumpsys", "package", package)
    assert idle(), "A camera/audio client is already active"
    battery = device("dumpsys", "battery")
    assert int(re.search(r"^\s*level:\s*(\d+)", battery, re.M)[1]) >= 30
    assert int(re.search(r"^\s*temperature:\s*(\d+)", battery, re.M)[1]) < 400
    for path in ("/", "/mnt/code"):
        floor = (27 if args.endurance and path == "/" else 25) * 1024**3
        assert os.statvfs(path).f_bavail * os.statvfs(path).f_frsize >= floor


def matrix(path, options):
    command = ["python3", "-B", str(SOURCE_DIRECTORY / "run-camera-basics-sdr-matrix.py"),
               "--version", str(args.version), "--output", str(path)] + options
    with path.with_suffix(".log").open("xb") as log:
        deadline = (args.continuous_endurance_seconds + 5500 + 3 * 86400 + 900
                    if "--endurance-until-limit" in options
                    else 2400 if "7680x4320" in options else 1500)
        completed = run_owned_subprocess(
            ownership, command, operation="nested matrix",
            timeout=deadline, env=env, stdout=log,
            stderr=subprocess.STDOUT)
        return completed.returncode


def stabilization(eis=None, ois=None):
    folder = args.output / "stabilization-ui"
    folder.mkdir(exist_ok=True)
    names = {"ui", "tap", "unique", "scroll_rows", "settings_label", "set_settings_switch",
             "ensure_camera_ui", "close", "choose", "scroll_fps_choices", "Unsupported",
             "eis_state"}
    source = SOURCE_DIRECTORY / "run-camera-basics-sdr-matrix.py"
    definitions = [node for node in ast.parse(source.read_text()).body
                   if isinstance(node, (ast.FunctionDef, ast.ClassDef)) and node.name in names]
    namespace = dict(ast=ast, re=re, subprocess=subprocess, OUT=SOURCE_DIRECTORY,
                     ENV=env, PACKAGE=package, ownership=ownership,
                     run_owned_subprocess=run_owned_subprocess,
                     args=SimpleNamespace(output=folder), device=device,
                     ui_sequence=len(list(folder.glob("ui-*.txt"))))
    exec(compile(ast.Module(body=definitions, type_ignores=[]), str(source), "exec"), namespace)
    namespace["ensure_camera_ui"]()
    namespace["close"]()
    before_eis = namespace["eis_state"](eis)
    namespace["close"]()
    namespace["tap"](namespace["unique"](
        namespace["ui"](), "resource-id", package + ":id/settings_button"))
    before_ois = namespace["set_settings_switch"]("Optical stabilization (OIS)", ois)
    namespace["ensure_camera_ui"]()
    return {"eis": before_eis, "ois": before_ois}


save()
guard()
try:
    if args.stabilization_off:
        device("input", "keyevent", "KEYCODE_WAKEUP")
        print(device("am", "start", "-W", "-n", package + "/.ui.SplashActivity"), flush=True)
        report["stabilizationBefore"] = stabilization()
        save()
        stabilization(eis=False, ois=False)
        report["stabilizationOffReadback"] = stabilization() == {"eis": False, "ois": False}
        assert report["stabilizationOffReadback"], "Stabilization-off readback failed"
        save()
        home()
    for index, case in enumerate(cases, 1):
        guard()
        case["status"] = "RUNNING"
        save()
        name = "%02d-%s-%s-%dM" % (
            index, case["lens"].replace(".", "_"), case["color"],
            case["requestedBitrateMbps"])
        target = args.output / name
        case["matrix"] = str(target / "matrix.json")
        try:
            device("input", "keyevent", "KEYCODE_WAKEUP")
            print(device("am", "start", "-W", "-n", package + "/.ui.SplashActivity"),
                  flush=True)
            route = (["--slow-motion-trial", "--format", "avc"] + (
                         ["--slow-motion-stabilization-off"] if args.stabilization_off else []) + (
                         ["--slow-motion-recorder-only"] if args.slow_motion_recorder_only else []) + (
                         ["--slow-motion-regular-session"] if args.slow_motion_regular_session else [])
                     if args.slow_motion_resolution else
                     ["--lab-preset-trial", "--lab-color", case["color"],
                      "--continue-fps-mismatches"] + (
                          ["--lab-record-only-hdr"] if args.lab_record_only_hdr else [])
                     if lab_trial else
                     ["--verified-fn"] + (
                         ["--verified-record-only-hdr"] if args.verified_record_only_hdr else []
                     ) + (
                         ["--preview-warning-ui-only"] if args.preview_warning_ui_only else []
                     ) + ([] if case["color"] == "sdr8" else
                                         ["--color-matrix", "--color", case["color"]]))
            code = matrix(target, route + [
                "--case", case["lens"], case["resolution"], str(case["requestedFps"]),
                "--bitrate-mbps", str(case["requestedBitrateMbps"]), "--seconds", str(seconds)]
                + (["--sample-resources"] if args.sample_resources else [])
                + (["--endurance-until-limit"] if args.continuous_endurance_seconds is not None else []))
            case["exit"] = code
            if (target / "matrix.json").exists():
                actual = json.loads((target / "matrix.json").read_text())["cases"]
                case["outcomes"] = [entry["result"] for entry in actual]
                if args.continuous_endurance_seconds is not None and len(actual) == 1:
                    case["enduranceStopReason"] = actual[0].get("capture", {}).get("enduranceStopReason")
                    case["enduranceReachedSafetyBoundary"] = actual[0].get("capture", {}).get(
                        "enduranceReachedSafetyBoundary")
                case["status"] = (
                    "UI_WARNING_POLICY_PASS_NO_CAPTURE"
                    if args.preview_warning_ui_only and code == 0 and len(actual) == 1
                    and actual[0]["result"] == "PREVIEW_WARNING_UI_PASS_NO_CAPTURE"
                    else
                    "CAPTURE_DECODE_REQUEST_PASS"
                    if code == 0 and len(actual) == 1
                    and actual[0]["result"] == "DECODE_REQUEST_CADENCE_PASS"
                    else "RETAINED_FAILURE_OR_UNCAPTURED")
                if args.slow_motion_resolution:
                    if args.slow_motion_recorder_only and (
                            len(actual) != 1 or not actual[0].get("configurationEncoderOnly")):
                        raise RuntimeError("Actual one-owned-encoder configuration not proven")
                    if args.slow_motion_regular_session and (
                            len(actual) != 1 or not actual[0].get("configurationRegularSlowMotion")):
                        raise RuntimeError("Actual regular-session slow-motion configuration not proven")
                    if (len(actual) != 1 or "captureExit" not in actual[0]
                            or len(actual[0].get("capture", {}).get("cadence", [])) != 1):
                        raise RuntimeError("Slow-motion operator did not reach actual capture; fix before retrying")
                    if args.stabilization_off and (
                            not actual[0].get("configurationStabilizationOff")
                            or not json.loads((target / "matrix.json").read_text()).get(
                                "originalStabilizationRestored")):
                        raise RuntimeError("Per-lens EIS/OIS-off initialization/restoration not proven")
                    if actual[0]["result"] == "SLOW_MOTION_PLAYBACK_DECODED_CAPTURE_RATE_UNVERIFIED":
                        case["status"] = "RETAINED_SLOW_MOTION_SENSOR_QUALIFICATION_REQUIRED"
                if args.endurance and case["status"] == "CAPTURE_DECODE_REQUEST_PASS":
                    analysis = json.loads(Path(actual[0]["analysisReport"]).read_text())
                    video_span = analysis["decoded_timing"]["first_to_last_span_seconds"]
                    terminal = actual[0]["capture"]["cadence"]
                    spans = re.findall(r"\bsensor_span_ns=(\d+)", "\n".join(terminal))
                    case["encodedSpanSeconds"] = video_span
                    case["ownedSensorSpansNs"] = [int(value) for value in spans]
                    if video_span < 60 or len(spans) != 1 or int(spans[0]) < 60_000_000_000:
                        case["status"] = "RETAINED_ENDURANCE_SPAN_FAILURE"
            else:
                case["status"] = "RETAINED_SETUP_FAILURE"
                if args.slow_motion_resolution:
                    raise RuntimeError("Slow-motion matrix receipt missing; not a hardware failure")
        except subprocess.TimeoutExpired as error:
            ownership.revoke("nested matrix timeout: " + str(error))
            case.update(status="RETAINED_OPERATOR_FAILURE",
                        failureType=type(error).__name__, failure=str(error))
            raise
        except (json.JSONDecodeError, KeyError) as error:
            case.update(status="RETAINED_OPERATOR_FAILURE",
                        failureType=type(error).__name__, failure=str(error))
        finally:
            if ownership.active:
                home()
            save()
        print(json.dumps(case), flush=True)
    report["result"] = "ALL_ENDPOINTS_ATTEMPTED_WITH_ORIGINAL_OUTCOMES_RETAINED"
except (KeyboardInterrupt, subprocess.TimeoutExpired, OperatorOwnershipLost) as error:
    ownership.revoke("batch operator interrupted or revoked: " + type(error).__name__)
    report["operatorOwnership"] = ownership.receipt()
    raise
finally:
    try:
        if ownership.active:
            try:
                home()
                device("input", "keyevent", "KEYCODE_WAKEUP")
                print(device("am", "start", "-W", "-n", package + "/.ui.SplashActivity"),
                      flush=True)
                report["restoreExit"] = matrix(
                    args.output / "restore", warning_restoration_options(report))
                assert report["restoreExit"] == 0, "Normal all-rear settings restoration failed"
                report["normalSettingsRestored"] = True
            finally:
                try:
                    if ownership.active and "stabilizationBefore" in report:
                        home()
                        device("input", "keyevent", "KEYCODE_WAKEUP")
                        print(device("am", "start", "-W", "-n", package + "/.ui.SplashActivity"),
                              flush=True)
                        stabilization(**report["stabilizationBefore"])
                        report["originalStabilizationRestored"] = (
                            stabilization() == report["stabilizationBefore"])
                        assert report["originalStabilizationRestored"], \
                            "Original stabilization readback failed"
                finally:
                    if ownership.active:
                        home()
                        report["homeCameraAudioIdle"] = True
                    else:
                        report["restorationPending"] = True
        else:
            report["restorationPending"] = True
    except (KeyboardInterrupt, subprocess.TimeoutExpired, OperatorOwnershipLost) as error:
        ownership.revoke(
            "batch finalization interrupted or revoked: "
            + type(error).__name__)
        report["restorationPending"] = True
        raise
    finally:
        if not ownership.active:
            report["restorationPending"] = True
        report["operatorOwnership"] = ownership.receipt()
        save()
