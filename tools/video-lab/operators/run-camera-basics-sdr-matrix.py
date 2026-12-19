from pathlib import Path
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

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from report_io import write_json
from record import acknowledge_preview_warning

parser = argparse.ArgumentParser()
parser.add_argument("--output", type=Path, required=True)
parser.add_argument("--prepare-only", action="store_true")
parser.add_argument("--color-matrix", action="store_true")
parser.add_argument("--restore-only", action="store_true")
parser.add_argument("--raw-prepare-only", action="store_true")
parser.add_argument("--version", type=int, default=27250)
parser.add_argument("--seconds", type=int, default=3)
parser.add_argument("--sample-resources", action="store_true")
parser.add_argument("--endurance-until-limit", action="store_true")
parser.add_argument("--case", nargs=3, action="append", metavar=("LENS", "RESOLUTION", "FPS"))
parser.add_argument("--format", choices=("hevc", "avc"), default="hevc")
parser.add_argument("--color", choices=("sdr10", "hlg10", "hdr10"))
parser.add_argument("--recorder-only-current", action="store_true")
parser.add_argument("--lab-preset-trial", action="store_true")
parser.add_argument("--slow-motion-trial", action="store_true")
parser.add_argument("--slow-motion-stabilization-off", action="store_true")
parser.add_argument("--slow-motion-recorder-only", action="store_true")
parser.add_argument("--slow-motion-regular-session", action="store_true")
parser.add_argument("--lab-record-only-hdr", action="store_true")
parser.add_argument("--verified-fn", action="store_true")
parser.add_argument("--verified-record-only-hdr", action="store_true")
parser.add_argument("--preview-warning-ui-only", action="store_true")
parser.add_argument("--restore-preview-warning-hidden", choices=("true", "false"))
parser.add_argument("--lab-color", choices=("sdr8", "sdr10", "hlg10", "hdr10"), default="sdr8")
parser.add_argument("--continue-fps-mismatches", action="store_true")
parser.add_argument("--bitrate-mbps", type=int, choices=(15, 30, 50, 100, 150, 200))
args = parser.parse_args()
if args.restore_preview_warning_hidden is not None and not args.restore_only:
    parser.error("Warning suppression restoration requires the explicit restoration path")
if args.preview_warning_ui_only and (
        not args.verified_record_only_hdr or args.version < 27281
        or args.case != [["1x", "7680x4320", "30"]] or args.color != "hlg10"
        or args.bitrate_mbps != 50):
    parser.error("Warning-only UI qualification requires one main8K30 HLG50M Fn case with the reset setting")
if args.slow_motion_stabilization_off and not args.slow_motion_trial:
    parser.error("Per-lens stabilization controls require an explicit slow-motion trial")
if args.slow_motion_recorder_only and not args.slow_motion_trial:
    parser.error("Encoder-only capture requires an explicit slow-motion trial")
if args.slow_motion_regular_session and (
        not args.slow_motion_trial or not args.slow_motion_recorder_only):
    parser.error("Regular slow motion requires an explicit encoder-only slow-motion trial")
if args.slow_motion_trial and (
        not args.case or len(args.case) != 1 or args.format != "avc"
        or args.lab_preset_trial or args.color_matrix or args.recorder_only_current
        or args.prepare_only or args.restore_only or args.raw_prepare_only or args.verified_fn
        or args.lab_record_only_hdr or args.lab_color != "sdr8" or args.bitrate_mbps != 15
        or any(resolution not in ("1280x720", "1920x1080") or fps != "240"
               for _, resolution, fps in args.case)):
    parser.error("Slow-motion trials require one explicit720p/1080p240 AVC SDR8 case at15Mbit/s")
if args.lab_record_only_hdr and (not args.lab_preset_trial
        or args.lab_color not in ("hlg10", "hdr10")):
    parser.error("Recorder-only Lab trials require explicit HLG10 or HDR10 input")
if args.verified_record_only_hdr and (not args.verified_fn
        or not args.color_matrix or args.color not in ("hlg10", "hdr10")
        or any(resolution != "7680x4320" or not (
                   fps == "30" or (fps == "50" and label in ("0.6x", "9.8x")
                   and args.version >= 27282 and args.bitrate_mbps == 50))
               for label, resolution, fps in (args.case or []))):
    parser.error("Recorder-only Fn qualification requires measured8K30 or exact ultra/periscope8K50 HDR50M cases")
capture_timeout = 120 if args.seconds <= 6 else 240
decode_tool_timeout = 150 if args.seconds <= 6 else 600
decode_total_timeout = 600 if args.seconds <= 6 else 1200
if any(resolution == "7680x4320" for _, resolution, _ in (args.case or [])):
    decode_tool_timeout = 600 if args.seconds <= 6 else 2400
    decode_total_timeout = 1800 if args.seconds <= 6 else 5400
if args.endurance_until_limit:
    capture_timeout = args.seconds + 5500
    decode_tool_timeout = 86400
    decode_total_timeout = 3 * decode_tool_timeout + 600
if args.lab_color != "sdr8" and not args.lab_preset_trial:
    parser.error("Experimental Lab color override requires a Lab preset trial")
if args.continue_fps_mismatches and not args.lab_preset_trial:
    parser.error("Continuing measured FPS mismatches requires explicit Lab preset trials")
if args.verified_fn and (not args.case or args.lab_preset_trial or args.recorder_only_current
        or args.prepare_only or args.restore_only or args.raw_prepare_only or args.format != "hevc"):
    parser.error("Verified Fn checks require explicit HEVC cases through ordinary controls")
if args.endurance_until_limit and (
        not 60 < args.seconds <= 3600 or not args.sample_resources or not args.verified_fn
        or args.version < 27286 or args.format != "hevc" or not args.color_matrix
        or args.color != "sdr10" or args.bitrate_mbps != 200 or len(args.case or []) != 1
        or any(label not in ("1x", "0.6x", "9.8x") or resolution != "7680x4320" or fps != "60"
               for label, resolution, fps in (args.case or []))):
    parser.error("Continuous endurance requires one demonstrated normal-Fn SDR10 8K60/200M cell and a sampled61-3600second cap")
if not args.endurance_until_limit and not 0 < args.seconds <= 60:
    parser.error("--seconds must be positive and no greater than60")
