import argparse
from contextlib import contextmanager, ExitStack
import fcntl
import hashlib
import json
import os
from pathlib import Path
import stat
import signal
import sys
import time

MEDIA = {".mp4", ".mcraw", ".mkv", ".mov", ".flac", ".wav", ".pcm",
         ".jpg", ".jpeg", ".png", ".dng", ".media", ".heic", ".heif", ".webp", ".gcsv"}


def identity(path):
    value = path.stat()
    return [value.st_dev, value.st_ino, value.st_size, value.st_mtime_ns]


def digest(path):
    before = identity(path)
    with path.open("rb") as stream:
        result = hashlib.file_digest(stream, "sha256").hexdigest()
    assert identity(path) == before, f"File changed while verifying: {path}"
    return result


class ArtifactBusy(RuntimeError):
    pass


@contextmanager
def exclusively_open(source, target):
    # Kernel leases reject open readers/writers without requiring procfs access.
    interrupted = []
    previous_handler = signal.signal(signal.SIGIO, lambda *_: interrupted.append(True))
    try:
        with ExitStack() as stack:
            streams = []
            seen = {}
            for path in (source, target):
                key = tuple(identity(path)[:2])
                if key in seen:
                    streams.append(seen[key])
                    continue
                descriptor = os.open(path, os.O_RDONLY | os.O_NONBLOCK | os.O_NOFOLLOW)
                stream = stack.enter_context(os.fdopen(descriptor, "rb"))
                fcntl.fcntl(descriptor, fcntl.F_SETOWN, os.getpid())
                try:
                    fcntl.fcntl(descriptor, fcntl.F_SETLEASE, fcntl.F_WRLCK)
                except BlockingIOError as error:
                    raise ArtifactBusy(str(path)) from error
                stack.callback(fcntl.fcntl, descriptor, fcntl.F_SETLEASE, fcntl.F_UNLCK)
                streams.append(stream)
                seen[key] = stream
            yield streams, interrupted
    finally:
        signal.signal(signal.SIGIO, previous_handler)


def replace_copy(source, target, expected_hash, source_identity, target_identity, apply=True):
    assert not source.is_symlink() and source.is_file(), source
    assert source != target and target.is_file() and not target.is_symlink(), target
    assert identity(source) == source_identity, f"Stale source: {source}"
    assert identity(target) == target_identity, f"Stale preserved object: {target}"
    with exclusively_open(source, target) as (streams, interrupted):
        source_hash = hashlib.file_digest(streams[0], "sha256").hexdigest()
        target_hash = (source_hash if streams[0] is streams[1] else
                       hashlib.file_digest(streams[1], "sha256").hexdigest())
        assert source_hash == target_hash == expected_hash
        assert identity(source) == source_identity and identity(target) == target_identity
        if interrupted:
            raise ArtifactBusy(f"New file use during verification: {source}")
        if not apply:
            return
        temporary = source.with_name(source.name + ".verified-preserved-link")
        os.symlink(str(target), temporary)
        try:
            assert identity(source) == source_identity and identity(target) == target_identity
            os.replace(temporary, source)
        finally:
            if temporary.is_symlink():
                temporary.unlink()
    assert source.is_symlink() and source.resolve(strict=True) == target
    assert identity(target) == target_identity


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--manifest", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--apply-plan", type=Path)
    parser.add_argument("--minimum-age-seconds", type=int, default=86400)
    parser.add_argument("--exclude-top-prefix", action="append", default=[])
    args = parser.parse_args()
    from operator_paths import evidence_root
    root = evidence_root()
    sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
    from report_io import write_json
    assert args.output.parent.resolve() == root and not args.output.exists()
    manifest = json.loads(args.manifest.read_text())
    assert manifest["readback_and_device_bookends_verified"] is True
    assert manifest["device"] == "3B164H00N0900000"
    assert manifest["package"] == "com.particlesdevs.photoncamera"
    records = {entry["sha256"]: entry for entry in manifest["records"]}
    sizes = {entry["bytes"] for entry in records.values()}
    approved_roots = [Path("/home/blin/PhotonCamera-user-data"),
                      Path("/mnt/code/copilot-preserved/PhotonCamera")]
    report = dict(manifest=str(args.manifest), operation="DRY_RUN", files=[],
                  skipped={}, allocatedBytesReclaimable=0, logicalBytes=0,
                  freeBytesBefore=os.statvfs(root).f_bavail * os.statvfs(root).f_frsize)

    def skip(reason):
        report["skipped"][reason] = report["skipped"].get(reason, 0) + 1

    if args.apply_plan:
        plan = json.loads(args.apply_plan.read_text())
        assert plan["operation"] == "DRY_RUN" and plan["manifest"] == str(args.manifest)
        candidates = [Path(entry["path"]) for entry in plan["files"]]
        planned = {entry["path"]: entry for entry in plan["files"]}
        report["operation"] = "APPLY_IN_PROGRESS"
        write_json(args.output, report)
    else:
        candidates = root.rglob("*")
        planned = {}
    checked_targets = {}
    for source in candidates:
        assert source.parent.resolve().is_relative_to(root), source
        if source.is_symlink() or not source.is_file() or source.suffix.lower() not in MEDIA:
            continue
        if any(source.relative_to(root).parts[0].startswith(prefix)
               for prefix in args.exclude_top_prefix):
            skip("active_batch_prefix")
            continue
        info = source.stat()
        if time.time() - info.st_mtime < args.minimum_age_seconds:
            skip("active_or_recent")
            continue
        if info.st_size not in sizes:
            skip("no_preserved_size_match")
            continue
        source_id = identity(source)
        if planned:
            assert source_id == planned[str(source)]["sourceIdentity"], source
        expected = digest(source)
        if expected not in records:
            skip("no_verified_preserved_content")
            continue
        record = records[expected]
        assert record["bytes"] == info.st_size
        target = Path(record["preserved_object"]).resolve(strict=True)
        assert any(target.is_relative_to(parent.resolve()) for parent in approved_roots), target
        assert not target.is_relative_to(root) and stat.S_ISREG(target.stat().st_mode), target
        target_id = identity(target)
        cache_key = tuple(target_id)
        if cache_key not in checked_targets:
            assert digest(target) == expected, target
            checked_targets[cache_key] = expected
        assert checked_targets[cache_key] == expected
        entry = dict(path=str(source), preserved=str(target), sha256=expected,
                     bytes=info.st_size, sourceIdentity=source_id, targetIdentity=target_id,
                     allocatedBytesReclaimable=info.st_blocks * 512 if info.st_nlink == 1 else 0)
        if args.apply_plan:
            assert entry["preserved"] == planned[str(source)]["preserved"]
            assert entry["sha256"] == planned[str(source)]["sha256"]
        try:
            replace_copy(source, target, expected, source_id, target_id,
                         apply=args.apply_plan is not None)
        except ArtifactBusy:
            skip("open_reader_or_writer")
            continue
        report["files"].append(entry)
        report["logicalBytes"] += info.st_size
        report["allocatedBytesReclaimable"] += entry["allocatedBytesReclaimable"]
        if args.apply_plan:
            write_json(args.output, report)
    if args.apply_plan:
        report["operation"] = "APPLY_COMPLETE"
    report["freeBytesAfter"] = os.statvfs(root).f_bavail * os.statvfs(root).f_frsize
    report["observedFreeSpaceChange"] = report["freeBytesAfter"] - report["freeBytesBefore"]
    write_json(args.output, report)
    print(json.dumps({key: value if key != "files" else len(value)
                      for key, value in report.items()}), flush=True)


if __name__ == "__main__":
    main()
