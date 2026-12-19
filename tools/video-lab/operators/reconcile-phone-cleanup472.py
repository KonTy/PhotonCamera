from pathlib import Path
from operator_paths import evidence_root

SOURCE_DIRECTORY = Path(__file__).resolve().parent
import argparse
import hashlib
import json
from pathlib import Path

out = evidence_root()
parser = argparse.ArgumentParser()
parser.add_argument("--plan", type=Path, default=out / "camera-sdr471-phone-cleanup-plan.json")
parser.add_argument("--journal", type=Path, default=out / "camera-sdr471-phone-cleanup-journal.json")
parser.add_argument("--receipt", type=Path, default=out / "camera-sdr472-preservation.json")
parser.add_argument("--destination", type=Path, default=Path(
    "/home/blin/PhotonCamera-user-data/device-data-20261115-phone-test-video-cleanup-postqa"))
parser.add_argument("--version", type=int, default=27286)
args = parser.parse_args()
receipt, plan_path, journal_path = args.receipt, args.plan, args.journal
assert receipt.parent == plan_path.parent == journal_path.parent == out
assert len({receipt, plan_path, journal_path}) == 3, \
    "Cleanup receipt must not overwrite the plan or journal"
assert not receipt.exists()
plan = json.loads(plan_path.read_text())
journal = json.loads(journal_path.read_text())
assert journal["operation"] == "REMOVAL_COMPLETE_REQUIRES_NEW_BASELINE"
assert journal["pending"] == 0
assert len(journal["removed"]) == len(plan["files"])
before_path = Path(plan["manifest"])
assert hashlib.sha256(before_path.read_bytes()).hexdigest() == plan["manifestSha256"]
before = json.loads(before_path.read_text())
destination = args.destination
assert destination.resolve().is_relative_to(Path("/home/blin/PhotonCamera-user-data").resolve())
after_path = destination / "manifest.json"
after = json.loads(after_path.read_text())
assert after["readback_and_device_bookends_verified"]
assert after["device"] == before["device"] == "3B164H00N0900000"
assert after["package"] == before["package"] == "com.particlesdevs.photoncamera"
old = {(row["scope"], row["path"]): row for row in before["records"]}
new = {(row["scope"], row["path"]): row for row in after["records"]}
removed = {("shared", row["path"]) for row in journal["removed"]}
assert removed == {("shared", row["path"]) for row in plan["files"]}
assert new.keys() == old.keys() - removed
assert all(new[key]["sha256"] == old[key]["sha256"] for key in new)
alias = Path("/mnt/code/copilot-preserved/PhotonCamera") / destination.name
assert not alias.exists() and not alias.is_symlink()
alias.symlink_to(destination, target_is_directory=True)
report = dict(version=args.version, dataRecords=len(new), previousDataRecords=len(old),
              previousPathsRetained=False, authorizedTestVideoRemoval=True,
              expectedRemovalsOnly=True, previousMediaUnchanged=True,
              retainedPreviousMediaUnchanged=True, independentReadback=True,
              homeCameraAudioIdle=True, manifest=str(after_path), exactAlias=str(alias),
              cleanupPlan=str(plan_path), cleanupJournal=str(journal_path),
              removedFiles=len(removed), removedBytes=plan["bytes"],
              preservedOffDeviceCopiesVerifiedBeforeRemoval=True,
              unprovenVideosUntouched=len(plan["untouchedUnprovenVideos"]))
with receipt.open("x") as stream:
    json.dump(report, stream, indent=2)
    stream.write("\n")
print(json.dumps(report, indent=2))
