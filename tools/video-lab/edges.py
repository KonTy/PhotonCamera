"""Profile-derived regular-session matrix. Only explicitly requested cells run on a phone."""

import argparse
import csv
import fcntl
import itertools
import json
import re
import runpy
import shlex
import subprocess as sp
import tempfile
import time
from fractions import Fraction
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
UI = runpy.run_path(str(ROOT / "scripts/verify-photoncamera.py"))
PKG, sh, ui, hit, choose = (UI[k] for k in ("PKG", "sh", "ui", "hit", "choose"))
GATE = f"/sdcard/Android/data/{PKG}/files/lapse_segment_seconds"


def policy_for(profile):
    folder = ROOT / "app/video-profiles"
    return json.loads((folder / "default.json").read_text()) | json.loads(
        (folder / profile).read_text()
    )


def runnable(cases, policy):
    if not policy["brokenHighSpeed"]:
        return cases
    return [spec for spec in cases if int(spec.split(":")[1]) <= policy["regularMax"]]


def catalogue(profile):
    policy = policy_for(profile)
    sizes = list(dict.fromkeys(policy["sizes"] + policy["labSizes"]))
    for codec in ["apv", "hevc"]:
        for size, rate, color, mbps in itertools.product(
            sizes, policy["rates"], policy["colors"], policy["bitrates"]
        ):
            if codec == "apv" and color == "sdr8":
                continue
            for route in (
                ["preview", "recordOnly"]
                if color in ("hdr10", "hlg10")
                else ["preview"]
            ):
                yield f"{size}:{rate}:{codec}:{color}:{mbps}:{route}"


def ordered_cases(profile):
    """Visit the requested 200 Mbit/s boundaries across codecs before the interior.
    Parameter order here is test priority, never a device support declaration."""
    order = [
        ("7680x4320", 60),
        ("7680x4320", 30),
        ("7680x4320", 25),
        ("3840x2160", 120),
        ("3840x2160", 60),
        ("3840x2160", 30),
        ("3840x2160", 25),
    ]

    def rank(spec):
        size, fps, codec, color, mbps, route = spec.split(":")
        wh = list(map(int, size.split("x")))
        pair = (size, int(fps))
        edge = pair in order and color in ("hdr10", "sdr10") and int(mbps) == 200
        return (
            not edge,
            -int(mbps),
            codec != "apv",
            color != "hdr10",
            color != "sdr10",
            order.index(pair) if edge else -wh[0] * wh[1] * int(fps),
            route != "preview",
        )

    return sorted(catalogue(profile), key=rank)


