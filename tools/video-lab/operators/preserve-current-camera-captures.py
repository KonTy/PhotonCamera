from pathlib import Path
from operator_paths import evidence_root

SOURCE_DIRECTORY = Path(__file__).resolve().parent
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shlex
import subprocess
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from report_io import write_json


parser = argparse.ArgumentParser()
parser.add_argument("--version", type=int, default=27266)
parser.add_argument("--previous-manifest", type=Path, required=True)
parser.add_argument("--destination", type=Path, required=True)
parser.add_argument("--alias", type=Path, required=True)
parser.add_argument("--receipt", type=Path, required=True)
parser.add_argument("--expected-cases", type=int, default=24)
source = parser.add_mutually_exclusive_group(required=True)
source.add_argument("--batch", type=Path)
source.add_argument("--capture", type=Path)
source.add_argument("--ui-only-receipt", type=Path)
args = parser.parse_args()
out = evidence_root()
assert args.receipt.is_relative_to(out) and not args.receipt.exists()
assert args.destination.is_relative_to(Path("/home/blin/PhotonCamera-user-data"))
assert args.alias.parent == Path("/mnt/code/copilot-preserved/PhotonCamera")
assert not args.alias.exists() and not args.alias.is_symlink()
assert not args.destination.exists()
previous = json.loads(args.previous_manifest.read_text())
assert previous["readback_and_device_bookends_verified"]
assert previous["device"] == "3B164H00N0900000"
assert previous["package"] == "com.particlesdevs.photoncamera"
outputs = []
if args.batch:
    batch = json.loads(args.batch.read_text())
    assert batch["result"] == "ALL_ENDPOINTS_ATTEMPTED_WITH_ORIGINAL_OUTCOMES_RETAINED"
    assert batch["normalSettingsRestored"] and batch["homeCameraAudioIdle"]
    assert len(batch["cases"]) == args.expected_cases and args.expected_cases > 0
    for case in batch["cases"]:
        matrix = json.loads(Path(case["matrix"]).read_text())
        for recording in matrix["cases"]:
            outputs.extend(recording.get("capture", {}).get("newOutputs", []))
elif args.capture:
    capture = json.loads(args.capture.read_text())
    outputs = capture["newOutputs"]
    assert outputs
else:
    policy = json.loads(args.ui_only_receipt.read_text())
    assert policy["version"] == args.version
    assert policy["result"] == "ACTUAL_FN_ROW_POLICY_PASS_NO_CAPTURE"
    assert policy["noRecordingAttempted"] and policy["normalSettingsRestored"]
    assert policy["homeCameraAudioIdle"]
adb = ["/home/blin/Android/Sdk/platform-tools/adb", "-s", "3B164H00N0900000"]


def device(*argv):
    return subprocess.check_output(adb + ["shell", shlex.join(argv)], text=True, timeout=40)


assert "versionCode=" + str(args.version) + " " in device("dumpsys", "package", previous["package"])
assert "Active Camera Clients:\n[]" in device("dumpsys", "media.camera")
assert re.search(r"^\s*Inputs \(0\):\s*$", device("dumpsys", "media.audio_policy"), re.M)
for volume in ("/", "/mnt/code"):
    stat = os.statvfs(volume)
    assert stat.f_bavail * stat.f_frsize >= 25 * 1024**3
objects = args.destination / "objects"
objects.mkdir(parents=True, exist_ok=False)
for entry in outputs:
    if not entry["transferred"]:
        continue
    original = Path(entry["localPath"])
    assert original.is_relative_to(out)
    with original.open("rb") as stream:
        digest = hashlib.file_digest(stream, "sha256").hexdigest()
    assert digest == entry["sha256"]
    target = objects / digest
    if not target.exists():
        os.link(original, target)
print("Verified and hard-linked fresh capture objects; every original retained", flush=True)
command = ["python3", "-B", str(SOURCE_DIRECTORY / "preserve-camera-data.py"),
           "--destination", str(args.destination)]
subprocess.run(command, check=True, timeout=600)
subprocess.run(command + ["--verify"], check=True, timeout=600)
current_path = args.destination / "manifest.json"
current = json.loads(current_path.read_text())
before = {(entry["scope"], entry["path"]): entry for entry in previous["records"]}
after = {(entry["scope"], entry["path"]): entry for entry in current["records"]}
if args.ui_only_receipt:
    assert not [key for key in after.keys() - before.keys()
                if key[0] == "shared" and Path(key[1]).suffix.lower()
                in (".mp4", ".mcraw", ".mkv", ".mov")], "UI-only check unexpectedly created video"
assert before.keys() <= after.keys(), "A preceding user-data path disappeared"
changed = [key for key, entry in before.items()
           if entry["sha256"] != after[key]["sha256"]]
assert not [key for key in changed
            if key[0] == "shared" and "/PhotonLog/" not in key[1]]
for entry in outputs:
    key = ("shared", str(Path(entry["devicePath"]).relative_to("/sdcard")))
    assert key in after
    if entry["transferred"]:
        assert after[key]["sha256"] == entry["sha256"]
assert "Active Camera Clients:\n[]" in device("dumpsys", "media.camera")
assert re.search(r"^\s*Inputs \(0\):\s*$", device("dumpsys", "media.audio_policy"), re.M)
args.alias.symlink_to(args.destination, target_is_directory=True)
assert args.alias.resolve() == args.destination.resolve()
report = {
    "version": args.version, "dataRecords": len(after), "previousDataRecords": len(before),
    "previousPathsRetained": True, "previousMediaUnchanged": True,
    "newCaptureObjectsHashMatch": True, "independentReadback": True,
    "manifest": str(current_path), "exactAlias": str(args.alias),
    "changedPreviousPaths": [list(key) for key in changed],
    "newPaths": [list(key) for key in after.keys() - before.keys()],
    "homeCameraAudioIdle": True,
}
write_json(args.receipt, report)
print(json.dumps(report, indent=2), flush=True)
