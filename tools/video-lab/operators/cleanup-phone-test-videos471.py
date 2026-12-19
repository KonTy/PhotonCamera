from pathlib import Path
from operator_paths import evidence_root

SOURCE_DIRECTORY = Path(__file__).resolve().parent
import argparse
import hashlib
import json
from pathlib import Path, PurePosixPath
import re
import shlex
import subprocess
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from report_io import write_json


REMOVABLE_SUFFIXES = {".mp4", ".mcraw", ".flac", ".json", ".gcsv"}


def eligible_cleanup_output(record):
    return (record.get("scope") == "shared"
            and Path(record.get("path", "")).suffix.lower() in REMOVABLE_SUFFIXES)


out = evidence_root()
parser = argparse.ArgumentParser()
parser.add_argument("--apply", action="store_true")
parser.add_argument("--resume", action="store_true")
parser.add_argument("--baseline", type=Path, default=Path(
    "/home/blin/PhotonCamera-user-data/device-data-20261115-8k60-sdr10-200M-fn-sustained-postqa"))
parser.add_argument("--plan", type=Path, default=out / "camera-sdr471-phone-cleanup-plan.json")
parser.add_argument("--journal", type=Path, default=out / "camera-sdr471-phone-cleanup-journal.json")
args = parser.parse_args()
if args.resume:
    parser.error("Historical recovery is inert provenance, not a new cleanup grant")
assert not args.resume or args.apply
plan_path, journal_path, baseline = args.plan, args.journal, args.baseline
assert plan_path.parent == journal_path.parent == out and plan_path != journal_path, \
    "Cleanup plan and journal must be distinct session artifacts"
assert baseline.resolve().is_relative_to(Path("/home/blin/PhotonCamera-user-data").resolve())
if args.resume:
    assert (baseline == parser.get_default("baseline")
            and plan_path == parser.get_default("plan")
            and journal_path == parser.get_default("journal")), \
        "Historical first-deletion recovery is not authority to resume a different cleanup"
manifest = json.loads((baseline / "manifest.json").read_text())
assert manifest["readback_and_device_bookends_verified"]
assert manifest["device"] == "3B164H00N0900000"
assert manifest["package"] == "com.particlesdevs.photoncamera"
adb = ["/home/blin/Android/Sdk/platform-tools/adb", "-s", manifest["device"]]
package = manifest["package"]


def device(*argv):
    return subprocess.check_output(adb + ["shell", shlex.join(argv)], text=True, timeout=300)


def idle_foreground(activities, windows):
    launcher = any("com.android.launcher3/" in line and re.search(
        r"mResumedActivity=|Resumed:|ResumedActivity:|topResumedActivity=", line)
                   for line in activities.splitlines())
    keyguard_shade = re.search(
        r"mCurrentFocus=Window\{[^}\n]*\sNotificationShade\}",
        activities + "\n" + windows) is not None
    return launcher or keyguard_shade


def idle():
    assert device("getprop", "ro.serialno").strip() == manifest["device"]
    assert "Active Camera Clients:\n[]" in device("dumpsys", "media.camera")
    assert re.search(r"^\s*Inputs \(0\):\s*$", device("dumpsys", "media.audio_policy"), re.M)
    activities = device("dumpsys", "activity", "activities")
    windows = device("dumpsys", "window", "windows")
    assert idle_foreground(activities, windows), \
        "Cleanup requires launcher or exact SystemUI NotificationShade foreground"
    process = subprocess.run(adb + ["shell", "pidof", package], text=True, capture_output=True, timeout=30)
    assert process.returncode == 1 and not process.stdout.strip() and not process.stderr.strip(), \
        "Canonical process must have naturally retired before deleting test outputs"


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


videos = {r["path"]: r for r in manifest["records"] if eligible_cleanup_output(r)}
if not args.apply:
    assert not plan_path.exists()
    proofs = {}
    invalid_receipts = []
    for path in sorted(set(out.rglob("capture.json")) | set(out.glob("*.json"))):
        if path.stat().st_size > 2_000_000:
            continue
        try:
            capture = json.loads(path.read_text())
        except json.JSONDecodeError:
            invalid_receipts.append(str(path))
            continue
        if not isinstance(capture, dict) or capture.get("canonicalPackage") != package:
            continue
        for entry in capture.get("newOutputs", []):
            relative = entry.get("devicePath", "").removeprefix("/sdcard/")
            if (relative in videos and entry.get("sha256") == videos[relative]["sha256"]
                    and entry.get("transferred") is not False):
                p = PurePosixPath(relative)
                assert ".." not in p.parts and not p.is_absolute()
                if not (p.parent == PurePosixPath("DCIM/Camera")
                        or p.is_relative_to("DCIM/PhotonCamera/Raw")):
                    continue
                proofs[relative] = dict(videos[relative], captureReceipt=str(path),
                                        captureReceiptSha256=digest(path))
    idle()
    plan = dict(operation="DRY_RUN_ONLY", manifest=str(baseline / "manifest.json"),
                manifestSha256=digest(baseline / "manifest.json"),
                files=[proofs[key] for key in sorted(proofs)],
                untouchedUnprovenVideos=[videos[key] for key in sorted(videos.keys() - proofs.keys())],
                invalidReceiptsNotUsed=invalid_receipts)
    plan["bytes"] = sum(row["bytes"] for row in plan["files"])
    write_json(plan_path, plan)
    print(json.dumps({"dryRun": True, "provenFiles": len(proofs), "bytes": plan["bytes"],
                      "untouchedUnprovenVideos": len(plan["untouchedUnprovenVideos"])}), flush=True)
    raise SystemExit(0)