def inspect(path, spec):
    size, rate, codec, color, mbps, _ = spec.split(":")
    rate = int(rate)
    probe = json.loads(
        sp.check_output(
            [
                "ffprobe",
                "-v",
                "error",
                "-show_streams",
                "-show_format",
                "-of",
                "json",
                path,
            ]
        )
    )
    (v,) = [t for t in probe["streams"] if t["codec_type"] == "video"]
    (a,) = [t for t in probe["streams"] if t["codec_type"] == "audio"]
    duration = float(v["duration"])
    fps = float(Fraction(v["avg_frame_rate"]))
    data = {
        "actualSize": f"{v['width']}x{v['height']}",
        "fps": round(fps, 3),
        "seconds": round(duration, 3),
        "codec": v["codec_name"],
        "format": v["pix_fmt"],
        "transfer": v.get("color_transfer", "unknown"),
        "primaries": v.get("color_primaries", "unknown"),
        "mbps": round(int(v.get("bit_rate", 0)) / 1e6, 2),
        "audio": a["codec_name"],
        "avStartMs": round((float(a["start_time"]) - float(v["start_time"])) * 1000, 2),
        "avDurationMs": round((float(a["duration"]) - duration) * 1000, 2),
    }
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
    periods = [b - a for a, b in itertools.pairwise(pts)]
    data.update(
        gaps=sum(dt > 1.5 / rate for dt in periods),
        maxGapMs=round(max(periods) * 1000, 2),
    )
    issues = []
    if data["actualSize"] != size or codec != data["codec"]:
        issues.append("route")
    expected = (
        "yuv422p10le"
        if codec == "apv"
        else "yuv420p"
        if color == "sdr8"
        else "yuv420p10le"
    )
    # FFmpeg's legacy yuvj name is full-range 8-bit 4:2:0, not a different chroma format.
    if data["format"].replace("yuvj420p", "yuv420p") != expected:
        issues.append("depth/chroma")
    transfer = {"hdr10": "smpte2084", "hlg10": "arib-std-b67"}.get(color)
    if transfer and (data["transfer"] != transfer or data["primaries"] != "bt2020"):
        issues.append("HDR tags")
    if not transfer and data["transfer"] in ("smpte2084", "arib-std-b67"):
        issues.append("unexpected HDR")
    if abs(fps - rate) > rate * 0.02:
        issues.append("rate")
    if (
        min(periods) <= 0
        or duration < 2
        or abs(data["avStartMs"]) > 150
        or abs(data["avDurationMs"]) > 350
        or abs(float(probe["format"]["duration"]) - duration) > 0.5
    ):
        issues.append("timeline")
    # Target is VBR. Keep the measured value separate from delivery and decoder checks.
    data["bitrateDeltaPct"] = round(100 * (data["mbps"] / int(mbps) - 1), 1)
    result = sp.run(
        [
            "ffmpeg",
            "-nostdin",
            "-hide_banner",
            "-nostats",
            "-xerror",
            "-i",
            path,
            "-map",
            "0:v:0",
            "-map",
            "0:a:0",
            "-vf",
            "blackdetect=d=0.25:pic_th=0.99:pix_th=0.04",
            "-af",
            "volumedetect",
            "-fps_mode",
            "passthrough",
            "-enc_time_base:v",
            "demux",
            "-f",
            "null",
            "-",
        ],
        capture_output=True,
        text=True,
        timeout=3600,
        check=False,
    )
    if result.returncode:
        issues.append("decode")
    spans = re.findall(r"black_duration:([\d.eE+-]+)", result.stderr)
    data["blackSeconds"] = sum(map(float, spans))
    if spans:
        issues.append("black picture")
    peak = re.search(r"max_volume: ([-.0-9]+) dB", result.stderr)
    if not peak or float(peak[1]) <= -90:
        issues.append("audio")
    data["status"] = ", ".join(issues) or (
        "timing gaps" if data["gaps"] else "short pass"
    )
    return data


def clients():
    return sh('dumpsys media.camera | grep -A2 "Active Camera Clients"')


def service():
    value = sh("pidof vendor.qti.camera.provider-service_64")
    assert value.isdigit(), value
    return value


def conditions():
    thermal = sh('dumpsys thermalservice | grep "^Thermal Status:"')
    assert thermal.endswith(": 0"), thermal
    battery = sh("dumpsys battery")
    temp = int(re.search(r"temperature: (\d+)", battery)[1])
    assert temp < 400 and int(re.search(r"level: (\d+)", battery)[1]) > 30, battery
    assert int(sh("df -k /sdcard").splitlines()[-1].split()[3]) > 30 * 1024**2, (
        "storage reserve"
    )
    return temp


