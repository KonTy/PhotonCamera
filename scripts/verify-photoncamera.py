#!/usr/bin/env python3
"""Post-deploy on-device smoke & latency verification for PhotonCamera on PMA110."""

import argparse
import fcntl
import json
import pathlib
import re
import struct
import subprocess as sp
import sys
import tempfile
import time
import xml.etree.ElementTree as ET
from fractions import Fraction
from itertools import pairwise

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))
from handset_checks import safe_to_repeat

PKG = "com.particlesdevs.photoncamera"
SERIAL = "3B164H00N0900000"
ADB = ["adb", "-s", SERIAL]
ERRORS = re.compile(
    r"FATAL EXCEPTION|OutOfMemoryError|CalledFromWrongThreadException|"
    r"Cannot restore saved mode|Saved settings unavailable|Waiting for a blocking GC Alloc|"
    r"ImageSavingError|unavailable on this route|onConfigureFailed|Preview watchdog timeout|"
    r"W PhotonUserMsg\s*:|MP4_TIMELINE_ERROR|APV finalization failed|audio pump failed|video drain failed",
    re.IGNORECASE,
)


def adb(*args):
    def attempt():
        return sp.check_output(
            ADB + list(args), timeout=600 if args[0] == "pull" else 45, stdin=sp.DEVNULL
        )

    try:
        return attempt()
    except sp.CalledProcessError:
        # The phone drops off USB briefly now and then; only that is worth a second try,
        # and only for commands that change nothing.
        if not safe_to_repeat(args) or sp.run(
            ADB + ["get-state"], capture_output=True, timeout=20
        ).returncode == 0:
            raise
        sp.check_call(ADB + ["wait-for-device"], timeout=60)
        return attempt()


def sh(cmd):
    return adb("shell", cmd).decode(errors="replace").strip()


def ui():
    # uiautomator can return success without writing a file when the preview is busy.
    for _ in range(3):
        xml = sh(
            "f=$(mktemp /data/local/tmp/photon-ui.XXXXXX) || exit 1; "
            'uiautomator dump "$f" >/dev/null; cat "$f"; rm -f "$f"'
        )
        if "<hierarchy " in xml and "</hierarchy>" in xml:
            xml = xml[
                xml.index("<hierarchy ") : xml.index("</hierarchy>")
                + len("</hierarchy>")
            ]
            break
    else:
        raise AssertionError("UI dump failed: " + xml[:120])
    return {
        (
            n.get("content-desc")
            or n.get("resource-id", "").split("/")[-1]
            or n.get("text")
            or ""
        ): list(map(int, re.findall(r"\d+", n.get("bounds", ""))))
        for n in ET.fromstring(xml).iter("node")
        if n.get("package") == PKG
    }


def tap(x, y, wait=0.8):
    sh(f"input tap {x} {y}")
    time.sleep(wait)


def switch_mode(y, expected, previous):
    # Use device timestamps, not the time to serialize the accessibility tree.
    start = sh('date +"%m-%d %H:%M:%S.%3N"')
    tap(3085, y, 0.2)
    _, u = wait_for(
        lambda d: (
            expected in d
            and (
                expected != "Take photo"
                or any(k.startswith("NIGHT ") for k in d) == (y == 1350)
            )
        )
    )
    log = sh(
        f'logcat -d -v epoch -T "{start}" -s HorizontalTimePicker:D CameraUIView:D CaptureController:D | '
        'grep -E "MODE_PICKER guard|input=TOUCH|Rendered preview frame|Preview watchdog timeout" || true'
    )
    times = [
        float(line.split()[0])
        for line in log.splitlines()
        if "MODE_PICKER guard" in line or "input=TOUCH" in line
    ]
    frames = [
        float(line.split()[0])
        for line in log.splitlines()
        if "Rendered preview frame" in line
    ]
    label = {804: "Video", 1080: "Photo", 1350: "Night"}[y]
    if times and frames:
        ms = round((frames[-1] - times[0]) * 1000)
        print(f"{previous} → {label}: {ms} ms from mode request to rendered preview")
        assert 0 <= ms <= 2000, (previous, label, ms, log)
    else:
        raise AssertionError(
            f"{previous} → {label}: no rendered preview timing samples: {log}"
        )
    return u


def wait_for(predicate, timeout=6.0):
    t0 = time.monotonic()
    while time.monotonic() - t0 < timeout:
        u = ui()
        if predicate(u):
            return (time.monotonic() - t0) * 1000.0, u
        time.sleep(0.15)
    raise AssertionError(f"Timed out after {timeout}s; last screen: {list(u)}")