assert journal_path.exists() == args.resume, "Use explicit inspected recovery for an existing journal"
plan = json.loads(plan_path.read_text())
assert plan["operation"] == "DRY_RUN_ONLY" and plan["manifestSha256"] == digest(baseline / "manifest.json")
idle()
if args.resume:
    prior = json.loads(journal_path.read_text())
    assert prior["operation"] == "APPLYING" and prior["removed"] == [] and prior["pending"] == len(plan["files"])
    first = plan["files"][0]
    remote = "/sdcard/" + first["path"]
    assert subprocess.run(adb + ["shell", shlex.join(["test", "-e", remote])],
                          timeout=30).returncode == 1
    recovered_query = device("content", "query", "--uri", "content://media/external/video/media",
                             "--projection", "_id:_data", "--where",
                             "_data='/storage/emulated/0/" + first["path"] + "'")
    assert recovered_query.strip() == "No result found."
    recovery = Path("/home/blin/PhotonCamera-user-data/device-data-20261115-phone-test-video-cleanup-recovery")
    assert not recovery.exists(), "Inspect existing recovery snapshot instead of rerunning"
    command = ["python3", "-B", str(SOURCE_DIRECTORY / "preserve-camera-data.py"), "--destination", str(recovery)]
    subprocess.run(command, check=True, timeout=1200)
    subprocess.run(command + ["--verify"], check=True, timeout=1200)
    current = json.loads((recovery / "manifest.json").read_text())
    old_records = {(r["scope"], r["path"]): r["sha256"] for r in manifest["records"]}
    new_records = {(r["scope"], r["path"]): r["sha256"] for r in current["records"]}
    del old_records[("shared", first["path"])]
    assert current["readback_and_device_bookends_verified"] and new_records == old_records
    prior["removed"].append(dict(path=first["path"], sha256=first["sha256"],
                                 preserved_object=first["preserved_object"],
                                 mediaStoreId=None, recoveredAfterEmptyDeleteResponse=True))
    prior["pending"] -= 1
    prior["recoveryManifest"] = str(recovery / "manifest.json")
    prior["originalFailureLog"] = str(out / "camera-sdr471-phone-cleanup.log")
    write_json(journal_path, prior)
else:
    subprocess.run(["python3", "-B", str(SOURCE_DIRECTORY / "preserve-camera-data.py"), "--destination",
                    str(baseline), "--verify"], check=True, timeout=1200)
for row in plan["files"]:
    assert videos[row["path"]]["sha256"] == row["sha256"]
    assert digest(Path(row["captureReceipt"])) == row["captureReceiptSha256"]
    preserved = Path(row["preserved_object"])
    assert preserved.is_file() and preserved.stat().st_size == row["bytes"]
    assert digest(preserved) == row["sha256"]
idle()
media_text = device("content", "query", "--uri", "content://media/external/video/media",
                    "--projection", "_id:_data")
assert "Error" not in media_text and "Exception" not in media_text
media_rows = {}
for line in media_text.splitlines():
    match = re.fullmatch(r"Row: \d+ _id=(\d+), _data=(.+)", line)
    if match:
        media_rows[match[2]] = match[1]
    else:
        assert line == "No result found.", "Unexpected MediaStore inventory format"
journal = prior if args.resume else dict(operation="APPLYING", plan=str(plan_path),
                                        removed=[], pending=len(plan["files"]))
write_json(journal_path, journal)
for row in plan["files"]:
    if row["path"] in {removed["path"] for removed in journal["removed"]}:
        continue
    idle()
    remote = "/sdcard/" + row["path"]
    # Hash immediately before deletion, after the whole-data verification above.
    assert device("test", "-f", remote) == ""
    assert subprocess.run(adb + ["shell", shlex.join(["test", "-L", remote])],
                          timeout=30).returncode == 1
    assert device("sha256sum", remote).split()[0] == row["sha256"]
    alias = "/storage/emulated/0/" + row["path"]
    media_id = media_rows.get(alias) or media_rows.get(remote)
    if media_id:
        uri = "content://media/external/video/media/" + media_id
        actual = device("content", "query", "--uri", uri, "--projection", "_data")
        assert actual.strip() in ("Row: 0 _data=" + alias, "Row: 0 _data=" + remote)
        journal["inFlight"] = dict(path=row["path"], sha256=row["sha256"], mediaStoreId=media_id)
        write_json(journal_path, journal)
        deleted = device("content", "delete", "--uri", uri)
        assert deleted.strip() in ("", "Deleted 1 rows"), deleted
        assert device("content", "query", "--uri", uri, "--projection", "_data").strip() == "No result found."
    else:
        journal["inFlight"] = dict(path=row["path"], sha256=row["sha256"], mediaStoreId=None)
        write_json(journal_path, journal)
        device("rm", "--", remote)
    assert subprocess.run(adb + ["shell", shlex.join(["test", "-e", remote])],
                          timeout=30).returncode == 1
    journal["removed"].append(dict(path=row["path"], sha256=row["sha256"],
                                   preserved_object=row["preserved_object"], mediaStoreId=media_id))
    journal["pending"] -= 1
    journal.pop("inFlight")
    write_json(journal_path, journal)
    print("Removed verified test output", len(journal["removed"]), "/", len(plan["files"]), flush=True)
idle()
journal["operation"] = "REMOVAL_COMPLETE_REQUIRES_NEW_BASELINE"
write_json(journal_path, journal)
print(json.dumps({"removed": len(journal["removed"]), "bytes": plan["bytes"],
                  "unprovenVideosUntouched": len(plan["untouchedUnprovenVideos"])}), flush=True)
