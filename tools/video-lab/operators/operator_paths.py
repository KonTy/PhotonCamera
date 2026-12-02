"""Separate maintained operator source from explicitly selected evidence."""

import json
import os
import signal
import subprocess
import tempfile
import time
from pathlib import Path


OWNERSHIP_FILE_ENV = "PHOTON_CAMERA_OPERATOR_REVOKED_FILE"
RESERVATION_DEADLINE_ENV = "PHOTON_CAMERA_OPERATOR_RESERVATION_DEADLINE_NS"


class OperatorOwnershipLost(RuntimeError):
    pass


class OperatorRunOwnership:
    """One fail-closed handset-ownership token shared by parent and child operators."""

    def __init__(self, marker=None, reservation_deadline_ns=None, clock=None):
        self.marker = None if marker is None else Path(marker).resolve()
        self.clock = time.time_ns if clock is None else clock
        if reservation_deadline_ns is not None:
            if (not isinstance(reservation_deadline_ns, int)
                    or isinstance(reservation_deadline_ns, bool)
                    or reservation_deadline_ns <= 0):
                raise OperatorOwnershipLost(
                    "Operator handset reservation deadline is invalid")
        self.reservation_deadline_ns = reservation_deadline_ns

    @classmethod
    def from_environment(cls, clock=None):
        configured = os.environ.get(OWNERSHIP_FILE_ENV)
        inherited_deadline = os.environ.get(RESERVATION_DEADLINE_ENV)
        if not configured or not inherited_deadline:
            raise OperatorOwnershipLost(
                "Operator device ownership requires an externally admitted marker and deadline")
        marker = Path(configured)
        if not marker.is_absolute():
            raise OperatorOwnershipLost(
                "Operator externally admitted marker path must be absolute")
        try:
            deadline = int(inherited_deadline)
        except ValueError as error:
            raise OperatorOwnershipLost(
                "Operator reservation deadline is invalid") from error
        return cls(marker, deadline, clock)

    @property
    def reservation_expired(self):
        return (self.reservation_deadline_ns is None
                or self.clock() >= self.reservation_deadline_ns)

    @property
    def active(self):
        return (self.marker is not None and not self.marker.exists()
                and not self.reservation_expired)

    def require_active(self, operation):
        if self.marker is None or self.reservation_deadline_ns is None:
            raise OperatorOwnershipLost(
                "Operator handset ownership has no finite reservation before " + operation)
        if self.marker.exists():
            raise OperatorOwnershipLost(
                "Operator handset ownership lost before " + operation)
        if self.reservation_expired:
            self.revoke("operator reservation expired before " + operation)
            raise OperatorOwnershipLost(
                "Operator handset reservation expired before " + operation)

    def remaining_seconds(self):
        self.require_active("reservation deadline readback")
        return max(
            0.0,
            (self.reservation_deadline_ns - self.clock()) / 1_000_000_000)

    def run_device(self, operation, function, *args, **kwargs):
        self.require_active(operation)
        return function(*args, **kwargs)

    def revoke(self, reason):
        if self.marker is None or self.marker.exists():
            return
        self.marker.parent.mkdir(parents=True, exist_ok=True)
        payload = {
            "revoked": True,
            "reason": str(reason),
            "atEpochNs": self.clock(),
            "reservationDeadlineEpochNs": self.reservation_deadline_ns,
        }
        descriptor, name = tempfile.mkstemp(
            prefix=self.marker.name + ".", dir=self.marker.parent)
        temporary = Path(name)
        try:
            with os.fdopen(descriptor, "w", encoding="utf-8") as stream:
                json.dump(payload, stream, indent=2)
                stream.write("\n")
            try:
                os.link(temporary, self.marker)
            except FileExistsError:
                pass
        finally:
            temporary.unlink(missing_ok=True)

    def revoke_and_terminate_child(self, process, reason):
        self.revoke(reason)
        try:
            os.killpg(process.pid, signal.SIGTERM)
        except ProcessLookupError:
            process.wait(timeout=30)
            return
        try:
            process.wait(timeout=30)
        except subprocess.TimeoutExpired:
            try:
                os.killpg(process.pid, signal.SIGKILL)
            except ProcessLookupError:
                pass
            process.wait(timeout=30)

    def install_cancellation_handlers(self):
        def lost(signum, _frame):
            name = signal.Signals(signum).name
            reason = "operator cancellation signal " + name
            self.revoke(reason)
            raise OperatorOwnershipLost(reason)

        signal.signal(signal.SIGINT, lost)
        signal.signal(signal.SIGTERM, lost)
        return self

    def export_environment(self, environment):
        self.require_active("child environment export")
        environment[OWNERSHIP_FILE_ENV] = str(self.marker)
        environment[RESERVATION_DEADLINE_ENV] = str(
            self.reservation_deadline_ns)
        return environment

    def receipt(self):
        if self.reservation_expired and self.marker is not None and not self.marker.exists():
            self.revoke("operator reservation expired at receipt")
        if self.active:
            return {
                "ownershipActive": True,
                "marker": str(self.marker),
                "reservationDeadlineEpochNs": self.reservation_deadline_ns,
            }
        return {
            "ownershipActive": False,
            "marker": None if self.marker is None else str(self.marker),
            "reservationDeadlineEpochNs": self.reservation_deadline_ns,
            "reservationExpired": self.reservation_expired,
            "payload": (json.loads(self.marker.read_text(encoding="utf-8"))
                        if self.marker is not None and self.marker.exists() else None),
        }


def run_owned_subprocess(ownership, command, *, operation, timeout, check=False, **kwargs):
    ownership.require_active(operation)
    deadline_timeout = ownership.remaining_seconds()
    if deadline_timeout <= 0:
        raise OperatorOwnershipLost(
            "Operator handset reservation expired before " + operation)
    process = subprocess.Popen(command, start_new_session=True, **kwargs)
    try:
        stdout, stderr = process.communicate(
            timeout=min(timeout, deadline_timeout))
    except subprocess.TimeoutExpired as error:
        reason = operation + " deadline expired: " + type(error).__name__
        if ownership.reservation_expired:
            reason = ("operator reservation expired while dispatched "
                      + operation + " was still running")
        ownership.revoke_and_terminate_child(
            process, reason)
        if ownership.reservation_expired:
            raise OperatorOwnershipLost(reason) from error
        raise
    except (KeyboardInterrupt, OperatorOwnershipLost) as error:
        ownership.revoke_and_terminate_child(
            process, operation + " interrupted: " + type(error).__name__)
        raise
    if not ownership.active:
        ownership.revoke(
            "operator reservation expired after an already-dispatched "
            + operation + " completed")
        raise OperatorOwnershipLost(
            "Operator handset reservation expired after an already-dispatched "
            + operation + " completed")
    completed = subprocess.CompletedProcess(command, process.returncode, stdout, stderr)
    if check:
        completed.check_returncode()
    return completed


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
