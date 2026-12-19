"""Overlap / orientation guidance math for guided panorama capture.

Frame conventions
-----------------
Quaternions are (w, x, y, z) as produced by Android TYPE_ROTATION_VECTOR
(device -> world, world = East-North-Up). The camera optical axis is the
device -Z axis. ``image_right_dev`` is the device-frame vector that points to
the right edge of the *displayed* image (portrait: (1,0,0)).
"""
from __future__ import annotations

import math
from dataclasses import dataclass
from enum import Enum

DEFAULT_TARGET_OVERLAP = 0.30
MIN_OVERLAP = 0.25
MAX_OVERLAP = 0.35


def fov_from_focal(sensor_dim_mm: float, focal_mm: float) -> float:
    """Field of view (radians) along one sensor dimension."""
    return 2.0 * math.atan(sensor_dim_mm / (2.0 * focal_mm))


def overlap_for_yaw(fov: float, delta: float) -> float:
    """Fraction of a frame's width shared with a frame rotated by ``delta`` (rad).

    Rectilinear projection: x = f*tan(theta). Valid for 0 <= delta < fov.
    """
    delta = abs(delta)
    if delta >= fov:
        return 0.0
    h = fov / 2.0
    return (math.tan(h) - math.tan(delta - h)) / (2.0 * math.tan(h))


def yaw_for_overlap(fov: float, overlap: float) -> float:
    """Inverse of :func:`overlap_for_yaw`."""
    if not 0.0 <= overlap <= 1.0:
        raise ValueError("overlap must be within [0, 1]")
    h = fov / 2.0
    return h + math.atan(math.tan(h) * (1.0 - 2.0 * overlap))


def frames_needed(sweep: float, fov: float, overlap: float = DEFAULT_TARGET_OVERLAP) -> int:
    """Number of frames to cover ``sweep`` radians of yaw."""
    if sweep <= fov:
        return 1
    step = yaw_for_overlap(fov, overlap)
    return 1 + math.ceil((sweep - fov) / step - 1e-9)


def _cross(a, b):
    return (a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])


def wrap_pi(a: float) -> float:
    return (a + math.pi) % (2.0 * math.pi) - math.pi


def quat_rotate(q, v):
    w, x, y, z = q
    n = math.sqrt(w * w + x * x + y * y + z * z) or 1.0
    w, x, y, z = w / n, x / n, y / n, z / n
    vx, vy, vz = v
    # v' = q v q^-1
    tx = 2 * (y * vz - z * vy)
    ty = 2 * (z * vx - x * vz)
    tz = 2 * (x * vy - y * vx)
    return (vx + w * tx + (y * tz - z * ty),
            vy + w * ty + (z * tx - x * tz),
            vz + w * tz + (x * ty - y * tx))


@dataclass(frozen=True)
class Attitude:
    yaw: float    # rad, compass-style, 0 = north, + clockwise (towards east)
    pitch: float  # rad, + up
    roll: float   # rad, horizon tilt of the image, + clockwise


def attitude_from_quat(q, image_right_dev=(1.0, 0.0, 0.0)) -> Attitude:
    fwd = quat_rotate(q, (0.0, 0.0, -1.0))
    right = quat_rotate(q, image_right_dev)
    horiz = math.hypot(fwd[0], fwd[1])
    yaw = math.atan2(fwd[0], fwd[1]) if horiz > 1e-6 else 0.0
    pitch = math.atan2(fwd[2], horiz)
    up = quat_rotate(q, tuple(_cross(image_right_dev, (0.0, 0.0, -1.0))))
    roll = math.atan2(-right[2], up[2])
    return Attitude(yaw, pitch, roll)


class Hint(str, Enum):
    HOLD = "hold"           # keep sweeping, not yet at target overlap
    SHOOT = "shoot"         # overlap inside [MIN, MAX]: trigger now
    TOO_FAST = "too_fast"   # overlap fell below minimum: go back
    TOO_SLOW_START = "start"  # no reference frame yet


@dataclass(frozen=True)
class Guidance:
    hint: Hint
    overlap: float          # estimated overlap with the last shot
    yaw_delta: float        # signed, rad
    progress_to_target: float  # 0..1+ towards target step
    pitch_error: float      # rad vs reference
    roll_error: float       # rad, absolute horizon tilt
    level_ok: bool
    pitch_ok: bool


class GuidanceEngine:
    """Decides when to fire the next frame during a horizontal sweep."""

    def __init__(self, fov: float, target_overlap=DEFAULT_TARGET_OVERLAP,
                 min_overlap=MIN_OVERLAP, max_overlap=MAX_OVERLAP,
                 pitch_tol=math.radians(4), roll_tol=math.radians(3)):
        if not (0 < min_overlap <= target_overlap <= max_overlap < 1):
            raise ValueError("require min <= target <= max within (0,1)")
        self.fov, self.target, self.min_o, self.max_o = fov, target_overlap, min_overlap, max_overlap
        self.pitch_tol, self.roll_tol = pitch_tol, roll_tol
        self.step = yaw_for_overlap(fov, target_overlap)
        self.ref: Attitude | None = None
        self.last_shot_yaw: float | None = None
        self.shots = 0

    def reset(self):
        self.ref = None
        self.last_shot_yaw = None
        self.shots = 0

    def mark_shot(self, att: Attitude):
        if self.ref is None:
            self.ref = att
        self.last_shot_yaw = att.yaw
        self.shots += 1

    def update(self, att: Attitude, direction: int = 1) -> Guidance:
        """``direction``: +1 sweeping right (increasing yaw), -1 left."""
        if self.ref is None or self.last_shot_yaw is None:
            return Guidance(Hint.TOO_SLOW_START, 1.0, 0.0, 0.0, 0.0, abs(att.roll),
                            abs(att.roll) <= self.roll_tol, True)
        delta = wrap_pi(att.yaw - self.last_shot_yaw) * direction
        ov = overlap_for_yaw(self.fov, delta) if delta >= 0 else 1.0
        if delta >= self.fov:
            ov = 0.0
        pe = att.pitch - self.ref.pitch
        if ov < self.min_o:
            hint = Hint.TOO_FAST
        elif ov <= self.max_o:
            # fire once we cross the target (or sit at the edge of the window)
            hint = Hint.SHOOT if ov <= self.target else Hint.HOLD
        else:
            hint = Hint.HOLD
        return Guidance(hint, ov, delta, delta / self.step, pe, abs(att.roll),
                        abs(att.roll) <= self.roll_tol, abs(pe) <= self.pitch_tol)