def hit(u, key, wait=0.5):
    x, y, r, b = u[key]
    tap((x + r) // 2, (y + b) // 2, wait)


def chip(u, name):
    key = next((k for k in u if k and k.startswith(name + " ")), None)
    if key is None:
        raise AssertionError(f"{name} missing: {list(u)}")
    return key


def choose(u, name, label):
    hit(u, chip(u, name))
    menu = ui()
    assert "viewfinder_frame" not in menu, f"{name} tap did not open a picker"
    key = (
        label
        if label in menu
        else next((k for k in menu if k and k.startswith(label)), None)
    )
    if not key:
        raise AssertionError(f"{label} not in {name}: {list(menu)}")
    hit(menu, key, 1.2)
    u = ui()
    if "button1" in u:
        print("Confirming camera setting:", list(u)[:8])
        hit(u, "button1", 1.4)
        u = ui()
    assert label in chip(u, name) or (
        name == "CODEC" and label.startswith("APV ") and "APV" in chip(u, name)
    ), (name, label, list(u))
    return u


def photo_aspect(u):
    if "RES 200 MP" not in u:
        u = choose(u, "RES", "200 MP")
    u = choose(u, "ASPECT", "16:9")
    assert "RES 200 MP" not in u and "FORMAT RAW" in u, list(u)
    x, y, r, b = u["viewfinder_frame"]
    assert abs((r - x) / (b - y) - 16 / 9) < 0.01
    print("Photo wide:", chip(u, "RES"), chip(u, "FORMAT"), r - x, b - y)
    u = choose(u, "ASPECT", "Native")
    x, y, r, b = u["viewfinder_frame"]
    assert abs((r - x) / (b - y) - 4 / 3) < 0.01
    print("Photo native:", chip(u, "RES"), chip(u, "FORMAT"), r - x, b - y)
    return choose(u, "RES", "200 MP")


def raw_shot(u):
    assert "RES 200 MP" in u and "FORMAT RAW" in u, list(u)

    def files():
        return set(sh("ls /sdcard/DCIM/Camera/*.dng 2>/dev/null || true").splitlines())

    before = files()
    hit(u, "Take photo")
    deadline = time.monotonic() + 35
    while time.monotonic() < deadline:
        new = sorted(files() - before)
        if new:
            path = new[-1]
            assert re.fullmatch(r"/sdcard/DCIM/Camera/[\w.-]+\.dng", path)
            size = int(sh("stat -c %s " + path))
            if size >= 16320 * 12256 * 2:
                header = adb("exec-out", "head -c 8 " + path)
                if header[:4] == b"II*\0":
                    offset = struct.unpack_from("<I", header, 4)[0]
                    if 6 <= size - offset <= 65536:
                        data = adb("exec-out", f"tail -c {size - offset} " + path)
                        count = struct.unpack_from("<H", data)[0]
                        tags = {
                            tag: value
                            for tag, _, _, value in struct.iter_unpack(
                                "<HHII", data[2 : 2 + count * 12]
                            )
                        }
                        assert (tags[256], tags[257]) == (16320, 12256), tags
                        assert (
                            tags[273] + tags[279] <= size
                            and tags[279] == 16320 * 12256 * 2
                        )
                        print(
                            "[PASS] 200 MP DNG dimensions and complete RAW strip", size
                        )
                        return
        time.sleep(0.5)
    raise AssertionError("No complete 200 MP DNG after shutter")


def clip(u, adjust_iso=False, concert=False, integrity=False, zoom=False, seconds=5):
    before = set(sh("ls /sdcard/DCIM/Camera/*.mp4 2>/dev/null || true").splitlines())
    start = sh('date +"%m-%d %H:%M:%S.%3N"')
    hit(u, "Record video", 3 if adjust_iso else seconds)
    if zoom:
        hit(u, "3x", 1.5)
        hit(u, "1x", 1.5)
        zoom_watch = sh("cmd media.camera watch dump")
    if concert:
        time.sleep(15)
        watch = sh("cmd media.camera watch dump")
        active = sh('dumpsys media.camera | grep -A2 "Active Camera Clients"')
    if adjust_iso:
        # The first Stop tap must work even with a moving dial open.
        hit(u, chip(u, "ISO"))
        l, t, r, b = u["controls_r4_host"]
        x = (l + r) // 2
        sh(f"input swipe {x} {t + (b - t) * 6 // 10} {x} {t + (b - t) * 4 // 10} 350")
    new = (
        set(sh("ls /sdcard/DCIM/Camera/*.mp4 2>/dev/null || true").splitlines())
        - before
    )
    assert len(new) == 1, new
    hit(u, "Record video", 3)
    stopped = ui()
    assert "Record video" in stopped, "Stop failed"
    assert not any("Finalizing video" in key for key in stopped), (
        "Stale finalization status"
    )
    if integrity:
        log = sh(
            f'logcat -d -T "{start}" --pid=$(pidof {PKG}) -s CaptureController:I ApvRecorder:D'
        )
        assert "MP4_TIMELINE_OK " + pathlib.Path(next(iter(new))).name in log, log[
            -1500:
        ]
        if "APV" in chip(u, "CODEC"):
            assert "timestampCorrections=0 failure=null" in log, log[-1500:]
    if zoom:
        values = [
            float(x)
            for x in re.findall(
                r"RES:android.control.zoomRatio:\s*\[([\d.]+)", zoom_watch
            )
        ]
        print("Camera2 recording zoom ratios:", values[-10:])
        assert values and max(values) > 2.5 and values[-1] < 1.1, zoom_watch[-1500:]
    if concert:
        assert "Camera ID: 4," in active and PKG in active, active
        # CameraService reports changes, not one sample per frame. Exclude preview
        # by matching the recorder's first sensor timestamp to its Camera2 results.
        log = sh(
            "logcat -d --pid=$(pidof "
            + PKG
            + ") -s CaptureController:W | grep VIDEO_LAB_CADENCE | tail -1"
        )
        first = int(re.search(r"first_sensor_timestamp_ns=(\d+)", log)[1])
        exposures = [
            int(t)
            for stamp, t in re.findall(
                rf"4:{re.escape(PKG)}\s+f\d+:(\d+)ns:\s+RES:android.sensor.exposureTime:\s*\[(\d+)",
                watch,
            )
            if int(stamp) >= first
        ]
        assert exposures, "No recording exposure observations"
        print("Recording exposure ns:", exposures[-5:])
        assert all(abs(t * 120 / 1e9 - 1) < 0.015 for t in exposures), exposures[-5:]
    if adjust_iso:
        assert "manual" in chip(stopped, "ISO"), list(stopped)
        print("Stopped with", chip(stopped, "ISO"))
        hit(stopped, chip(stopped, "ALL AUTO"))
        assert "auto" in chip(ui(), "ISO")
    with tempfile.TemporaryDirectory() as directory:
        path = str(pathlib.Path(directory) / "clip.mp4")
        adb("pull", new.pop(), path)
        streams = json.loads(
            sp.check_output(
                ["ffprobe", "-v", "error", "-show_streams", "-of", "json", path]
            )
        )["streams"]
        (v,) = [x for x in streams if x["codec_type"] == "video"]
        (a,) = [x for x in streams if x["codec_type"] == "audio"]
        size = f"{v['width']}x{v['height']}"
        rate = float(Fraction(v["avg_frame_rate"]))
        print(
            "Encoded",
            size,
            round(rate, 2),
            "fps",
            v["codec_name"],
            v["profile"],
            "audio",
            a["codec_name"],
        )
        assert size in chip(u, "RES"), (size, chip(u, "RES"))
        if integrity:
            assert float(v["duration"]) > seconds - 1.5, v["duration"]
            print(
                "Video/audio start",
                v["start_time"],
                a["start_time"],
                "seconds",
                v["duration"],
                a["duration"],
            )
            assert a["codec_name"] == "aac" and int(a["nb_frames"]) > 1
            assert max(abs(float(t["start_time"])) for t in (v, a)) < 0.25
            # A valid AAC track can contain only silence if the OS mutes the mic.
            # This is a lab signal check, not a claim about perceptual A/V sync.
            levels = sp.run(
                [
                    "ffmpeg",
                    "-nostats",
                    "-hide_banner",
                    "-xerror",
                    "-i",
                    path,
                    "-map",
                    "0:a:0",
                    "-af",
                    "volumedetect",
                    "-f",
                    "null",
                    "-",
                ],
                capture_output=True,
                text=True,
                check=True,
            ).stderr
            peak = re.search(r"max_volume: ([-.0-9]+) dB", levels)
            assert peak and float(peak[1]) > -90, levels[-600:]
            print("Audio peak dBFS", peak[1])
            if "APV" in chip(u, "CODEC"):
                assert v["codec_name"] == "apv" and v["pix_fmt"] == "yuv422p10le"
                if "HDR10 PQ" in chip(u, "COLOR"):
                    assert (
                        v.get("color_transfer") == "smpte2084"
                        and v.get("color_primaries") == "bt2020"
                    ), v
                else:
                    assert v.get("color_transfer") not in (
                        "smpte2084",
                        "arib-std-b67",
                    ), v
                for stream in ("v:0", "a:0"):
                    pts = list(
                        map(
                            float,
                            sp.check_output(
                                [
                                    "ffprobe",
                                    "-v",
                                    "error",
                                    "-select_streams",
                                    stream,
                                    "-show_entries",
                                    "packet=pts_time",
                                    "-of",
                                    "csv=p=0",
                                    path,
                                ],
                                text=True,
                            ).split(),
                        )
                    )
                    assert len(pts) > 1 and all(b > a for a, b in pairwise(pts)), stream
        assert abs(float(v["start_time"]) - float(a["start_time"])) < 0.15
        assert (
            abs(float(v["duration"]) - float(a["duration"])) < 0.35
            and float(v["duration"]) > 2
        )
        assert abs(rate - int(chip(u, "FPS").split()[1])) < 1.5, rate
        if concert:
            assert v["profile"] == "Main 10" and float(v["duration"]) >= 18
            pts = sorted(
                map(
                    float,
                    sp.check_output(
                        [
                            "ffprobe",
                            "-v",
                            "error",
                            "-select_streams",
                            "v:0",
                            "-show_entries",
                            "packet=pts_time",
                            "-of",
                            "csv=p=0",
                            path,
                        ],
                        text=True,
                    ).split(),
                )
            )
            gaps = [b - a for a, b in pairwise(pts)]
            print(
                "Concert clip seconds",
                v["duration"],
                "gaps >25ms",
                sum(g > 0.025 for g in gaps),
                "max ms",
                round(max(gaps) * 1000, 2),
            )
        decoded = sp.run(
            [
                "ffmpeg",
                "-nostats",
                "-hide_banner",
                "-xerror",
                "-i",
                path,
                "-vf",
                "blackdetect=d=0.25:pic_th=0.99:pix_th=0.04",
                "-fps_mode",
                "passthrough",
                "-enc_time_base:v",
                "demux",
                "-f",
                "null",
                "-",
            ],
            check=True,
            capture_output=True,
            text=True,
        )
        assert "black_duration:" not in decoded.stderr, decoded.stderr[-1200:]


def framing(u):
    if "STEADY Off" not in u:
        u = choose(u, "STEADY", "Off")
    u = choose(u, "RES", "7680x4320")
    if "FPS 60 fps" not in u:
        u = choose(u, "FPS", "60")
    for label, ratio in [
        ("16:9", 16 / 9),
        ("Full frame", 4 / 3),
        ("Scope", 2.39),
        ("16:9", 16 / 9),
    ]:
        u = choose(u, "ASPECT", label)
        x, y, r, b = u["viewfinder_frame"]
        actual = (r - x) / (b - y)
        print(
            chip(u, "ASPECT"),
            chip(u, "RES"),
            chip(u, "FPS"),
            "finder",
            round(actual, 4),
        )
        assert abs(actual - ratio) < 0.012, (actual, ratio)
        if label == "16:9":
            assert "RES 7680x4320" in u and "FPS 60 fps" in u, (
                chip(u, "RES"),
                chip(u, "FPS"),
            )
        clip(u)
    return u


def stress(u, iterations, pid):
    """Exercise repeatable transitions, not just picker visibility. Start in ordinary Video."""
    for iteration in range(iterations):
        print("Stress round", iteration + 1)
        for name, values in [
            ("AF AREA", ("Zone", "Spot", "Wide", "Auto")),
            ("STEADY", ("Off", "Standard", "Horizon lock", "Super steady", "Off")),
        ]:
            for label in values:
                u = choose(u, name, label)
                print(chip(u, name))
        clip(u, adjust_iso=True)
        video = [chip(u, x) for x in ("RES", "FPS", "STEADY", "AF AREA")]
        u = switch_mode(1080, "Take photo", "Video")
        photo = [chip(u, x) for x in ("RES", "FORMAT")]
        for label in ("Center", "Spot", "Wide"):
            u = choose(u, "AF AREA", label)
        for _ in range(3):
            u = switch_mode(804, "Record video", "Photo")
            assert all(k in u for k in video), (video, list(u))
            u = switch_mode(1080, "Take photo", "Video")
            assert all(k in u for k in photo + ["AF AREA Wide"]), (photo, list(u))
            assert sh(f"pidof {PKG}") == pid
        u = switch_mode(804, "Record video", "Photo")
    return choose(u, "STEADY", "Standard")


def settings_roundtrip(u):
    expected = "Take photo" if "Take photo" in u else "Record video"
    hit(u, chip(u, "SETTINGS"), 1)
    focus = sh("dumpsys window | grep mCurrentFocus")
    assert "SettingsActivity" in focus, focus
    sh("input keyevent BACK")
    # Video starts in the Shooting sub-screen, one level below the settings root.
    if expected == "Record video":
        time.sleep(0.6)
        if "SettingsActivity" in sh("dumpsys window | grep mCurrentFocus"):
            sh("input keyevent BACK")
    _, u = wait_for(lambda d: expected in d)
    print("[PASS] Settings →", expected)
    return u


def vibration_events():
    dump = sh("dumpsys vibrator_manager")
    assert "Vibrat" in dump, "No vibrator diagnostics available"
    return {
        line.strip()
        for line in dump.splitlines()
        if PKG in line and "duration:" in line
    }


def wheel_edges(u, silent=False):
    """Fling in both directions; reset immediately so late scroll callbacks cannot reclaim the dial."""
    u = settings_roundtrip(u)
    if silent:
        baseline = vibration_events()
    for name in ("ISO", "SHUTTER", "FOCUS"):
        hit(u, chip(u, name))
        slider = ui()
        l, t, r, b = slider["controls_r4_host"]
        x = (l + r) // 2
        assert slider["Auto"][1] > t
        if name == "FOCUS":
            hit(slider, "Pull")
            pull = ui()
            assert "Ease in curve" in pull and "Ease out curve" in pull, list(pull)
            sh("input keyevent BACK")
            slider = ui()
        y1 = t + (b - t) * 4 // 10
        y2 = t + (b - t) * 6 // 10
        for start, end in [(y1, y2), (y2, y1)]:
            sh(f"input swipe {x} {start} {x} {end} 125")
            time.sleep(0.3)
        hit(slider, "Auto")
        tap(1500, 750)
        u = ui()
        assert "auto" in chip(u, name), chip(u, name)
        print("[PASS] Bidirectional", chip(u, name))
    if silent:
        events = vibration_events() - baseline
        assert not events, events
        print("[PASS] No PhotonCamera vibration events during dial gestures")
    return u


def controls(u):
    if "Open control bar" in u:
        hit(u, "Open control bar")
        u = ui()
    # Open and dismiss each available picker; an inert chip must fail the test.
    for name in (
        "TIMER",
        "FRAMES",
        "BRACKET",
        "RANGE",
        "FORMAT",
        "RES",
        "ASPECT",
        "AF AREA",
        "STEADY",
        "COLOR",
        "FPS",
        "CODEC",
        "BIT DEPTH",
        "BITRATE",
        "SOR",
    ):
        if not any(k and k.startswith(name + " ") for k in u):
            continue
        hit(u, chip(u, name))
        popup = ui()
        assert popup and "viewfinder_frame" not in popup, (name, list(popup))
        print(name, "options:", list(popup)[:16])
        sh("input keyevent BACK")
        u = ui()
    for name in ("EV", "ISO", "SHUTTER", "FOCUS", "WB"):
        if name == "WB":
            hit(u, chip(u, "MORE"))
            u = ui()
            for option in ("GRID", "FLASH"):
                hit(u, chip(u, option))
                menu = ui()
                assert menu and "viewfinder_frame" not in menu, option
                print(option, "options:", list(menu))
                sh("input keyevent BACK")
                u = ui()
        hit(u, chip(u, name))
        slider = ui()
        assert "Auto" in slider, (name, list(slider))
        l, t, r, b = slider["controls_r4_host"]
        x = (l + r) // 2
        assert slider["Auto"][1] >= t, ("dial did not open", name, list(slider))
        start, end = t + (b - t) * 6 // 10, t + (b - t) * 4 // 10
        if name == "SHUTTER" and "Record video" in u:
            # In low light Auto can already be at the longest permitted exposure.
            # Drag toward shorter exposures rather than further into the end stop.
            start, end = end, end + 40  # one 12dp notch on the PMA110
            sh("cmd media.camera watch clear")
        sh(f"input swipe {x} {start} {x} {end} 350")
        if name == "SHUTTER":
            time.sleep(0.3)  # let the 220ms dial animation finish before closing it
        tap(1500, 750)
        u = ui()
        print(chip(u, name))
        assert "manual" in chip(u, name), name
        if name == "SHUTTER" and "Record video" in u:
            denominator = int(chip(u, name).split("1/")[1].split(",")[0])
            assert denominator % int(chip(u, "FPS").split()[1]) == 0, denominator
            watch = sh("cmd media.camera watch dump")
            changes = re.findall(
                r"f(\d+):\d+ns:\s+(REQ|RES):android.sensor.exposureTime:\s*\[(\d+)",
                watch,
            )
            requests = [(int(n), int(t)) for n, k, t in changes if k == "REQ"]
            assert requests, watch[-1500:]
            frame, requested = requests[-1]
            assert abs(requested * denominator / 1e9 - 1) < 0.03, (
                denominator,
                requested,
            )
            results = [
                (int(n), int(t))
                for n, k, t in changes
                if k == "RES" and int(n) >= frame
            ]
            assert results, watch[-1500:]
            # The HAL may transiently alternate with the previous exposure. Check
            # the settled value over a second, not one arbitrarily timed change.
            time.sleep(1)
            later = sh("cmd media.camera watch dump")
            changes = re.findall(
                r"f(\d+):(\d+)ns:\s+RES:android.sensor.exposureTime:\s*\[(\d+)", later
            )
            current = [(int(n), int(t)) for n, _, t in changes if int(n) >= frame]
            assert current, later[-1500:]
            bad = sum(
                b - a
                for (a, t), (b, _) in pairwise(current)
                if abs(t * denominator / 1e9 - 1) >= 0.03
            )
            print(
                "Camera2 shutter ns:",
                requested,
                "changes",
                current[-5:],
                "mismatched frame intervals",
                bad,
            )
            assert abs(current[-1][1] * denominator / 1e9 - 1) < 0.03, current[-5:]
            assert bad <= max(2, (current[-1][0] - frame) // 10), current[-10:]
        hit(u, chip(u, name))
        slider = ui()
        assert slider["Auto"][1] >= t, (name, list(slider))
        hit(slider, "Auto")
        u = ui()
        if not any(k.startswith(name + " ") for k in u):
            tap(1500, 750)
            u = ui()
        print("Reset:", chip(u, name))
        assert "auto" in chip(u, name), (name, chip(u, name))
        if name == "FOCUS":
            modes = re.findall(
                r"RES:android.control.afMode:\s*\[(\w+)",
                sh("cmd media.camera watch dump"),
            )
            assert modes and modes[-1] != "OFF", modes[-5:]
            print("Actual focus mode:", modes[-1])
    hit(u, chip(u, "MORE"))
    u = ui()
    hit(u, "Zoom pull")
    pull = ui()
    assert "Ease in curve" in pull and "Ease out curve" in pull, list(pull)
    sh("input keyevent BACK")
    return ui()


def gallery_aspect_replay(pid, rounds):
    """Exercise delayed memory pressure from large RAW filmstrip thumbnails."""
    players = sh(
        "cmd package query-activities --brief -a android.intent.action.VIEW "
        "-d content://media/external/video/media/1 -t video/mp4"
    )
    assert PKG not in players and "0 activities" not in players, players
    rows = sh(
        "content query --uri content://media/external/images/media --projection _id:_size "
        '--where "_display_name LIKE \'%.dng\' AND _size>67108864" --sort "_id DESC"'
    )
    raw = re.search(r"_id=(\d+)", rows)
    assert raw, "This regression requires a saved large DNG"
    uri = "content://media/external/images/media/" + raw.group(1)
    for i in range(rounds):
        opened = sh('date +"%m-%d %H:%M:%S.%3N"')
        sh(
            f"am start -W -n {PKG}/.gallery.ui.GalleryActivity -a android.intent.action.VIEW "
            f"-d {uri} -t image/x-adobe-dng"
        )
        time.sleep(3)
        assert "GalleryActivity" in sh("dumpsys window | grep mCurrentFocus")
        assert "Skipping Glide full DNG decode" in sh(
            f'logcat -d -T "{opened}" --pid={pid} -s ImageAdapter:D'
        ), "Large RAW page was not exercised"
        sh("input keyevent BACK")
        returned = time.monotonic()
        _, u = wait_for(lambda d: "Record video" in d or "Take photo" in d)
        if "Record video" in u:
            switch_mode(1080, "Take photo", "Video")
        u = switch_mode(804, "Record video", "Photo")
        for label, ratio in [("Full frame", 4 / 3), ("16:9", 16 / 9)]:
            start = sh('date +"%m-%d %H:%M:%S.%3N"')
            u = choose(u, "ASPECT", label)
            x, y, r, b = u["viewfinder_frame"]
            assert abs((r - x) / (b - y) - ratio) < 0.012
            log = sh(
                f'logcat -d -v epoch -T "{start}" --pid={pid} -s CaptureController:D'
            )
            begin = [
                float(l.split()[0]) for l in log.splitlines() if "BLACKOUT_TAP" in l
            ]
            end = [
                float(l.split()[0])
                for l in log.splitlines()
                if "Rendered preview frame" in l
            ]
            assert begin and end, "No preview restart timing: " + label
            ms = round((end[-1] - begin[0]) * 1000)
            print("Round", i + 1, label, chip(u, "RES"), "preview ms", ms)
            assert 0 < ms < 2000, (label, ms)
    # The original stall began ~28s after Back; exercise the camera past that point.
    while time.monotonic() - returned < 35:
        switch_mode(1080, "Take photo", "Video")
        switch_mode(804, "Record video", "Photo")


def concert_check(u):
    """PMA110, landscape, built-in Video with Concert Tripod pinned two slots above it."""
    assert "Record video" in u
    if "Camera ID: 4," not in sh(
        'dumpsys media.camera | grep -A2 "Active Camera Clients"'
    ):
        hit(u, "3x", 2)
        u = ui()
    assert "Camera ID: 4," in sh(
        'dumpsys media.camera | grep -A2 "Active Camera Clients"'
    )
    if "SHUTTER 1/120, manual" in u and "BITRATE 130 Mbit/s" in u:
        tap(3086, 1080, 2)
        assert "Record video" in ui()
    start = sh('date +"%m-%d %H:%M:%S.%3N"')
    tap(3086, 262, 3)
    u = ui()
    print(
        "Concert 3x:",
        [chip(u, k) for k in ("RES", "FPS", "BITRATE", "SHUTTER", "FOCUS", "ISO")],
    )
    assert "targetMode=saved:" in sh(
        f'logcat -d -T "{start}" -s HorizontalTimePicker:D'
    )
    assert "Camera ID: 4," in sh(
        'dumpsys media.camera | grep -A2 "Active Camera Clients"'
    )
    assert {
        "RES 7680x4320",
        "FPS 60 fps",
        "BITRATE 130 Mbit/s",
        "SHUTTER 1/120, manual",
        "STEADY Off",
    } <= u.keys()
    assert "auto" in chip(u, "ISO")
    clip(u, concert=True)


def recording_integrity(u, rounds, seconds):
    """Start from built-in Video, exercise the actual APV muxer then return to HEVC."""
    assert "Record video" in u
    if "STEADY Off" not in u:
        u = choose(u, "STEADY", "Off")
    if "RES 7680x4320" not in u:
        u = choose(u, "RES", "7680x4320")
    if "APV" not in chip(u, "CODEC"):
        u = choose(u, "CODEC", "APV")
    assert chip(u, "FPS") in ("FPS 30 fps", "FPS 60 fps"), list(u)
    for i in range(rounds):
        clip(u, integrity=True, seconds=seconds if i == 0 else 5)
        u = ui()
    u = choose(u, "CODEC", "H.265 10-bit")
    clip(u, integrity=True)


def check_safe_rates(u):
    hit(u, chip(u, "FPS"))
    menu = ui()
    rates = {int(m[1]) for key in menu if (m := re.match(r"^(\d+) fps$", key or ""))}
    assert 60 in rates and max(rates) == 60, list(menu)
    print("PMA110 FPS picker", sorted(rates))
    sh("input keyevent BACK")
    time.sleep(0.5)
    return ui()


def measured_edges(u):
    """Verify released CODEC and ASPECT UI, never the one-take override."""
    assert "Camera ID: 2," in sh(
        'dumpsys media.camera | grep -A2 "Active Camera Clients"'
    )
    if "STEADY Off" not in u:
        u = choose(u, "STEADY", "Off")
    if "RES 7680x4320" not in u:
        u = choose(u, "RES", "7680x4320")
    if "FPS 60 fps" not in u:
        u = choose(u, "FPS", "60")
    for resolution in ["7680x4320", "3840x2160"]:
        if resolution not in chip(u, "RES"):
            u = choose(u, "RES", resolution)
        u = choose(u, "CODEC", "APV HDR10 PQ")
        assert {
            "COLOR HDR10 PQ",
            "FPS 60 fps",
            "BITRATE 200 Mbit/s",
            "RES " + resolution,
        } <= u.keys(), list(u)
        if resolution == "3840x2160":
            u = check_safe_rates(u)
        clip(u, integrity=True)
        u = choose(ui(), "CODEC", "H.265 10-bit")
        assert "Main10 SDR" in chip(u, "COLOR"), list(u)
    u = choose(u, "ASPECT", "Full frame")
    assert {"RES 4080x3064", "FPS 60 fps"} <= u.keys(), list(u)
    x, y, r, b = u["viewfinder_frame"]
    assert abs((r - x) / (b - y) - 4 / 3) < 0.012
    clip(u, integrity=True)
    u = choose(ui(), "ASPECT", "16:9")
    assert {"RES 3840x2160", "FPS 60 fps"} <= u.keys(), list(u)
    clip(check_safe_rates(u), integrity=True)


def telephoto_edges(u):
    """Check 3x optical ownership and keep the unsupported 8K60 PQ request explicit."""
    if "Camera ID: 4," not in sh(
        'dumpsys media.camera | grep -A2 "Active Camera Clients"'
    ):
        hit(u, "3x", 2)
        u = ui()
    assert "Camera ID: 4," in sh(
        'dumpsys media.camera | grep -A2 "Active Camera Clients"'
    )
    if "STEADY Off" not in u:
        u = choose(u, "STEADY", "Off")
    if "RES 3840x2160" not in u:
        u = choose(u, "RES", "3840x2160")
    if "FPS 60 fps" not in u:
        u = choose(u, "FPS", "60")
    u = choose(u, "CODEC", "APV HDR10 PQ")
    assert {"RES 3840x2160", "COLOR HDR10 PQ", "FPS 60 fps"} <= u.keys(), list(u)
    clip(u, integrity=True, seconds=18)
    u = choose(ui(), "CODEC", "APV SDR")
    u = choose(u, "RES", "7680x4320")
    assert "FPS 60 fps" in u and "APV" in chip(u, "CODEC"), list(u)
    clip(u, integrity=True, seconds=18)
    u = choose(ui(), "CODEC", "APV HDR10 PQ")
    assert {"RES 7680x4320", "COLOR HDR10 PQ", "FPS 30 fps"} <= u.keys(), list(u)
    clip(u, integrity=True)
    assert "Camera ID: 4," in sh(
        'dumpsys media.camera | grep -A2 "Active Camera Clients"'
    )
    u = choose(ui(), "CODEC", "H.265 10-bit")
    u = choose(u, "RES", "3840x2160")
    hit(u, "1x", 2)
    assert "Camera ID: 2," in sh(
        'dumpsys media.camera | grep -A2 "Active Camera Clients"'
    )


def zoom_recording(u):
    assert "Record video" in u and "1x" in u and "3x" in u
    assert "Camera ID: 2," in sh(
        'dumpsys media.camera | grep -A2 "Active Camera Clients"'
    )
    if "RES 3840x2160" not in u:
        u = choose(u, "RES", "3840x2160")
    if "FPS 60 fps" not in u:
        u = choose(u, "FPS", "60")
    assert "RES 3840x2160" in u and "FPS 60 fps" in u
    clip(u, integrity=True, zoom=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--matrix",
        action="store_true",
        help="Capture RAW and aspect test clips and exercise manual controls (leaves wheels auto)",
    )
    parser.add_argument(
        "--case",
        choices=[
            "photo",
            "video",
            "framing",
            "raw",
            "stress",
            "edges",
            "first",
            "gallery",
            "concert",
            "integrity",
            "zoom",
            "measured",
            "telephoto",
        ],
        help="Run a single matrix case from its starting mode",
    )
    parser.add_argument(
        "--silent",
        action="store_true",
        help="With --case edges, assert no dial vibrations (turn off dial haptics first)",
    )
    parser.add_argument(
        "--rounds",
        type=int,
        default=1,
        choices=range(1, 11),
        help="Repeat the stress case, recording one clip per round",
    )
    parser.add_argument(
        "--seconds",
        type=int,
        default=5,
        help="First APV integrity recording duration (5–300 seconds)",
    )
    args = parser.parse_args()
    if not 5 <= args.seconds <= 300:
        parser.error("--seconds must be between 5 and 300")
    with open("/tmp/oppo-device.lock", "a") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        with tempfile.TemporaryFile() as trace:
            verify(args, trace)


def verify(args, trace):
    if not __debug__:
        raise RuntimeError("Cannot verify with Python assertions disabled")
    assert sh("getprop ro.product.model") == "PMA110"
    for _ in range(12):
        if "Active Camera Clients:\n[]" in sh(
            'dumpsys media.camera | grep -A1 "Active Camera Clients"'
        ):
            break
        time.sleep(0.25)
    else:
        raise RuntimeError("Handset camera still in use")
    assert not sh('dumpsys audio | grep -Ei "source:.*active:true" || true')
    start = sh('date +"%m-%d %H:%M:%S.000"')
    watch = args.matrix or args.case in ("photo", "video", "concert", "zoom")
    if watch:
        print(
            sh(
                f"cmd media.camera watch start -m android.sensor.exposureTime,android.control.aePriorityMode,android.control.afMode,android.control.zoomRatio -c {PKG}"
            )
        )
    # Keep diagnostics across logcat ring wrap and process restarts. Only retain on failure.
    logger = sp.Popen(
        ADB
        + [
            "logcat",
            "-v",
            "threadtime",
            "-T",
            "1",
            "PhotonUserMsg:V",
            "CameraUIView:V",
            "CaptureController:D",
            "ApvRecorder:D",
            "AndroidRuntime:E",
            "ViewRootImpl:E",
            "ActivityManager:E",
            "vs.photoncamera:I",
            "*:E",
        ],
        stdout=trace,
    )
    try:
        sh("input keyevent KEYCODE_WAKEUP; sleep 0.5; wm dismiss-keyguard")
        # Keyguard dismissal is asynchronous. Launching too soon creates a secure
        # camera session in which the Settings button correctly requires unlock.
        for _ in range(20):
            if "showing=true" not in sh(
                "dumpsys window policy | grep 'showing=' || true"
            ):
                break
            time.sleep(0.1)
        else:
            raise RuntimeError("Unlock the test handset before running the UI suite")
        t0 = time.monotonic()
        sh(f"am start -W -n {PKG}/.ui.camera.CameraActivity")
        _, u = wait_for(lambda d: "Take photo" in d or "Record video" in d, 8.0)
        original_pid = sh(f"pidof {PKG}")
        assert u["textureHolder"][2:] == [3168, 1440], "Use landscape on PMA110"
        print(
            f"[PASS] Launch observed (including UI dump) in {(time.monotonic() - t0) * 1000:.0f} ms"
        )
        if args.case:
            photo = args.case in ("photo", "raw")
            if args.case == "telephoto":
                telephoto_edges(u)
                assert original_pid == sh(f"pidof {PKG}")
                check_logs(start, original_pid)
                return
            if args.case == "measured":
                measured_edges(u)
                assert original_pid == sh(f"pidof {PKG}")
                check_logs(start, original_pid)
                return
            if args.case == "integrity":
                recording_integrity(u, args.rounds, args.seconds)
                assert original_pid == sh(f"pidof {PKG}")
                check_logs(start, original_pid)
                return
            if args.case == "zoom":
                zoom_recording(u)
                assert original_pid == sh(f"pidof {PKG}")
                check_logs(start, original_pid)
                return
            if args.case == "concert":
                concert_check(u)
                assert original_pid == sh(f"pidof {PKG}")
                check_logs(start, original_pid)
                return
            if args.case == "gallery":
                gallery_aspect_replay(original_pid, args.rounds)
                assert original_pid == sh(f"pidof {PKG}")
                check_logs(start, original_pid)
                return
            if args.case == "first":
                if "Take photo" in u:
                    u = switch_mode(804, "Record video", "Still")
                for _ in range(args.rounds):
                    u = switch_mode(1080, "Take photo", "Video")
                    u = switch_mode(804, "Record video", "Photo")
                    clip(u, adjust_iso=True)
                    sh("input keyevent HOME")
                    time.sleep(1)
                    sh(f"am start -W -n {PKG}/.ui.camera.CameraActivity")
                    _, u = wait_for(lambda d: "Record video" in d)
                assert original_pid == sh(f"pidof {PKG}")
                check_logs(start, original_pid)
                return
            if photo != ("Take photo" in u):
                tap(3085, 1080 if photo else 804, 1.5)
                u = ui()
            assert ("Take photo" if photo else "Record video") in u, list(u)
            if args.case == "framing":
                framing(u)
            elif args.case == "raw":
                raw_shot(photo_aspect(u))
            elif args.case == "stress":
                stress(u, args.rounds, original_pid)
            elif args.case == "edges":
                wheel_edges(u, args.silent)
                wheel_edges(switch_mode(1080, "Take photo", "Video"), args.silent)
                switch_mode(804, "Record video", "Photo")
            else:
                controls(u)
            assert original_pid == sh(f"pidof {PKG}")
            check_logs(start, original_pid)
            return

        # Measure Video <-> Photo <-> Night mode switch latency
        if "Take photo" in u:
            u = switch_mode(804, "Record video", "Still")

        u = switch_mode(1080, "Take photo", "Video")
        print("[PASS] Video -> Photo", chip(u, "RES"), chip(u, "FORMAT"))
        if args.matrix:
            u = controls(u)
            raw_shot(photo_aspect(u))

        u = switch_mode(804, "Record video", "Photo")
        u = switch_mode(1350, "Take photo", "Video")
        u = switch_mode(804, "Record video", "Night")
        if args.matrix:
            u = framing(u)
            u = controls(u)

        # Flip all STEADY stages on 1x
        tap(2538, 725, 1.5)
        for mode in (
            "Off",
            "OIS only",
            "Standard",
            "Super steady",
            "Horizon lock",
            "Standard",
        ):
            u = choose(ui(), "STEADY", mode)
        print("[PASS] All 5 STEADY modes cycled cleanly")

        # Open gallery preview and return
        u = ui()
        gb = u["gallery_image_button"]
        tap((gb[0] + gb[2]) // 2, (gb[1] + gb[3]) // 2, 2.5)
        focus = sh("dumpsys window | grep mCurrentFocus")
        assert (
            "Application Not Responding" not in focus
            and "CameraActivity" not in focus
            and "Window{" in focus
        ), focus
        sh("input keyevent BACK")
        time.sleep(1.5)
        assert "CameraActivity" in sh("dumpsys window | grep mCurrentFocus")
        print(f"[PASS] Gallery button opened viewer ({focus}) and returned without ANR")

        # Assert ZERO PhotonCamera crashes, ANRs, OOMs, red restore errors, or Glide GC stalls
        pid = sh(f"pidof {PKG} || true")
        assert pid.isdigit() and pid == original_pid, (
            "PhotonCamera process died or restarted!"
        )
        check_logs(start, pid)
    finally:
        import sys

        failed = sys.exc_info()[0] is not None
        if logger.poll() is not None:
            print("Unexpected end of device log stream:", logger.returncode)
        logger.terminate()
        logger.wait(timeout=5)
        trace.seek(0)
        lines = trace.read().decode(errors="replace").splitlines()
        pid = locals().get("original_pid", "")
        evidence = [
            l
            for l in lines
            if (pid and f" {pid} " in l)
            or PKG in l
            or ("FuseDaemon" in l and "OutOfMemoryError" in l)
        ]
        if args.case == "gallery":
            errors_from_glide = [
                l for l in evidence if "osvelte_pgalloc" in l and "glide-source-th" in l
            ]
            if errors_from_glide:
                print("Glide allocation diagnostics:", errors_from_glide[-1])
        errors = [l for l in evidence if ERRORS.search(l) or f"ANR in {PKG}" in l]
        if not evidence:
            errors.append("No camera events in continuous log")
        if failed or errors:
            dest = pathlib.Path(tempfile.mkdtemp(prefix="photon-failure-"))
            (dest / "camera.log").write_text("\n".join(evidence))
            if PKG in sh("dumpsys window | grep mCurrentFocus || true"):
                (dest / "screen.png").write_bytes(adb("exec-out", "screencap", "-p"))
            print("Failure evidence:", dest, errors[:5])
        if watch:
            sh("cmd media.camera watch stop")
        sh("input keyevent KEYCODE_HOME; input keyevent KEYCODE_SLEEP")
        if not failed and errors:
            raise AssertionError(errors[:5])


def check_logs(start, pid):
    assert not sh(
        f'logcat -d -T "{start}" -s ActivityManager:E | grep "ANR in {PKG}" || true'
    )
    log = sh(
        f'logcat -d -T "{start}" --pid={pid} | grep -iE "FATAL EXCEPTION|OutOfMemoryError|Cannot restore saved mode|Saved settings unavailable|glide-source-th|Waiting for a blocking GC Alloc|ImageSavingError|unavailable on this route|onConfigureFailed" || true'
    )
    if log:
        raise AssertionError(f"Forbidden PhotonCamera log entries:\n{log}")
    print(f"[PASS] No app errors detected in retained log (pid={pid})")


if __name__ == "__main__":
    main()
