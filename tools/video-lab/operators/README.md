# Maintained camera operators

These are source-consolidated operators from the canonical camera workflow, not
a second implementation. `record.py`, `analyze.py`, `matrix.py`, `bitrate.py` and
`report_io.py` in the parent directory remain the canonical recording/analysis
implementation.

Run from the PhotonCamera repository root only after separate authorization and
fresh ownership, input, data-preservation and resource admission. Set
`PHOTON_CAMERA_EVIDENCE_ROOT` to an existing absolute directory outside this
source directory, not its ancestor or a shared storage root. It contains admitted receipts, capture metadata and new
outputs; executable dependencies come from this directory, not from evidence.
Historical device serial, SDK paths, firmware, version and baseline restrictions
are intentionally not generalized or relaxed.

The source migration has only static syntax/hash checks. **No relocated
operator or test has been executed or requalified.** Moving code invalidates
historical execution bindings. Review and requalify before any future camera,
preservation or deletion interval; reading this README grants no such interval.
The cleanup operator's old `--resume` path is disabled: a historical
first-deletion recovery is not authority for a new cleanup.

`test-camera-endurance546-reconciliation.py` also needs the original admitted
544 resource fixture in the selected evidence root. Other source tests require
repository-root paths and are retained unexecuted. Do not equate source
preservation with a passing regression run.

`docs/evidence/camera-20261118/source-index.json` maps exact originals to migrated
source hashes. Frozen inspection controllers and version-bound one-shot callers
remain inert under
`tools/experimental/host-watchdog/session-consolidation-20261118`, not launchers.
