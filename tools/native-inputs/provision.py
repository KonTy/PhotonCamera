#!/usr/bin/env python3

import argparse
import hashlib
import os
from pathlib import Path
import shutil
import stat
import sys


HERE = Path(__file__).resolve().parent
MANIFEST = HERE / "INPUTS.sha256"
MANAGED_DEPS = (
    Path("app/src/main/cpp/deps/archive.h"),
    Path("app/src/main/cpp/deps/archive_entry.h"),
    Path("app/src/main/cpp/deps/technicallyflac.h"),
    Path("app/src/main/cpp/deps/tiny_dng_writer.h"),
)
OPENCV_ROOT = Path("app/src/main/cpp/opencv/arm64-v8a")
EXPECTED_ENTRIES = 234
EXPECTED_OPENCV_ENTRIES = 230
EXPECTED_OPENCV_BYTES = 221_711_536


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        while chunk := stream.read(1024 * 1024):
            digest.update(chunk)
    return digest.hexdigest()


def load_manifest() -> dict[Path, str]:
    entries: dict[Path, str] = {}
    if not MANIFEST.is_file():
        raise ValueError(f"missing manifest: {MANIFEST}")
    for number, raw in enumerate(
        MANIFEST.read_text(encoding="utf-8").splitlines(), start=1
    ):
        if not raw.strip():
            continue
        digest, separator, relative = raw.partition("  ")
        if not separator or len(digest) != 64:
            raise ValueError(f"invalid manifest line {number}")
        path = Path(relative)
        if path.is_absolute() or ".." in path.parts:
            raise ValueError(f"unsafe manifest path at line {number}: {relative}")
        if not (
            path in MANAGED_DEPS
            or OPENCV_ROOT in path.parents
        ):
            raise ValueError(f"unexpected managed path at line {number}: {relative}")
        if path in entries:
            raise ValueError(f"duplicate manifest path: {relative}")
        entries[path] = digest
    if len(entries) != EXPECTED_ENTRIES:
        raise ValueError(f"manifest has {len(entries)} entries, expected {EXPECTED_ENTRIES}")
    opencv = [path for path in entries if OPENCV_ROOT in path.parents]
    if len(opencv) != EXPECTED_OPENCV_ENTRIES:
        raise ValueError(
            f"manifest has {len(opencv)} OpenCV files, "
            f"expected {EXPECTED_OPENCV_ENTRIES}"
        )
    if set(MANAGED_DEPS) - entries.keys():
        raise ValueError("manifest is missing one of the four pinned native headers")
    return entries


def reject_symlink_components(path: Path) -> Path:
    absolute = path.absolute()
    current = Path(absolute.anchor)
    for part in absolute.parts[1:]:
        current /= part
        if current.exists() or current.is_symlink():
            if stat.S_ISLNK(current.lstat().st_mode):
                raise ValueError(f"symlink in path: {current}")
    return absolute


def verify(root: Path, entries: dict[Path, str]) -> int:
    root = reject_symlink_components(root)
    if not root.is_dir():
        raise ValueError(f"source is not a directory: {root}")
    reject_symlink_components(root / OPENCV_ROOT)
    for relative in entries:
        reject_symlink_components(root / relative)
    expected_paths = set(entries)
    present_paths = set()
    for relative in MANAGED_DEPS:
        path = root / relative
        if path.is_symlink() or not path.is_file():
            raise ValueError(f"managed source file is missing: {relative}")
        present_paths.add(relative)
    opencv_root = root / OPENCV_ROOT
    if not opencv_root.exists():
        raise ValueError(f"managed source root is missing: {opencv_root}")
    for path in opencv_root.rglob("*"):
        if path.is_symlink():
            raise ValueError(
                f"OpenCV managed entry is symbolic: {path.relative_to(root)}"
            )
        if path.is_file():
            present_paths.add(path.relative_to(root))
    if present_paths != expected_paths:
        missing = sorted(expected_paths - present_paths)
        extra = sorted(present_paths - expected_paths)
        raise ValueError(f"managed file set differs: missing={missing} extra={extra}")
    opencv_bytes = 0
    for relative, expected in entries.items():
        path = root / relative
        if path.is_symlink() or not path.is_file():
            raise ValueError(f"manifest entry is not an ordinary file: {relative}")
        actual = sha256(path)
        if actual != expected:
            raise ValueError(
                f"digest mismatch: {relative}: expected={expected} actual={actual}"
            )
        if OPENCV_ROOT in relative.parents:
            opencv_bytes += path.stat().st_size
    if opencv_bytes != EXPECTED_OPENCV_BYTES:
        raise ValueError(
            f"OpenCV byte count differs: expected={EXPECTED_OPENCV_BYTES} "
            f"actual={opencv_bytes}"
        )
    return opencv_bytes


def restore(source: Path, destination: Path, entries: dict[Path, str]) -> None:
    source = reject_symlink_components(source)
    verify(source, entries)
    destination = reject_symlink_components(destination)
    if destination.exists() and not destination.is_dir():
        raise ValueError(f"destination is not an ordinary directory: {destination}")
    for relative in entries:
        target = destination / relative
        if target.exists() or target.is_symlink():
            raise ValueError(f"destination path already exists: {relative}")
        reject_symlink_components(target.parent)
    destination.mkdir(parents=True, exist_ok=True)
    for relative in entries:
        source_file = source / relative
        target = destination / relative
        target.parent.mkdir(parents=True, exist_ok=True)
        reject_symlink_components(target.parent)
        with source_file.open("rb") as source_stream, target.open("xb") as output:
            shutil.copyfileobj(source_stream, output)
        os.chmod(
            target,
            stat.S_IRUSR
            | stat.S_IWUSR
            | stat.S_IRGRP
            | stat.S_IROTH,
        )
    verify(destination, entries)


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Verify or restore exact offline PhotonCamera native inputs"
    )
    subcommands = parser.add_subparsers(dest="command", required=True)
    verify_parser = subcommands.add_parser("verify")
    verify_parser.add_argument("source", type=Path)
    restore_parser = subcommands.add_parser("restore")
    restore_parser.add_argument("source", type=Path)
    restore_parser.add_argument("destination", type=Path)
    args = parser.parse_args()
    entries = load_manifest()
    source = args.source
    if args.command == "verify":
        verify(source, entries)
        print(f"verified_entries={len(entries)}")
        print(f"verified_opencv_bytes={EXPECTED_OPENCV_BYTES}")
        return 0
    restore(source, args.destination, entries)
    print(f"restored_entries={len(entries)}")
    print(f"destination={args.destination.resolve()}")
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except (OSError, ValueError) as error:
        print(f"native input provisioning refused: {error}", file=sys.stderr)
        raise SystemExit(2)
