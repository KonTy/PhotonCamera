from pathlib import Path
from pathlib import Path
from operator_paths import evidence_root

SOURCE_DIRECTORY = Path(__file__).resolve().parent
import argparse
import ast
import os
from pathlib import Path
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
out = SOURCE_DIRECTORY
adb = ["/home/blin/Android/Sdk/platform-tools/adb", "-s", "3B164H00N0900000"]
package = "com.particlesdevs.photoncamera"
env = dict(os.environ, PATH="/home/blin/Android/Sdk/platform-tools:" + os.environ["PATH"])


def device(*argv):
    return subprocess.check_output(adb + ["shell", shlex.join(argv)], text=True, timeout=40)


assert ("versionCode=" + str(args.version) + " ") in device("dumpsys", "package", package)
assert "Active Camera Clients:\n[]" in device("dumpsys", "media.camera")
assert re.search(r"^\s*Inputs \(0\):\s*$", device("dumpsys", "media.audio_policy"), re.M)
battery = device("dumpsys", "battery")
assert int(re.search(r"^\s*level:\s*(\d+)", battery, re.M)[1]) >= 30
assert int(re.search(r"^\s*temperature:\s*(\d+)", battery, re.M)[1]) < 400
for path in ("/", "/mnt/code"):
    assert os.statvfs(path).f_bavail * os.statvfs(path).f_frsize >= 25 * 1024**3
print(device("am", "start", "-W", "-n", package + "/.ui.SplashActivity"), flush=True)
try:
    text = subprocess.check_output(["python3", "-B", str(SOURCE_DIRECTORY / "camera-ui.py")],
                                   env=env, text=True, timeout=40)
    args.output.with_name(args.output.name + "-before.txt").write_text(text)
    rows = [ast.literal_eval(line) for line in text.splitlines() if line.startswith("{")]
    hud = [row["text"] for row in rows
           if row.get("resource-id") == package + ":id/capture_configuration_hud"]
    assert len(hud) == 1 and "30 fps" in hud[0] and " input " in hud[0]
    completed = subprocess.run([
        "python3", "-B", "tools/video-lab/record.py", "--adb", adb[0],
        "--serial", "3B164H00N0900000", "--ui-helper", str(SOURCE_DIRECTORY / "camera-ui.py"),
        "--output", str(args.output), "--expected-hud", hud[0], "--container", "apv",
        "--apv-input", args.input, "--seconds", str(args.seconds),
    ], env=env, timeout=240)
    print("Canonical APV control exit:", completed.returncode, flush=True)
finally:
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
    args.output.with_name(args.output.name + "-retired-camera.txt").write_text(camera)
    args.output.with_name(args.output.name + "-retired-audio.txt").write_text(audio)
print("Home camera/audio idle; original canonical capture receipt retained", flush=True)
raise SystemExit(completed.returncode)
