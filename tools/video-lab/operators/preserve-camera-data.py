import argparse
import hashlib
import json
import pathlib
import shlex
import subprocess
import tempfile

parser = argparse.ArgumentParser()
parser.add_argument("--verify", action="store_true")
parser.add_argument("--destination", type=pathlib.Path, required=True)
parser.add_argument("--package", choices=[
    "com.particlesdevs.photoncamera",
    "com.particlesdevs.photoncamera.eightkconfig",
    "com.particlesdevs.photoncamera.nighttest",
    "com.particlesdevs.photoncamera.videotest",
    "com.particlesdevs.photoncamera.nighttest.test",
    "com.particlesdevs.photoncamera.videotest.test",
], default="com.particlesdevs.photoncamera")
args = parser.parse_args()
ADB = ["/home/blin/Android/Sdk/platform-tools/adb", "-s", "3B164H00N0900000"]
PACKAGE = args.package
DEST = args.destination
BASE = pathlib.Path("/mnt/code/copilot-preserved/PhotonCamera")
STORES = [p / "objects" for p in BASE.glob("device-data-*") if p.is_dir()]
STORES += [
    pathlib.Path("/mnt/code/copilot-preserved/OPPO/user-data-20261107/objects"),
    pathlib.Path("/mnt/code/copilot-preserved/OPPO/supplemental-source-and-data-20261107/objects"),
]
SCOPES = {
    "private": ("run-as " + PACKAGE + " ", ".", ["files", "shared_prefs"]),
    "shared": ("", "/sdcard", ["DCIM/Camera", "DCIM/PhotonCamera", "Android/data/" + PACKAGE]),
}
private_only = PACKAGE != "com.particlesdevs.photoncamera"
if private_only:
    SCOPES = {"private": ("run-as " + PACKAGE + " ", ".", ["."])}


def inventory(scope):
    prefix, root, paths = SCOPES[scope]
    command = "find " + " ".join(shlex.quote(p) for p in paths) + " -type f -exec sha256sum '{}' +"
    if private_only:
        command = ("find . \\( -path ./cache -o -path ./code_cache -o -path ./app_dxmaker_cache \\)"
                   " -prune -o -type f -exec sha256sum '{}' +")
    command = prefix + "sh -c " + shlex.quote(command) if prefix else "cd " + shlex.quote(root) + " && " + command
    output = subprocess.check_output(ADB + ["shell", command], timeout=300).decode()
    result = {}
    for line in output.splitlines():
        digest, path = line.split("  ", 1)
        path = path.removeprefix("./")
        assert len(digest) == 64 and "\t" not in path and "\n" not in path
        assert not path.startswith("/") and ".." not in pathlib.PurePosixPath(path).parts
        result[path] = digest
    return result


def hash_file(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


if args.verify:
    manifest = json.loads((DEST / "manifest.json").read_text())
    assert manifest["device"] == "3B164H00N0900000" and manifest["package"] == PACKAGE
    expected = {scope: {} for scope in SCOPES}
    for record in manifest["records"]:
        expected[record["scope"]][record["path"]] = record["sha256"]
        assert hash_file(pathlib.Path(record["preserved_object"])) == record["sha256"]
    actual = {scope: inventory(scope) for scope in SCOPES}
    if actual != expected:
        changes = {scope: {
            "added": sorted(actual[scope].keys() - expected[scope].keys()),
            "removed": sorted(expected[scope].keys() - actual[scope].keys()),
            "changed": sorted(path for path in actual[scope].keys() & expected[scope].keys()
                              if actual[scope][path] != expected[scope][path])
        } for scope in SCOPES}
        raise RuntimeError("Data changed after preservation: " + json.dumps(changes))
    print(json.dumps({"user_data_verified": True, "files": len(manifest["records"])}))
    raise SystemExit(0)

DEST.mkdir(parents=True, exist_ok=True)
(DEST / "objects").mkdir(exist_ok=True)
assert not (DEST / "manifest.json").exists(), "Do not overwrite a preservation manifest"
before = {scope: inventory(scope) for scope in SCOPES}
records, new_bytes, reused = [], 0, 0
for scope, files in before.items():
    prefix, root, _ = SCOPES[scope]
    for path, digest in files.items():
        copies = [store / digest for store in STORES] + [DEST / "objects" / digest]
        existing = next((p for p in copies if p.is_file()), None)
        if existing is not None:
            assert hash_file(existing) == digest, f"Corrupt data object: {existing}"
            reused += 1
        else:
            existing = DEST / "objects" / digest
            command = prefix + "cat " + shlex.quote(path if prefix else root + "/" + path)
            with tempfile.NamedTemporaryFile(prefix=".copying-", dir=DEST / "objects", delete=False) as out:
                pending = pathlib.Path(out.name)
                subprocess.run(ADB + ["exec-out", command], stdout=out, check=True, timeout=180)
            assert hash_file(pending) == digest, f"Source changed: {scope}/{path}; unpromoted copy: {pending}"
            assert not existing.exists()
            pending.rename(existing)
            new_bytes += existing.stat().st_size
        records.append({"scope": scope, "path": path, "sha256": digest,
                        "preserved_object": str(existing), "bytes": existing.stat().st_size})
assert before == {scope: inventory(scope) for scope in SCOPES}, "Source changed during preservation"
manifest = {"device": "3B164H00N0900000", "package": PACKAGE, "records": records,
            "private_only": private_only,
            "excluded_regenerable_private_dirs": ["cache", "code_cache", "app_dxmaker_cache"] if private_only else [],
            "new_bytes": new_bytes, "reused_records": reused,
            "readback_and_device_bookends_verified": True, "contains_build_backup": False}
(DEST / "manifest.json").write_text(json.dumps(manifest, indent=2) + "\n")
print(json.dumps({"manifest": str(DEST / "manifest.json"), "files": len(records),
                  "reused_records": reused, "new_bytes": new_bytes}))