def take(spec, button, pid, seconds, cam, provider):
    assert sh("pidof " + PKG) == pid and f"Camera ID: {cam}," in clients()
    assert PKG + "/" in sh("dumpsys window | grep mCurrentFocus")
    assert provider == service()
    data = {"case": spec, "camera": cam, "tempTenths": conditions()}
    before = set(sh("ls /sdcard/DCIM/Camera/*.mp4").splitlines())
    start = sh('date +"%m-%d %H:%M:%S.%3N"')
    command = f"am broadcast -n {PKG}/.ui.camera.DebugProbeReceiver -a {PKG}.DEBUG_PROBE --es trial {shlex.quote(spec)}"
    reply = sh(command)
    assert "armed:" + spec in reply, reply
    hit(button, "Record video", 2)
    # Long takes rotate the log buffer: keep the start evidence while it is there.
    opening = sh(
        f'logcat -d -T "{start}" --pid={pid} -s CaptureController:D ApvRecorder:D VideoLab:W PhotonUserMsg:W'
    )
    time.sleep(seconds - 2)

    def logs():
        return (
            opening
            + "\n"
            + sh(
                f'logcat -d -T "{start}" --pid={pid} -s CaptureController:D ApvRecorder:D VideoLab:W PhotonUserMsg:W'
            )
        )

    text = logs()
    active = (
        "rec start" in (last := sh(f"dumpsys audio | grep {PKG} | tail -1"))
        or "rec update" in last
    )
    if active:
        assert (
            PKG in sh("dumpsys window | grep mCurrentFocus")
            and sh("pidof " + PKG) == pid
        )
        hit(button, "Record video", 2)
        # Older builds show an entry dialog over the recorder-only view. A tap
        # outside that dialog dismisses it. Retry Stop only for the same audio owner.
        if (
            spec.endswith(":recordOnly")
            and last == sh(f"dumpsys audio | grep {PKG} | tail -1")
            and "Finishing video attempt" not in logs()
            and PKG in sh("dumpsys window | grep mCurrentFocus")
        ):
            hit(button, "Record video", 2)
    text = logs()
    assert "VIDEO_TRIAL request" in text, text[-650:]
    if provider != sh("pidof vendor.qti.camera.provider-service_64"):
        data.update(status="provider lost", previewRestored=False, evidence=[spec])
        return data
    assert sh("pidof " + PKG) == pid
    assert "rec stop" in sh(f"dumpsys audio | grep {PKG} | tail -1"), (
        "audio still active"
    )
    data["previewRestored"] = f"Camera ID: {cam}," in clients()
    new = set(sh("ls /sdcard/DCIM/Camera/*.mp4").splitlines()) - before
    assert len(new) <= 1, new
    data["evidence"] = [
        l.split(": ", 1)[-1][:240]
        for l in text.splitlines()
        if any(
            k in l
            for k in (
                "VIDEO_TRIAL request",
                "EXPERIMENTAL_VIDEO_LAB exact",
                "APV recorder prepared",
                "MP4_TIMELINE",
                "ApvRecorder: stopped",
                "PhotonUserMsg",
                "video HDR dynamic range",
                "Exception:",
            )
        )
    ][-10:]
    if not active or not new or "MP4_TIMELINE_OK" not in text:
        data["status"] = "not finalized" if active else "start rejected"
        return data
    remote = new.pop()
    assert re.fullmatch(r"/sdcard/DCIM/Camera/VID_[\w-]+\.mp4", remote)
    data["file"] = Path(remote).name
    assert "MP4_TIMELINE_OK " + data["file"] in text, text[-900:]
    cadence = re.search(r"VIDEO_LAB_CADENCE .*", text)
    if cadence:
        metrics = dict(re.findall(r"(\w+)=(\d+)", cadence[0]))
        if int(metrics.get("sensor_span_ns", 0)) > 0:
            data["sensorFps"] = round(
                (int(metrics["active_frames"]) - 1)
                * 1e9
                / int(metrics["sensor_span_ns"]),
                3,
            )
        data["bufferLosses"] = int(metrics.get("active_buffer_losses", 0))
    with tempfile.TemporaryDirectory() as tmp:
        path = Path(tmp) / "trial.mp4"
        UI["adb"]("pull", remote, str(path))
        data.update(inspect(path, spec))
        if data.get("bufferLosses", 0) and data["status"] == "short pass":
            data["status"] = "buffer losses"
    return data


