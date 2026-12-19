from pathlib import Path
from operator_paths import (
    OperatorOwnershipLost,
    OperatorRunOwnership,
    run_owned_subprocess,
)

SOURCE_DIRECTORY = Path(__file__).resolve().parent
import argparse
import ast
import os
import re
import shlex
import subprocess
import time


parser = argparse.ArgumentParser()
parser.add_argument("--version", type=int, required=True)
parser.add_argument("--input", choices=("rgb10", "p210"), required=True)
parser.add_argument("--seconds", type=int, default=3)
parser.add_argument("--output", type=Path, required=True)
args = parser.parse_args()
assert 3 <= args.seconds <= 60 and not args.output.exists()
ownership = OperatorRunOwnership.from_environment().install_cancellation_handlers()
adb = ["/home/blin/Android/Sdk/platform-tools/adb", "-s", "3B164H00N0900000"]
package = "com.particlesdevs.photoncamera"
env = ownership.export_environment(
    dict(os.environ, PATH="/home/blin/Android/Sdk/platform-tools:" + os.environ["PATH"]))


def device(*argv):
    return run_owned_subprocess(
        ownership, adb + ["shell", shlex.join(argv)],
        operation="APV device command", timeout=40, check=True,
        text=True, stdout=subprocess.PIPE).stdout


assert ("versionCode=" + str(args.version) + " ") in device(
    "dumpsys", "package", package)
assert "Active Camera Clients:\n[]" in device("dumpsys", "media.camera")
assert re.search(r"^\s*Inputs \(0\):\s*$",
                 device("dumpsys", "media.audio_policy"), re.M)
battery = device("dumpsys", "battery")
assert int(re.search(r"^\s*level:\s*(\d+)", battery, re.M)[1]) >= 30
assert int(re.search(r"^\s*temperature:\s*(\d+)", battery, re.M)[1]) < 400
for path in ("/", "/mnt/code"):
    assert os.statvfs(path).f_bavail * os.statvfs(path).f_frsize >= 25 * 1024**3

cleanup_owned = False
try:
    print(device("am", "start", "-W", "-n", package + "/.ui.SplashActivity"),
          flush=True)
    cleanup_owned = True
    text = run_owned_subprocess(
        ownership, ["python3", "-B", str(SOURCE_DIRECTORY / "camera-ui.py")],
        operation="APV UI observer child", timeout=40, check=True,
        env=env, text=True, stdout=subprocess.PIPE).stdout
    args.output.with_name(args.output.name + "-before.txt").write_text(text)
    rows = [ast.literal_eval(line) for line in text.splitlines() if line.startswith("{")]
    hud = [row["text"] for row in rows
           if row.get("resource-id") == package + ":id/capture_configuration_hud"]
    assert len(hud) == 1 and "30 fps" in hud[0] and " input " in hud[0]
    completed = run_owned_subprocess(ownership, [
        "python3", "-B", "tools/video-lab/record.py", "--adb", adb[0],
        "--serial", "3B164H00N0900000", "--ui-helper", str(SOURCE_DIRECTORY / "camera-ui.py"),
        "--output", str(args.output), "--expected-hud", hud[0], "--container", "apv",
        "--apv-input", args.input, "--seconds", str(args.seconds),
    ], operation="APV record operator child", timeout=240, env=env)
    print("Canonical APV control exit:", completed.returncode, flush=True)
except (KeyboardInterrupt, subprocess.TimeoutExpired, OperatorOwnershipLost) as error:
    ownership.revoke(
        "APV operator interrupted or revoked: " + type(error).__name__)
    raise
finally:
    if cleanup_owned and ownership.active:
        print(device("input", "keyevent", "KEYCODE_HOME"), flush=True)
        for _ in range(30):
            camera = device("dumpsys", "media.camera")
            audio = device("dumpsys", "media.audio_policy")
            if ("Active Camera Clients:\n[]" in camera
                    and re.search(r"^\s*Inputs \(0\):\s*$", audio, re.M)):
                break
            time.sleep(.5)
        else:
            raise RuntimeError("APV Home camera/audio retirement failed")
        args.output.with_name(
            args.output.name + "-retired-camera.txt").write_text(camera)
        args.output.with_name(
            args.output.name + "-retired-audio.txt").write_text(audio)
    else:
        ownership.revoke(
            "APV operator reservation ended before final device cleanup")
        args.output.with_name(
            args.output.name + "-restoration-pending.txt").write_text(
                "Ownership revoked or reservation expired; no device cleanup attempted.\n")
if ownership.active:
    print("Home camera/audio idle; original canonical capture receipt retained",
          flush=True)
raise SystemExit(completed.returncode)
