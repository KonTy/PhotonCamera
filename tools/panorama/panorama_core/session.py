"""Panorama session state machine with progress tracking and cooperative cancel."""
from __future__ import annotations

import threading
from enum import Enum
from typing import Callable, Dict, Optional


class State(str, Enum):
    IDLE = "idle"
    ARMED = "armed"            # AE/AWB/AF locked, waiting for first frame
    CAPTURING = "capturing"
    STITCHING = "stitching"
    DONE = "done"
    CANCELLED = "cancelled"
    FAILED = "failed"


TERMINAL = {State.DONE, State.CANCELLED, State.FAILED}

_TRANSITIONS = {
    State.IDLE: {State.ARMED},
    State.ARMED: {State.CAPTURING, State.CANCELLED},
    State.CAPTURING: {State.STITCHING, State.CANCELLED, State.FAILED},
    State.STITCHING: {State.DONE, State.CANCELLED, State.FAILED},
    State.DONE: {State.IDLE},
    State.CANCELLED: {State.IDLE},
    State.FAILED: {State.IDLE},
}

# (stage, weight). Capture is weighted by frames/expected_frames.
STAGES = [("capture", 0.25), ("features", 0.15), ("match", 0.10), ("adjust", 0.10),
          ("exposure", 0.05), ("seams", 0.10), ("blend", 0.20), ("encode", 0.05)]


class Cancelled(Exception):
    pass


class CancelToken:
    def __init__(self):
        self._ev = threading.Event()

    def cancel(self):
        self._ev.set()

    @property
    def cancelled(self) -> bool:
        return self._ev.is_set()

    def check(self):
        if self._ev.is_set():
            raise Cancelled()


class PanoramaSession:
    """Thread-safe. UI thread calls arm/frame_captured/finish_capture/cancel;
    worker calls begin_stage/stage_progress/complete/fail and polls token."""

    def __init__(self, expected_frames: int = 8,
                 on_change: Optional[Callable[["PanoramaSession"], None]] = None):
        self._lock = threading.RLock()
        self.expected = max(1, expected_frames)
        self._on_change = on_change
        self.token = CancelToken()
        self.state = State.IDLE
        self.frames = 0
        self.stage = "capture"
        self._sub = 0.0
        self._progress = 0.0
        self.error: Optional[str] = None
        self.preview = None  # latest progressive preview handle (opaque)

    def _go(self, new: State):
        with self._lock:
            if new not in _TRANSITIONS[self.state]:
                raise ValueError(f"illegal transition {self.state.value} -> {new.value}")
            self.state = new
            if new is State.IDLE:
                self.__init_fields()
        self._notify()

    def __init_fields(self):
        self.token = CancelToken()
        self.frames, self.stage, self._sub, self._progress = 0, "capture", 0.0, 0.0
        self.error, self.preview = None, None

    def _notify(self):
        if self._on_change:
            self._on_change(self)

    def _recompute(self):
        base = 0.0
        for name, w in STAGES:
            if name == self.stage:
                p = max(self._progress, base + w * min(max(self._sub, 0.0), 1.0))
                self._progress = min(p, 0.999 if self.state is not State.DONE else 1.0)
                return
            base += w

    @property
    def progress(self) -> float:
        with self._lock:
            return 1.0 if self.state is State.DONE else self._progress

    def arm(self):
        self._go(State.ARMED)

    def frame_captured(self):
        with self._lock:
            if self.state is State.ARMED:
                self._go(State.CAPTURING)
            if self.state is not State.CAPTURING:
                raise ValueError("not capturing")
            self.frames += 1
            self.expected = max(self.expected, self.frames)
            self._sub = self.frames / self.expected
            self._recompute()
        self._notify()

    def finish_capture(self, min_frames: int = 2):
        with self._lock:
            if self.state is not State.CAPTURING:
                raise ValueError("not capturing")
            if self.frames < min_frames:
                raise ValueError("need at least %d frames" % min_frames)
            self.stage, self._sub = "features", 0.0
            self._progress = max(self._progress, STAGES[0][1])
            self._go(State.STITCHING)

    def begin_stage(self, name: str):
        with self._lock:
            names = [n for n, _ in STAGES]
            if name not in names:
                raise ValueError(name)
            if names.index(name) < names.index(self.stage):
                raise ValueError("stages cannot go backwards")
            self.stage, self._sub = name, 0.0
            self._recompute()
        self._notify()

    def stage_progress(self, frac: float, preview=None):
        with self._lock:
            self._sub = frac
            if preview is not None:
                self.preview = preview
            self._recompute()
        self._notify()

    def cancel(self):
        """Idempotent. Capturing phases cancel immediately; a running stitch
        stops at the worker's next token.check() and then calls acknowledge_cancel()."""
        with self._lock:
            if self.state in TERMINAL or self.state is State.IDLE:
                return
            self.token.cancel()
            if self.state in (State.ARMED, State.CAPTURING):
                self._go(State.CANCELLED)

    def acknowledge_cancel(self):
        with self._lock:
            if self.state is State.STITCHING and self.token.cancelled:
                self._go(State.CANCELLED)

    def complete(self):
        with self._lock:
            if self.token.cancelled:
                self._go(State.CANCELLED)
                return
            self._progress = 1.0
            self._go(State.DONE)

    def fail(self, msg: str):
        with self._lock:
            self.error = msg
            self._go(State.FAILED)

    def reset(self):
        self._go(State.IDLE)

    def snapshot(self) -> Dict:
        with self._lock:
            return dict(state=self.state.value, stage=self.stage, frames=self.frames,
                        progress=self.progress, error=self.error)
