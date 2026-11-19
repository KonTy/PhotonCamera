"""Separate maintained operator source from explicitly selected evidence."""

import os
from pathlib import Path


def evidence_root():
    value = os.environ.get("PHOTON_CAMERA_EVIDENCE_ROOT")
    if not value:
        raise RuntimeError("Set PHOTON_CAMERA_EVIDENCE_ROOT to the admitted evidence directory")
    root = Path(value)
    if not root.is_absolute() or not root.is_dir():
        raise ValueError("PHOTON_CAMERA_EVIDENCE_ROOT must be an existing absolute directory")
    root = root.resolve(strict=True)
    source = Path(__file__).resolve().parent
    if root.is_relative_to(source) or source.is_relative_to(root):
        raise ValueError("Operator source or its ancestors cannot be evidence/output storage")
    if root in {
            Path.home(), Path.home() / ".copilot/session-state",
            Path.home() / "PhotonCamera-user-data",
            Path("/mnt/code/copilot-preserved/PhotonCamera")}:
        raise ValueError("Select one admitted evidence directory, not a shared storage root")
    return root