def remaining(cases, reports, camera):
    done = set()
    for path in reports:
        with path.open(newline="") as source:
            for row in csv.DictReader(source):
                if row["camera"] == camera and row["status"] != "untested":
                    done.add(
                        ":".join(
                            row[k]
                            for k in (
                                "size",
                                "fpsRequested",
                                "codecRequested",
                                "color",
                                "mbpsRequested",
                                "route",
                            )
                        )
                    )
    return [case for case in cases if case not in done]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--profile", default="find-x9-ultra.json")
    parser.add_argument("--plan", type=Path)
    parser.add_argument("--results", type=Path)
    parser.add_argument("--camera", default="2")
    parser.add_argument(
        "--lens", help="UI lens label to select before verifying the physical camera ID"
    )
    parser.add_argument("--seconds", type=int, default=6, choices=range(4, 601))
    parser.add_argument(
        "--covered",
        type=Path,
        action="append",
        default=[],
        help="Skip attempted tuples for this lens in a prior edge_report CSV",
    )
    parser.add_argument(
        "--next",
        type=int,
        choices=range(1, 33),
        help="Run a bounded batch of untested rows in edge order",
    )
    parser.add_argument("cases", nargs="*")
    args = parser.parse_args()
    if not __debug__:
        raise RuntimeError("This operator requires Python assertions")
    cases = ordered_cases(args.profile)
    # The operator targets PMA110 even if a different candidate grid is supplied.
    safe = runnable(cases, policy_for("find-x9-ultra.json"))
    if set(args.cases) - set(safe):
        parser.error(
            "Unknown or unsafe trial: high-speed requests can crash the provider"
        )
    if args.next:
        if args.cases:
            parser.error("Use either --next or explicit cells")
        args.cases = remaining(safe, args.covered, args.camera)[: args.next]
    if args.plan:
        with args.plan.open("x") as file:
            out = csv.writer(file)
            out.writerow(["size", "fps", "codec", "color", "mbps", "route", "status"])
            for spec in cases:
                out.writerow(spec.split(":") + ["untested"])
        print(len(cases), "candidate combinations per lens")
    if not args.cases:
        return
    assert args.results and set(args.cases) <= set(cases) and args.camera.isdigit()
    with open("/tmp/oppo-device.lock", "a") as lock, args.results.open("x") as results:
        fcntl.flock(lock, fcntl.LOCK_EX)
        assert (
            sh("getprop ro.product.model") == "PMA110"
            and "Active Camera Clients:\n[]" in clients()
        )
        assert not sh('dumpsys audio | grep -Ei "source:.*active:true" || true')
        conditions()
        provider = service()
        sh("input keyevent WAKEUP; sleep .5; wm dismiss-keyguard")
        time.sleep(0.7)
        assert "showing=true" not in sh("dumpsys window policy | grep showing= || true")
        sh(f"am start -W -n {PKG}/.ui.camera.CameraActivity")
        time.sleep(1)
        u = ui()
        if args.lens and f"Camera ID: {args.camera}," not in clients():
            assert (
                "Record video" in u
                and args.lens in u
                and re.fullmatch(r"[0-9.]+x", args.lens)
            )
            hit(u, args.lens, 2)
            u = ui()
        assert "Record video" in u and f"Camera ID: {args.camera}," in clients(), (
            clients(),
            list(u),
        )
        if "STEADY Off" not in u:
            u = choose(u, "STEADY", "Off")
        pid = sh("pidof " + PKG)
        assert pid.isdigit()
        version = (
            sh(f"dumpsys package {PKG} | grep versionCode").splitlines()[0].split()[0]
        )
        gate = sh(f"set -C; echo 0 > {GATE} && stat -c %i {GATE}")
        assert gate.isdigit()
        try:
            for case in args.cases:
                print("Trial", case, flush=True)
                row = take(case, u, pid, args.seconds, args.camera, provider)
                row["version"] = version
                print(json.dumps(row), file=results, flush=True)
                print(
                    {k: v for k, v in row.items() if k not in ("file", "evidence")},
                    flush=True,
                )
                if not row["previewRestored"] or row["status"] in (
                    "not finalized",
                    "start rejected",
                ):
                    print(row["evidence"][-4:])
                    break
                if any(
                    issue in row["status"]
                    for issue in ("timeline", "decode", "black picture", "audio")
                ):
                    break
        finally:
            sh(
                f'if [ "$(stat -c %i {GATE})" = {gate} ] && [ "$(cat {GATE})" = 0 ]; then rm {GATE}; fi'
            )
            if PKG in sh("dumpsys window | grep mCurrentFocus") and "rec stop" in sh(
                f"dumpsys audio | grep {PKG} | tail -1"
            ):
                sh("input keyevent HOME; sleep 1; input keyevent SLEEP")


if __name__ == "__main__":
    main()
