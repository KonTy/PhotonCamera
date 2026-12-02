# Maintained camera operators

These are source-consolidated operators from the canonical camera workflow, not
a second implementation. `record.py`, `analyze.py`, `matrix.py`, `bitrate.py` and
`report_io.py` in the parent directory remain the canonical recording/analysis
implementation.

The 2026-11-19 coordinated OPPO run requalified `preserve-camera-data.py`,
`preserve-current-camera-captures.py`, the normal-Fn/restore UI operator,
`record.py`, `analyze.py`, and exact phone cleanup through real27291 launches,
captures and post-operation readback. Cross-filesystem preservation now uses a
hash-verified atomic copy only for `EXDEV`; same-filesystem paths retain hard
links and all other link/copy errors remain fatal. Do not treat historical
evidence by itself as fresh acceptance: each run still requires the admission
and ownership gates below.

Run from the PhotonCamera repository root only after separate authorization and
fresh ownership, input, data-preservation and resource admission. Set
`PHOTON_CAMERA_EVIDENCE_ROOT` to an existing absolute directory outside this
source directory, not its ancestor or a shared storage root. It contains admitted receipts, capture metadata and new
outputs; executable dependencies come from this directory, not from evidence.
Historical device serial, SDK paths, firmware, version and baseline restrictions
are intentionally not generalized or relaxed.

Every maintained device entry point also requires one externally admitted,
finite ownership pair. The admission owner must supply both an absolute
revocation-marker path and the exact absolute Unix-epoch deadline in
nanoseconds before launch:

```bash
: "${ADMITTED_OPERATOR_REVOKED_FILE:?missing admitted revocation path}"
: "${ADMITTED_OPERATOR_DEADLINE_NS:?missing admitted deadline}"
export PHOTON_CAMERA_OPERATOR_REVOKED_FILE="$ADMITTED_OPERATOR_REVOKED_FILE"
export PHOTON_CAMERA_OPERATOR_RESERVATION_DEADLINE_NS="$ADMITTED_OPERATOR_DEADLINE_NS"
```

The marker must not already exist. Operators never create or extend a root
deadline, infer one from a subprocess timeout, or refresh it in a child. They
copy the exact pair to matrix, recorder and UI descendants. Missing, relative,
partial, invalid or expired admission fails before the first device subprocess;
normal restoration remains allowed only while that unchanged bound is active.
The `run-internal-apv-control.py` entry uses the same prerequisite for its raw
preflight, UI observer, recorder child and final Home readback.

The original migration had only static syntax/hash checks. The specifically
listed current operators have since been requalified above; other relocated or
one-shot paths remain historical. Moving code invalidates old execution
bindings, so review and requalify any different future path before use; reading
this README grants no camera, preservation or deletion interval.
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