if args.sample_resources and ((args.seconds != 60 and not args.endurance_until_limit)
        or not args.case or any(resolution != "7680x4320" for _, resolution, _ in args.case)):
    parser.error("Resource sampling requires explicit sustained8K cases")
if args.color_matrix and args.format != "hevc":
    parser.error("The color matrix requires HEVC")
if args.color and not args.color_matrix:
    parser.error("--color requires --color-matrix")
if args.recorder_only_current and (not args.case or len(args.case) != 1
        or args.color not in ("hlg10", "hdr10") or args.prepare_only or args.restore_only):
    parser.error("Recorder-only current-state capture requires one explicit HDR case")
if args.lab_preset_trial and (not args.case or args.color_matrix or args.recorder_only_current
        or args.prepare_only or args.restore_only or args.format != "hevc"
        or args.bitrate_mbps not in (50, 100, 200)
        or any(not ((fps in ("25", "50", "90") and resolution in (
                        "1280x720", "1920x1080", "3840x2160", "7680x4320"))
                    or (resolution == "3840x2160" and fps in ("60", "100", "120"))
                    or (fps in ("240", "560") and args.lab_color == "sdr8"
                        and resolution in ("1280x720", "1920x1080", "3840x2160"))
                    or (resolution == "7680x4320" and fps in ("30", "50", "60")))
               for _, resolution, fps in args.case)):
    parser.error("Lab trials require explicit25/50/90fps,4K60/100/120,8K30/50/60 or bounded240/560fps SDR8 HEVC cases at50/100/200Mbit/s")
colors = ({"sdr10": "Main10 SDR (input precision unknown)",
           "hlg10": "HLG10", "hdr10": "HDR10 PQ"}[args.color],) if args.color else (
    ("Main10 SDR (input precision unknown)", "HLG10", "HDR10 PQ")
    if args.color_matrix else ("SDR 8-bit",))
if args.lab_preset_trial:
    colors = ({"sdr8": "SDR 8-bit", "sdr10": "Main10 SDR (input precision unknown)",
               "hlg10": "HLG10", "hdr10": "HDR10 PQ"}[args.lab_color],)
if args.case:
    for label, resolution, fps in args.case:
        if label not in ("1x", "0.6x", "3x", "9.8x") or resolution not in (
                "1280x720", "1920x1080", "3840x2160", "7680x4320") or fps not in ("24", "25", "30", "50", "60", "90", "100", "120", "240", "560"):
            parser.error("Invalid explicit rear capture case")
        if fps == "560" and not args.lab_preset_trial:
            parser.error("560fps requires an explicit bounded experimental Lab trial")
        if (resolution == "7680x4320" or fps in ("25", "50", "90")) and not (args.lab_preset_trial or args.verified_fn):
            parser.error("8K/25/50/90fps requires an explicit Lab trial or verified Fn check")
        if args.color_matrix and fps not in ("24", "30", "60") and not (
                args.verified_fn and fps in ("25", "50")):
            parser.error("The regular color matrix does not admit high-speed sessions")
args.output.mkdir(exist_ok=False)
OUT = SOURCE_DIRECTORY
ADB = ["/home/blin/Android/Sdk/platform-tools/adb", "-s", "3B164H00N0900000"]
ownership = OperatorRunOwnership.from_environment().install_cancellation_handlers()
ENV = ownership.export_environment(
    dict(os.environ, PATH="/home/blin/Android/Sdk/platform-tools:" + os.environ["PATH"]))
PACKAGE = "com.particlesdevs.photoncamera"
ui_sequence = 0

def device(*argv):
    completed = run_owned_subprocess(
        ownership, ADB + ["shell", shlex.join(argv)],
        operation="matrix device command", timeout=40, check=True,
        stdout=subprocess.PIPE)
    return completed.stdout.decode()

def ui(acknowledge_warning=True):
    global ui_sequence
    ownership.require_active("matrix UI observer child")
    for attempt in range(2):
        text = run_owned_subprocess(
            ownership, ["python3", "-B", str(OUT / "camera-ui.py")],
            operation="matrix UI observer child", timeout=40, check=True,
            env=ENV, stdout=subprocess.PIPE).stdout.decode()
        (args.output / ("ui-%03d.txt" % ui_sequence)).write_text(text)
        ui_sequence += 1
        rows = [ast.literal_eval(line) for line in text.splitlines() if line.startswith("{")]
        if not acknowledge_warning or not any(row.get("resource-id") == PACKAGE + ":id/eight_k_preview_warning_hide"
                   for row in rows):
            return rows
        if attempt:
            raise RuntimeError("Preview warning remained after acknowledgement")
        assert acknowledge_preview_warning(rows, tap)

