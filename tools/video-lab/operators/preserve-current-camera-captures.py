from pathlib import Path
from operator_paths import evidence_root

SOURCE_DIRECTORY = Path(__file__).resolve().parent
import argparse
import errno
import hashlib
import json
import os
from pathlib import Path
import re
import shlex
import shutil
import subprocess
import sys
import tempfile

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from report_io import write_json


def hash_file(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def materialize_capture_object(original, target, expected_sha256, linker=None):
    if linker is None:
        linker = os.link
    try:
        linker(original, target)
        method = "hard-link"
    except OSError as error:
        if error.errno != errno.EXDEV:
            raise
        with tempfile.NamedTemporaryFile(prefix=target.name + ".copying-",
                                         dir=target.parent, delete=False) as output:
            pending = Path(output.name)
            with original.open("rb") as source:
                shutil.copyfileobj(source, output)
        try:
            assert hash_file(pending) == expected_sha256, "Copied capture changed"
            linker(pending, target)
            method = "verified-copy"
        finally:
            pending.unlink(missing_ok=True)
    assert hash_file(target) == expected_sha256, "Preserved capture changed"
    return method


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
capture_objects = []
for entry in outputs:
    if not entry["transferred"]:
        continue
    original = Path(entry["localPath"])
    assert original.is_relative_to(out)
    digest = hash_file(original)
    assert digest == entry["sha256"]
    target = objects / digest
    method = "existing"
    if not target.exists():
        method = materialize_capture_object(original, target, digest)
    assert hash_file(target) == digest
    capture_objects.append({"original": str(original), "preserved": str(target),
                            "sha256": digest, "method": method})
print("Verified and materialized fresh capture objects; every original retained", flush=True)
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
    "captureObjects": capture_objects,
    "changedPreviousPaths": [list(key) for key in changed],
    "newPaths": [list(key) for key in after.keys() - before.keys()],
    "homeCameraAudioIdle": True,
}
write_json(args.receipt, report)
print(json.dumps(report, indent=2), flush=True)