def tap(row):
    assert row["enabled"] == "true" and row["clickable"] == "true", row
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", row["bounds"]))
    device("input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))

def unique(rows, key, value):
    found = [r for r in rows if r.get(key) == value and r["clickable"] == "true"]
    assert len(found) == 1, (key, value, found)
    return found[0]

def scroll_rows(rows, resource, forward):
    containers = [row for row in rows if row.get("resource-id") == PACKAGE + ":id/" + resource]
    assert len(containers) == 1, (resource, containers)
    left, top, right, bottom = map(int, re.findall(r"\d+", containers[0]["bounds"]))
    upper, lower = top + (bottom - top) // 5, bottom - (bottom - top) // 5
    start, end = (lower, upper) if forward else (upper, lower)
    device("input", "swipe", str((left + right) // 2), str(start),
           str((left + right) // 2), str(end), "450")

def settings_label(title):
    titles = (title,) if isinstance(title, str) else title
    rows = ui()
    for forward in (False, True):
        for _ in range(6):
            found = [row for row in rows if row.get("text") in titles]
            if found:
                assert len(found) == 1 and found[0]["enabled"] == "true", (title, found)
                return found[0]
            scroll_rows(rows, "recycler_view", forward)
            rows = ui()
    raise RuntimeError("Settings field not found in bounded scroll: " + repr(title))

def set_requested_fps(fps):
    title_row = settings_label("Lab requested FPS (editable)")
    bounds = list(map(int, re.findall(r"\d+", title_row["bounds"])))
    device("input", "tap", str((bounds[0] + bounds[2]) // 2),
           str((bounds[1] + bounds[3]) // 2))
    edit = unique(ui(), "resource-id", "android:id/edit")
    current = edit.get("text", "")
    assert current.isdigit() and 1 <= len(current) <= 4, current
    tap(edit)
    device("input", "keyevent", "KEYCODE_MOVE_END")
    device("input", "keyevent", *("KEYCODE_DEL",) * len(current))
    assert unique(ui(), "resource-id", "android:id/edit")["text"] == ""
    device("input", "text", str(fps))
    assert unique(ui(), "resource-id", "android:id/edit")["text"] == str(fps)
    tap(unique(ui(), "resource-id", "android:id/button1"))
    assert any(str(fps) + " fps requested" in row.get("text", "") for row in ui())

def select_settings_option(title, option):
    title_row = settings_label(title)
    bounds = list(map(int, re.findall(r"\d+", title_row["bounds"])))
    device("input", "tap", str((bounds[0] + bounds[2]) // 2),
           str((bounds[1] + bounds[3]) // 2))
    rows = ui()
    options = [row for row in rows if row.get("text") == option]
    for forward in (False, True):
        for _ in range(6):
            if options:
                break
            scroll_rows(rows, "select_dialog_listview", forward)
            rows = ui()
            options = [row for row in rows if row.get("text") == option]
    assert len(options) == 1 and options[0]["enabled"] == "true", (option, options)
    bounds = list(map(int, re.findall(r"\d+", options[0]["bounds"])))
    device("input", "tap", str((bounds[0] + bounds[2]) // 2),
           str((bounds[1] + bounds[3]) // 2))
    rows = ui()
    assert any(option in row.get("text", "") for row in rows), option

def select_lab_preset(fps, restoring=False, resolution="3840x2160", slow_motion=False,
                      recorder_only=False, regular_session=False):
    assert not recorder_only or (slow_motion and not restoring), "Ungated encoder-only preset"
    assert not regular_session or (slow_motion and recorder_only and not restoring), "Ungated regular slow motion"
    rows = ui()
    tap(unique(rows, "resource-id", PACKAGE + ":id/settings_button"))
    rows = ui()
    title_row = settings_label("Experimental complete-mode presets")
    bounds = list(map(int, re.findall(r"\d+", title_row["bounds"])))
    device("input", "tap", str((bounds[0] + bounds[2]) // 2),
           str((bounds[1] + bounds[3]) // 2))
    rows = ui()
    eight_k = resolution == "7680x4320" and not restoring
    custom_rate = not restoring and not slow_motion and fps in (25, 50, 90, 240, 560)
    preset = ("Trial: 4K30 / 50M / SDR8" if restoring
              else "Trial: 8K30 / 50M / SDR8" if eight_k
              else "Trial: 4K30 / 50M / SDR8" if custom_rate
              else "Trial: 4K" + str(fps) + " / 100M / SDR8")
    if slow_motion and not restoring:
        preset = (("Slow-motion regular-session recorder-only trial: " if regular_session
                   else "Slow-motion recorder-only trial: " if recorder_only else "Slow-motion trial: ")
                  + ("720p" if resolution == "1280x720" else "1080p")
                  + "240 / AVC / silent 30fps playback"
                  + (" (preview freezes)" if recorder_only else ""))
    options = [row for row in rows if row.get("text") == preset]
    for forward in (False, True):
        for _ in range(6):
            if options:
                break
            scroll_rows(rows, "select_dialog_listview", forward)
            rows = ui()
            options = [row for row in rows if row.get("text") == preset]
    assert len(options) == 1 and options[0]["enabled"] == "true", (preset, options)
    bounds = list(map(int, re.findall(r"\d+", options[0]["bounds"])))
    device("input", "tap", str((bounds[0] + bounds[2]) // 2),
           str((bounds[1] + bounds[3]) // 2))
    rows = ui()
    assert any(preset in row.get("text", "") for row in rows), preset
    if custom_rate and resolution not in ("3840x2160", "7680x4320"):
        select_settings_option("Video Resolution", {
            "1280x720": "1280x720 (HD)",
            "1920x1080": "1920x1080 (Full HD)",
        }[resolution])
    if not restoring and ((eight_k and fps != 30) or custom_rate):
        if fps in (25, 240, 560):
            set_requested_fps(fps)
        else:
            select_settings_option("Common requested FPS", str(fps) + " fps requested")
    if not restoring and not slow_motion and args.bitrate_mbps != (50 if eight_k or custom_rate else 100):
        select_settings_option("Common bitrate requests (Mbit/s)",
                               str(args.bitrate_mbps) + " Mbit/s requested")
    if not restoring and args.lab_color != "sdr8":
        select_settings_option("Lab encoder / camera input request", {
            "sdr10": "Main10 SDR encoder / STANDARD input (precision unknown)",
            "hlg10": "Main10 HDR / HLG10 input",
            "hdr10": "Main10 HDR / HDR10 PQ input",
        }[args.lab_color])
    if not restoring and args.lab_record_only_hdr:
        set_lab_recorder_only_hdr(True)
    rows = ui()
    for _ in range(3):
        if any(row.get("resource-id") == PACKAGE + ":id/capture_fn_button" for row in rows):
            return
        assert any(row.get("resource-id") == PACKAGE + ":id/settings_toolbar" for row in rows)
        device("input", "keyevent", "KEYCODE_BACK")
        rows = ui()
    raise RuntimeError("Preset selection did not return to the canonical camera UI")

def set_lab_recorder_only_hdr(wanted):
    return set_settings_switch((
        "Experimental recorder-only capture (preview freezes)",
        "Experimental recorder-only HDR (preview freezes)"), wanted)

def set_settings_switch(label, wanted):
    settings_label(label)
    labels = (label,) if isinstance(label, str) else label

    def bounds(row):
        return tuple(map(int, re.findall(r"\d+", row["bounds"])))

    def contains(outer, inner):
        left, top, right, bottom = bounds(outer)
        x1, y1, x2, y2 = bounds(inner)
        return left <= x1 <= x2 <= right and top <= y1 <= y2 <= bottom

    def control(rows):
        titles = [row for row in rows if row.get("text") in labels]
        if not titles:
            return None
        assert len(titles) == 1, titles
        title = titles[0]
        parents = [row for row in rows if row["clickable"] == "true" and contains(row, title)]
        assert parents, repr(label) + " preference parent missing"
        parent = min(parents, key=lambda row: (bounds(row)[2] - bounds(row)[0])
                     * (bounds(row)[3] - bounds(row)[1]))
        widgets = [row for row in rows if row.get("resource-id") == PACKAGE + ":id/switchWidget"
                   and contains(parent, row)]
        if not widgets:
            return None
        assert len(widgets) == 1 and widgets[0]["enabled"] == "true", widgets
        assert widgets[0]["checked"] in ("true", "false"), widgets
        return parent, widgets[0]["checked"] == "true"

    rows = ui()
    for _ in range(6):
        selected = control(rows)
        if selected is not None:
            break
        scroll_rows(rows, "recycler_view", True)
        rows = ui()
    else:
        raise RuntimeError(repr(label) + " switch remained outside the bounded viewport")
    parent, before = selected
    if wanted is not None and before != wanted:
        tap(parent)
    after = control(ui())
    expected = before if wanted is None else wanted
    assert after is not None and after[1] == expected, repr(label) + " switch readback mismatch"
    return before

def ensure_camera_ui():
    for _ in range(3):
        rows = ui()
        if any(row.get("resource-id") == PACKAGE + ":id/shutter_button" for row in rows):
            return
        settings = any(row.get("resource-id") == PACKAGE + ":id/settings_toolbar"
                       or (row.get("text") == "Settings" and row.get("resource-id") == "")
                       for row in rows)
        if not settings:
            raise RuntimeError("Expected owned camera or settings UI before matrix operation")
        device("input", "keyevent", "KEYCODE_BACK")
    raise RuntimeError("Owned settings did not return to camera in the bounded back sequence")

def close():
    rows = ui()
    buttons = [r for r in rows if r.get("content-desc") == "Close quick controls"]
    if buttons:
        assert len(buttons) == 1
        tap(buttons[0])

def pipeline(raw):
    rows = ui()
    resource = PACKAGE + ":id/quick_capture_" + ("raw_video" if raw else "encoded_video")
    if not any(row.get("resource-id") == resource for row in rows):
        if not any(row.get("content-desc") == "Capture pipeline" for row in rows):
            tap(unique(rows, "text", "Fn"))
            rows = ui()
        tap(unique(rows, "content-desc", "Capture pipeline"))
        rows = ui()
    option = unique(rows, "resource-id", resource)
    if option["checked"] != "true":
        tap(option)
        rows = ui()
        if not any(row.get("resource-id") == resource for row in rows):
            if not any(row.get("content-desc") == "Capture pipeline" for row in rows):
                tap(unique(rows, "text", "Fn"))
                rows = ui()
            tap(unique(rows, "content-desc", "Capture pipeline"))
            rows = ui()
        assert unique(rows, "resource-id", resource)["checked"] == "true"
    close()

class Unsupported(Exception):
    pass

def scroll_fps_choices(rows, forward=True):
    choices = [row for row in rows if row.get("clickable") == "true"
               and re.fullmatch(r"Auto|\d+ fps", row.get("text", ""))]
    bounds = [tuple(map(int, re.findall(r"\d+", row["bounds"]))) for row in choices]
    assert len(bounds) >= 2 and all(len(bound) == 4 for bound in bounds), choices
    assert len({(bound[1], bound[3]) for bound in bounds}) == 1, choices
    left, right = min(bound[0] for bound in bounds), max(bound[2] for bound in bounds)
    top, bottom = bounds[0][1], bounds[0][3]
    inset = (right - left) // 5
    start, end = (right - inset, left + inset) if forward else (left + inset, right - inset)
    device("input", "swipe", str(start), str((top + bottom) // 2),
           str(end), str((top + bottom) // 2), "450")

def verify_failed_rates_absent(forbidden=("50 fps", "60 fps"), endpoints=("24 fps", "240 fps")):
    rows = ui()
    if not any(row.get("content-desc", "").startswith("Frame rate: ") for row in rows):
        tap(unique(rows, "text", "Fn"))
        rows = ui()
    fields = [row for row in rows if row.get("content-desc", "").startswith("Frame rate: ")]
    assert len(fields) == 1
    tap(fields[0])
    rows = ui()
    seen = set()
    for forward in (True, False):
        for _ in range(3):
            seen.update(row.get("text", "") for row in rows
                        if re.fullmatch(r"Auto|\d+ fps", row.get("text", "")))
            if endpoints is None:
                endpoints = ("Auto", "30 fps") if "Auto" in seen else ("24 fps", "240 fps")
            assert not seen.intersection(forbidden), sorted(seen)
            scroll_fps_choices(rows, forward)
            rows = ui()
    seen.update(row.get("text", "") for row in rows
                if re.fullmatch(r"Auto|\d+ fps", row.get("text", "")))
    assert set(endpoints) <= seen and not set(forbidden) & seen, sorted(seen)
    close()
    return sorted(seen)

def warning_hidden_setting(wanted):
    close()
    tap(unique(ui(), "resource-id", PACKAGE + ":id/settings_button"))
    before = set_settings_switch("Hide 8K preview warning", wanted)
    ensure_camera_ui()
    return before

def verify_preview_warning_persistence(color, evidence=None):
    if evidence is None:
        evidence = {}
    before = warning_hidden_setting(None)
    report["previewWarningSuppressionBefore"] = before
    save()
    assert before is False, "Warning suppression was already enabled; no preference changed"
    try:
        choose("Color", "HDR10 PQ")
        rows = ui(False)
        hide = unique(rows, "resource-id", PACKAGE + ":id/eight_k_preview_warning_hide")
        assert hide["checked"] == "false"
        assert any(row.get("text") == "8K recording without live preview" for row in rows)
        assert any(row.get("text") == (
            "This mode pauses the preview while recording. Preview resumes after you stop. "
            "The video keeps the selected resolution and color mode.") for row in rows)
        tap(hide)
        rows = ui(False)
        assert unique(rows, "resource-id",
                      PACKAGE + ":id/eight_k_preview_warning_hide")["checked"] == "true"
        tap(unique(rows, "text", "OK"))
        choose("Color", color)
        assert not any(row.get("resource-id") == PACKAGE + ":id/eight_k_preview_warning_hide"
                       for row in ui(False))
        before_pid = device("pidof", PACKAGE).strip()
        assert re.fullmatch(r"\d+", before_pid), "Canonical process identity is ambiguous"
        device("input", "keyevent", "KEYCODE_HOME")
        for _ in range(60):
            if ("Active Camera Clients:\n[]" in device("dumpsys", "media.camera")
                    and re.search(r"^\s*Inputs \(0\):\s*$",
                                  device("dumpsys", "media.audio_policy"), re.M)):
                break
            time.sleep(.5)
        else:
            raise RuntimeError("Warning UI trial did not retire camera/audio before resume")
        device("run-as", PACKAGE, "kill", "-TERM", before_pid)
        for _ in range(20):
            current = run_owned_subprocess(
                ownership, ADB + ["shell", "pidof", PACKAGE],
                operation="warning-trial process probe", timeout=40,
                text=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
            assert current.returncode in (0, 1), current.stderr
            if current.returncode == 1:
                assert not current.stdout.strip()
                break
            assert re.fullmatch(r"\d+", current.stdout.strip())
            if current.stdout.strip() != before_pid:
                break
            time.sleep(.5)
        else:
            raise RuntimeError("Background process did not retire; no forced stop attempted")
        device("am", "start", "-W", "-n", PACKAGE + "/.ui.SplashActivity")
        ensure_camera_ui()
        after_pid = device("pidof", PACKAGE).strip()
        assert re.fullmatch(r"\d+", after_pid) and after_pid != before_pid
        choose("Color", "HDR10 PQ")
        assert not any(row.get("resource-id") == PACKAGE + ":id/eight_k_preview_warning_hide"
                       for row in ui(False))
        pq_rates = verify_failed_rates_absent()
        assert warning_hidden_setting(None) is True
        assert warning_hidden_setting(False) is True
        choose("Color", color)
        rows = ui(False)
        assert unique(rows, "resource-id",
                      PACKAGE + ":id/eight_k_preview_warning_hide")["checked"] == "false"
        assert acknowledge_preview_warning(rows, tap)
        evidence.update(checkboxAcknowledgementSuppresses=True, suppressedAcrossHomeResume=True,
                        coldProcessRestartTested=True, beforeProcess=before_pid,
                        afterProcess=after_pid, settingsRestoresWarning=True,
                        mainPqFailedRatesAbsent=pq_rates, recordingStartedByTrial=False)
        save()
        select_lab_preset(30, restoring=True)
        lens("3x")
        choose("Frame rate", "30 fps")
        choose("Bit rate", "50 Mbit/s")
        choose("Resolution", "7680x4320")
        sdr_rates = verify_failed_rates_absent(("60 fps",), None)
        evidence["threeXSdr60Absent"] = sdr_rates
        return evidence
    finally:
        rows = ui(False)
        if not any(row.get("resource-id") in (PACKAGE + ":id/shutter_button",
                                             PACKAGE + ":id/settings_toolbar",
                                             PACKAGE + ":id/eight_k_preview_warning_hide")
                   for row in rows):
            device("am", "start", "-W", "-n", PACKAGE + "/.ui.SplashActivity")
            ensure_camera_ui()
            rows = ui(False)
        warnings = [row for row in rows
                    if row.get("resource-id") == PACKAGE + ":id/eight_k_preview_warning_hide"]
        if warnings:
            assert len(warnings) == 1 and warnings[0]["checked"] in ("true", "false")
            if warnings[0]["checked"] == "true":
                tap(warnings[0])
                rows = ui(False)
            assert acknowledge_preview_warning(rows, tap)
        warning_hidden_setting(before)
        report["previewWarningSuppressionRestored"] = True
        save()

def choose(field, value):
    rows = ui()
    if not any(r.get("content-desc", "").startswith(field + ": ") for r in rows):
        tap(unique(rows, "text", "Fn"))
        rows = ui()
    fields = [r for r in rows if r.get("content-desc", "").startswith(field + ": ")]
    assert len(fields) == 1, (field, rows)
    tile = fields[0]
    if tile["content-desc"] == field + ": " + value:
        return
    tap(tile)
    rows = ui()
    if field == "Frame rate":
        for _ in range(3):
            if any(row.get("text") == value for row in rows):
                break
            scroll_fps_choices(rows)
            rows = ui()
    option = unique(rows, "text", value)
    if option["enabled"] != "true":
        raise Unsupported(field + " " + value + " disabled by current admission")
    tap(option)

def lens(value):
    close()
    rows = ui()
    tap(unique(rows, "text", value))
    selected = unique(ui(), "text", value)
    assert selected["selected"] == "true", selected

def eis_state(wanted=None):
    close()
    tap(unique(ui(), "text", "Fn"))
    tiles = [row for row in ui()
             if row.get("content-desc", "").startswith("Stabilization: ")]
    assert len(tiles) == 1, tiles
    selection = tiles[0]["content-desc"]
    assert selection in ("Stabilization: EIS on", "Stabilization: EIS off"), selection
    before = selection == "Stabilization: EIS on"
    close()
    if wanted is not None:
        choose("Stabilization", "EIS on" if wanted else "EIS off")
        close()
        assert eis_state() == wanted, "Selected-lens EIS readback failed"
    return before

def restore_slow_motion_stabilization():
    original = report.get("stabilizationBefore")
    if original is not None:
        if not ownership.active:
            report["originalStabilizationRestorationPending"] = True
            report["operatorOwnership"] = ownership.receipt()
            ownership.require_active("slow-motion stabilization restoration")
        device("input", "keyevent", "KEYCODE_WAKEUP")
        print(device("am", "start", "-W", "-n", PACKAGE + "/.ui.SplashActivity"), flush=True)
        ensure_camera_ui()
        lens(original["lens"])
        eis_state(original["eis"])
        report["originalStabilizationRestored"] = eis_state() == original["eis"]
        assert report["originalStabilizationRestored"], "Selected-lens EIS restoration failed"

def guard():
    assert device("getprop", "ro.serialno").strip() == "3B164H00N0900000"
    battery = device("dumpsys", "battery")
    # Restoration exits before the capture path and must also retire a low-battery trial.
    if not args.restore_only:
        assert int(re.search(r"^\s*level:\s*(\d+)", battery, re.M)[1]) >= 30
    assert int(re.search(r"^\s*temperature:\s*(\d+)", battery, re.M)[1]) < 400
    assert re.search(r"^\s*Inputs \(0\):\s*$", device("dumpsys", "media.audio_policy"), re.M)
    for path in ("/", "/mnt/code"):
        assert os.statvfs(path).f_bavail * os.statvfs(path).f_frsize >= 25 * 1024**3
    assert "versionCode=" + str(args.version) + " " in device("dumpsys", "package", PACKAGE)

report = {"version": args.version, "scope": "ADVERTISED_COLOR_HEVC_REAR_UI_MATRIX" if args.color_matrix
          else "NORMAL_SDR_" + args.format.upper() + "_REAR_UI_MATRIX",
          "secondsRequestedPerCase": args.seconds, "cases": [], "result": "INCOMPLETE"}
report["operatorOwnership"] = ownership.receipt()
if args.lab_preset_trial:
    report["scope"] = "EXPLICIT_REGULAR_SESSION_HIGH_RESOLUTION_RATE_LAB_TRIAL"
elif args.slow_motion_trial:
    report["scope"] = ("EXPLICIT_AVC_REGULAR240_SILENT30_PLAYBACK_TRIAL_SENSOR_RATE_NOT_ASSUMED"
                       if args.slow_motion_regular_session else
                       "EXPLICIT_AVC_CHS240_SILENT30_PLAYBACK_TRIAL_SENSOR_RATE_NOT_ASSUMED")
elif args.verified_fn:
    report["scope"] = "NORMAL_FN_PROMOTION_OF_MEASURED_UNADVERTISED_ROUTE"

def save():
    write_json(args.output / "matrix.json", report)

guard()
ensure_camera_ui()
if args.raw_prepare_only:
    lens("1x")
    pipeline(True)
    choose("Frame rate", "30 fps")
    choose("Resolution", "Native / automatic")
    choose("Aspect", "16:9")
    choose("Format", "MediaCinemaRaw (.mcraw)")
    close()
    report["hud"] = [row["text"] for row in ui()
                     if row.get("resource-id") == PACKAGE + ":id/capture_configuration_hud"]
    assert len(report["hud"]) == 1
    report["result"] = "MAIN_NATIVE_RAW30_MCRAW_169_PREPARED_NOT_CAPTURED"
    save()
    print(json.dumps(report, indent=2), flush=True)
    raise SystemExit(0)
pipeline(False)
if args.verified_fn and any(row.get("content-desc", "").startswith("Video Lab:") for row in ui()):
    select_lab_preset(30, restoring=True)
if args.restore_only:
    if args.restore_preview_warning_hidden is not None:
        warning_hidden_setting(args.restore_preview_warning_hidden == "true")
    close()
    if any(row.get("content-desc", "").startswith("Video Lab:")
           for row in ui()):
        select_lab_preset(30, restoring=True)
    for label in ("0.6x", "3x", "9.8x", "1x"):
        lens(label)
        choose("Resolution", "1920x1080")
        choose("Frame rate", "30 fps")
        choose("Color", "SDR 8-bit")
        choose("Format", "AVC / H.264")
        choose("Format", "HEVC / H.265")
        choose("Frame rate", "30 fps")
        close()
    lens("1x")
    report["result"] = "ALL_REAR_NORMAL1080P30_HEVC_SDR8_RESTORED"
    save()
    print(json.dumps(report, indent=2), flush=True)
    raise SystemExit(0)
if not args.recorder_only_current and not args.lab_preset_trial and not args.slow_motion_trial:
    choose("Resolution", "1920x1080")
    choose("Frame rate", "30 fps")
    choose("Color", "SDR 8-bit")
    choose("Format", "AVC / H.264")
    if args.format == "hevc":
        choose("Format", "HEVC / H.265")
    choose("Resolution", "1920x1080")
    choose("Frame rate", "30 fps")
    lens("1x")
if args.prepare_only:
    report["result"] = "NORMAL_MAIN1080P30_PREPARED"
    save()
    print(json.dumps(report, indent=2), flush=True)
    raise SystemExit(0)

try:
    combinations = [(label, resolution, int(fps), color)
                    for label, resolution, fps in args.case
                    for color in colors
                    ] if args.case else itertools.product(
            ("1x", "0.6x", "3x", "9.8x"),
            ("1920x1080", "3840x2160") if args.color_matrix
            else ("1920x1080", "1280x720", "3840x2160"),
            (30,) if args.color_matrix else (30, 24, 60),
            colors)
    for label, resolution, fps, color in combinations:
        guard()
        case = {"lens": label, "resolution": resolution, "requestedFps": fps, "color": color,
                "result": "INCOMPLETE"}
        if args.bitrate_mbps is not None:
            case["requestedBitrateMbps"] = args.bitrate_mbps
        report["cases"].append(case)
        name = label.replace(".", "_") + "-" + resolution + "-" + str(fps)
        if args.color_matrix or (args.lab_preset_trial and args.lab_color != "sdr8"):
            name += "-" + color.lower().replace(" ", "-")
        try:
            if args.lab_preset_trial or args.slow_motion_trial:
                lens(label)
                if args.slow_motion_stabilization_off:
                    report["stabilizationBefore"] = {"lens": label, "eis": eis_state()}
                    save()
                select_lab_preset(fps, resolution=resolution, slow_motion=args.slow_motion_trial,
                                  recorder_only=args.slow_motion_recorder_only,
                                  regular_session=args.slow_motion_regular_session)
                if args.slow_motion_stabilization_off:
                    eis_state(False)
                    case["stabilizationOffReadback"] = True
                    save()
            elif not args.recorder_only_current:
                lens(label)
                if args.verified_fn and any(row.get("content-desc", "").startswith("Video Lab:")
                                           for row in ui()):
                    select_lab_preset(30, restoring=True)
                choose("Color", "SDR 8-bit")
                choose("Format", "AVC / H.264")
                if args.format == "hevc":
                    choose("Format", "HEVC / H.265")
                choose("Resolution", "1920x1080")
                choose("Frame rate", "30 fps")
                if args.verified_record_only_hdr:
                    choose("Color", color)
                    close()
                    tap(unique(ui(), "resource-id", PACKAGE + ":id/settings_button"))
                    set_lab_recorder_only_hdr(True)
                    ensure_camera_ui()
                if not args.verified_fn or args.verified_record_only_hdr:
                    choose("Resolution", resolution)
                if args.verified_fn:
                    choose("Color", color)
                high_bitrate_bridge = (args.verified_fn and not args.verified_record_only_hdr
                                       and args.bitrate_mbps == 200)
                if high_bitrate_bridge:
                    choose("Frame rate", "50 fps")
                if args.verified_fn and args.bitrate_mbps is not None:
                    choose("Bit rate", str(args.bitrate_mbps) + " Mbit/s")
                if args.verified_fn and not args.verified_record_only_hdr:
                    choose("Resolution", resolution)
                choose("Frame rate", str(fps) + " fps")
                if not args.verified_fn:
                    choose("Color", color)
                    if args.bitrate_mbps is not None:
                        choose("Bit rate", str(args.bitrate_mbps) + " Mbit/s")
                close()
            else:
                assert unique(ui(), "text", label)["selected"] == "true"
        except Unsupported as error:
            case.update(result="UNSUPPORTED_NOT_CAPTURED", reason=str(error))
            save()
            print(json.dumps(case), flush=True)
            continue
        if args.verified_record_only_hdr and args.version >= 27283 and args.bitrate_mbps == 50:
            forbidden = ("50 fps", "60 fps") if label in ("1x", "3x") else ("60 fps",)
            case["failed8kHdrRatesAbsentFromWholeFnRow"] = verify_failed_rates_absent(forbidden)
            save()
        elif args.verified_record_only_hdr and label == "1x" and args.bitrate_mbps == 50:
            case["failedMain8kHdrRatesAbsentFromWholeFnRow"] = verify_failed_rates_absent()
            save()
        elif (args.verified_record_only_hdr and label == "3x" and args.version >= 27282
                and args.bitrate_mbps == 50):
            case["failedThreeX8kHdr50AbsentFromWholeFnRow"] = verify_failed_rates_absent(
                ("50 fps",))
            save()
        if (args.verified_fn and args.version >= 27288 and label == "3x"
                and resolution == "7680x4320" and args.bitrate_mbps == 200
                and color == "Main10 SDR (input precision unknown)"):
            case["failedThreeXSdr10EightK30And60AbsentFromWholeFnRow"] = verify_failed_rates_absent(
                ("30 fps", "60 fps"))
            save()
        elif (args.verified_fn and args.version >= 27287 and label == "3x"
                and resolution == "7680x4320" and args.bitrate_mbps == 200
                and color == "Main10 SDR (input precision unknown)"):
            case["failedThreeXSdr10EightK60AbsentFromWholeFnRow"] = verify_failed_rates_absent(
                ("60 fps",))
            save()
        if (args.verified_fn and args.version >= 27286 and label in ("1x", "3x")
                and resolution == "7680x4320" and args.bitrate_mbps == 50
                and color in ("SDR 8-bit", "Main10 SDR (input precision unknown)")):
            forbidden = ("50 fps", "60 fps") if label == "3x" else ("50 fps",)
            case["failedSdrEightKRatesAbsentFromWholeFnRow"] = verify_failed_rates_absent(
                forbidden)
            save()
        elif (args.verified_fn and args.version >= 27285 and label in ("1x", "3x")
                and resolution == "7680x4320" and args.bitrate_mbps == 50
                and color == "Main10 SDR (input precision unknown)"):
            forbidden = ("50 fps", "60 fps") if label == "3x" else ("50 fps",)
            case["failedSdr10EightKRatesAbsentFromWholeFnRow"] = verify_failed_rates_absent(
                forbidden)
            save()
        elif (args.verified_fn and args.version >= 27284 and label == "3x"
                and resolution == "7680x4320" and args.bitrate_mbps == 50
                and color == "Main10 SDR (input precision unknown)"):
            case["failedThreeXSdr10EightK60AbsentFromWholeFnRow"] = verify_failed_rates_absent(
                ("60 fps",))
            save()
        if args.preview_warning_ui_only:
            case["warningUi"] = {}
            verify_preview_warning_persistence(color, case["warningUi"])
            case["result"] = "PREVIEW_WARNING_UI_PASS_NO_CAPTURE"
            save()
            continue
        huds = [row["text"] for row in ui()
                if row.get("resource-id") == PACKAGE + ":id/capture_configuration_hud"]
        assert len(huds) == 1
        hud = huds[0]
        requested_rate_text = str(fps) + (
            " capture / 30 playback, silent trial" if args.slow_motion_trial else "")
        assert hud.startswith("CFG " + resolution + " \u00b7 " + requested_rate_text + " fps \u00b7 AF-C video")
        if args.slow_motion_trial:
            case.update(requestedPlaybackFps=30, intentionallySilent=True,
                        physicalSensorRateQualified=False)
        capture_dir = args.output / name
        try:
            capture = run_owned_subprocess(ownership, [
                "python3", "-B", "tools/video-lab/record.py",
                "--adb", ADB[0], "--serial", ADB[2],
                "--ui-helper", str(OUT / "camera-ui.py"),
                "--output", str(capture_dir),
                "--expected-hud", hud, "--seconds", str(args.seconds),
            ] + (["--sample-resources"] if args.sample_resources else [])
              + (["--endurance-until-limit"] if args.endurance_until_limit else []),
                operation="record operator child", timeout=capture_timeout,
                env=ENV, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        except subprocess.TimeoutExpired as error:
            (args.output / (name + "-capture.log")).write_bytes(
                (error.stdout or b"") + (error.stderr or b""))
            case.update(result="CAPTURE_TIMEOUT",
                        failureType=type(error).__name__, failure=str(error))
            save()
            raise
        (args.output / (name + "-capture.log")).write_bytes(capture.stdout + capture.stderr)
        case["captureExit"] = capture.returncode
        capture_path = capture_dir / "capture.json"
        if capture_path.exists():
            case["capture"] = json.loads(capture_path.read_text())
        if args.slow_motion_recorder_only:
            actual_log = (capture_dir / "logcat.txt").read_text()
            case["configurationEncoderOnly"] = (
                "slow-motion encoder-only session outputs=1" in actual_log
                and ";preview_during_record=false;record_only_capture=true" in actual_log)
            case["configurationRegularSlowMotion"] = (
                args.slow_motion_regular_session
                and "slow-motion encoder-only session outputs=1 type=REGULAR" in actual_log)
            save()
            assert case["configurationEncoderOnly"], "Actual encoder-only graph not proven"
            if args.slow_motion_regular_session:
                assert case["configurationRegularSlowMotion"], "Actual regular slow-motion graph not proven"
        if args.slow_motion_stabilization_off:
            case["configurationStabilizationOff"] = (
                "slow-motion session stabilization eis=0 ois=0"
                in (capture_dir / "logcat.txt").read_text())
            save()
            assert case["configurationStabilizationOff"], "Actual slow-motion configuration was not EIS/OIS off"
        if capture.returncode:
            case["result"] = "CAPTURE_FAILED"
            save()
            raise RuntimeError("Matrix stopped on actual capture failure: " + name)
        captured = case["capture"]
        assert len(captured["newOutputs"]) == 1
        case["capture"] = captured
        camera_id = {"1x": "2", "0.6x": "3", "3x": "4", "9.8x": "5"}[label]
        configuration_logs = (capture_dir / "logcat.txt").read_text()
        startup_log = capture_dir / "startup-logcat.txt"
        if startup_log.is_file():
            configuration_logs += "\n" + startup_log.read_text()
        assert "ID:" + camera_id + " deviceID:" + camera_id + " " in configuration_logs
        if args.recorder_only_current or args.lab_record_only_hdr or args.verified_record_only_hdr:
            assert ";record_only_hdr=true;preview_during_record=false" in configuration_logs
        if len(args.case or ()) == 1:
            assert captured["audioReleased"] and not captured["retirementRequiresFurtherVerification"]
            device("input", "keyevent", "KEYCODE_HOME")
            for _ in range(60):
                if ("Active Camera Clients:\n[]" in device("dumpsys", "media.camera")
                        and re.search(r"^\s*Inputs \(0\):\s*$",
                                      device("dumpsys", "media.audio_policy"), re.M)):
                    break
                time.sleep(.5)
            else:
                ownership.revoke(
                    "retired recording left camera or audio active before host decode")
                report["restorationPending"] = True
                raise OperatorOwnershipLost(
                    "Retired recording left camera/audio active before host decode")
            case["homeCameraAudioIdleDuringHostDecode"] = True
        save()
        width, height = resolution.split("x")
        analysis_dir = args.output / (name + "-analysis")
        bitrate_args = (["--requested-bitrate-mbps", str(args.bitrate_mbps)]
                        if args.bitrate_mbps is not None else [])
        audio_args = ([] if args.slow_motion_trial else [
            "--require-audio", "--expect-audio-channels", "2",
            "--expect-audio-sample-rate", "48000"])
        case["analysisToolTimeoutSeconds"] = decode_tool_timeout
        case["analysisTotalTimeoutSeconds"] = decode_total_timeout
        save()
        try:
            decoded = subprocess.run([
                "python3", "-B", "tools/video-lab/analyze.py", captured["newOutputs"][0]["localPath"],
                "--output", str(analysis_dir), "--target-fps", str(30 if args.slow_motion_trial else fps),
                "--expect-width", width, "--expect-height", height,
                "--expect-bit-depth", "8" if color == "SDR 8-bit" else "10",
                "--expect-chroma", "4:2:0", "--expect-transfer",
                {"SDR 8-bit": "sdr", "Main10 SDR (input precision unknown)": "sdr",
                 "HLG10": "hlg", "HDR10 PQ": "pq"}[color],
                "--timeout", str(decode_tool_timeout),
            ] + bitrate_args + audio_args, capture_output=True, timeout=decode_total_timeout)
        except subprocess.TimeoutExpired as error:
            (args.output / (name + "-analysis.log")).write_bytes(
                (error.stdout or b"") + (error.stderr or b"")
                + ("\nAggregate decode deadline expired after%d seconds\n"
                   % decode_total_timeout).encode())
            case.update(result="DECODE_TIMEOUT", analysisReport=str(analysis_dir / "report.json"),
                        decodeTimeoutSeconds=decode_total_timeout)
            save()
            raise
        (args.output / (name + "-analysis.log")).write_bytes(decoded.stdout + decoded.stderr)
        case["decodeExit"] = decoded.returncode
        case["analysisReport"] = str(analysis_dir / "report.json")
        case["result"] = "DECODE_REQUEST_CADENCE_PASS" if decoded.returncode == 0 else "DECODE_OR_REQUEST_FAILED"
        if decoded.returncode == 0 and args.slow_motion_trial:
            measured = json.loads((analysis_dir / "report.json").read_text())
            assert measured["video"]["codec"] == "h264" and measured["audio_stream"] is None
            case["result"] = "SLOW_MOTION_PLAYBACK_DECODED_CAPTURE_RATE_UNVERIFIED"
        save()
        print(json.dumps({k: v for k, v in case.items() if k != "capture"}), flush=True)
        if decoded.returncode:
            measured = json.loads((analysis_dir / "report.json").read_text())
            only_fps = (decoded.returncode == 2 and measured.get("full_video_audio_decode") == "PASS"
                        and measured.get("request_mismatches")
                        and all(item.get("field") == "average_fps"
                                for item in measured["request_mismatches"]))
            if not (args.continue_fps_mismatches and only_fps):
                raise RuntimeError("Matrix stopped on decoded mismatch: " + name)
    report["result"] = ("PREVIEW_WARNING_UI_PASS_NO_CAPTURE" if args.preview_warning_ui_only else
                        "SLOW_MOTION_REQUIRES_INDEPENDENT_SENSOR_QUALIFICATION" if args.slow_motion_trial else
                        "COMPLETED_WITH_FPS_MISMATCHES"
                        if any(case["result"] == "DECODE_OR_REQUEST_FAILED" for case in report["cases"])
                        else "ALL_AVAILABLE_CASES_DECODE_REQUEST_CADENCE_PASS")
except (KeyboardInterrupt, subprocess.TimeoutExpired, OperatorOwnershipLost) as error:
    ownership.revoke("matrix interrupted or revoked: " + type(error).__name__)
    report["operatorOwnership"] = ownership.receipt()
    raise
finally:
    try:
        if ownership.active:
            restore_slow_motion_stabilization()
        else:
            report["restorationPending"] = True
    except (KeyboardInterrupt, subprocess.TimeoutExpired, OperatorOwnershipLost) as error:
        ownership.revoke(
            "matrix finalization interrupted or revoked: "
            + type(error).__name__)
        report["restorationPending"] = True
        raise
    finally:
        if not ownership.active:
            report["restorationPending"] = True
        report["operatorOwnership"] = ownership.receipt()
        save()
if report["result"] in ("COMPLETED_WITH_FPS_MISMATCHES", "SLOW_MOTION_REQUIRES_INDEPENDENT_SENSOR_QUALIFICATION"):
    raise SystemExit(2)
