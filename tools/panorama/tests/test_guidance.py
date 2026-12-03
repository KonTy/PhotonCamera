import math
import pytest
from panorama_core.guidance import *


FOV = math.radians(65)


def test_overlap_yaw_roundtrip():
    for ov in (0.1, 0.25, 0.30, 0.35, 0.5, 0.9):
        assert overlap_for_yaw(FOV, yaw_for_overlap(FOV, ov)) == pytest.approx(ov, abs=1e-9)


def test_overlap_bounds():
    assert overlap_for_yaw(FOV, 0) == pytest.approx(1.0)
    assert overlap_for_yaw(FOV, FOV) == pytest.approx(0.0, abs=1e-9)
    assert overlap_for_yaw(FOV, FOV * 1.5) == 0.0


def test_step_matches_30pct_known_value():
    # 65 deg HFOV, 30% overlap -> ~ 46.8 deg step (hand-computed from tan model)
    assert math.degrees(yaw_for_overlap(FOV, 0.30)) == pytest.approx(46.8, abs=0.1)


def test_fov_from_focal():
    assert math.degrees(fov_from_focal(6.4, 4.2)) == pytest.approx(74.6, abs=0.1)


def test_frames_needed():
    assert frames_needed(math.radians(60), FOV) == 1
    assert frames_needed(math.radians(360), FOV) == 8
    assert frames_needed(math.radians(180), FOV) == 4


def test_wrap():
    assert wrap_pi(math.radians(350) - math.radians(10)) == pytest.approx(math.radians(-20))


def quat_yaw_pitch(yaw, pitch, roll=0.0):
    """Quaternion mapping device->ENU for a portrait device looking at (yaw,pitch)."""
    # Build rotation matrix columns, then convert.
    cy, sy, cp, sp = math.cos(yaw), math.sin(yaw), math.cos(pitch), math.sin(pitch)
    fwd = (sy * cp, cy * cp, sp)               # device -Z
    up0 = (-sy * sp, -cy * sp, cp)             # device +Y when roll=0
    right0 = (cy, -sy, 0.0)                    # device +X
    cr, sr = math.cos(roll), math.sin(roll)
    right = tuple(cr * r - sr * u for r, u in zip(right0, up0))
    up = tuple(sr * r + cr * u for r, u in zip(right0, up0))
    m = [[right[i], up[i], -fwd[i]] for i in range(3)]
    t = m[0][0] + m[1][1] + m[2][2]
    w = math.sqrt(max(0, 1 + t)) / 2
    return (w, (m[2][1] - m[1][2]) / (4 * w), (m[0][2] - m[2][0]) / (4 * w), (m[1][0] - m[0][1]) / (4 * w))


@pytest.mark.parametrize("yaw,pitch,roll", [(0, 0, 0), (40, 10, 0), (-120, -20, 5), (170, 0, -4)])
def test_attitude_roundtrip(yaw, pitch, roll):
    a = attitude_from_quat(quat_yaw_pitch(*map(math.radians, (yaw, pitch, roll))))
    assert math.degrees(a.yaw) == pytest.approx(yaw, abs=1e-6) or abs(math.degrees(wrap_pi(a.yaw - math.radians(yaw)))) < 1e-6
    assert math.degrees(a.pitch) == pytest.approx(pitch, abs=1e-6)
    assert math.degrees(a.roll) == pytest.approx(roll, abs=1e-6)


def att(yaw, pitch=0, roll=0):
    return Attitude(math.radians(yaw), math.radians(pitch), math.radians(roll))


def test_engine_sweep_fires_at_target_and_flags_overshoot():
    e = GuidanceEngine(FOV)
    assert e.update(att(0)).hint == Hint.TOO_SLOW_START
    e.mark_shot(att(0))
    assert e.update(att(20)).hint == Hint.HOLD
    assert e.update(att(44)).hint == Hint.HOLD      # overlap ~32% >target
    g = e.update(att(47))
    assert g.hint == Hint.SHOOT and MIN_OVERLAP <= g.overlap <= DEFAULT_TARGET_OVERLAP
    assert e.update(att(56)).hint == Hint.TOO_FAST


def test_engine_wraps_across_north_and_left_sweep():
    e = GuidanceEngine(FOV)
    e.mark_shot(att(350))
    assert e.update(att(350 + 47 - 360)).hint == Hint.SHOOT
    e.mark_shot(att(10))
    assert e.update(att(-37), direction=-1).hint == Hint.SHOOT


def test_engine_level_and_pitch_flags():
    e = GuidanceEngine(FOV)
    e.mark_shot(att(0, pitch=2))
    g = e.update(att(30, pitch=9, roll=5))
    assert not g.level_ok and not g.pitch_ok
    assert e.update(att(30, pitch=3, roll=1)).level_ok


def test_engine_rejects_bad_config():
    with pytest.raises(ValueError):
        GuidanceEngine(FOV, target_overlap=0.5, max_overlap=0.4)


def test_yaw_step_gating_fires_once_per_step():
    e = GuidanceEngine(FOV)
    e.mark_shot(att(0))
    shots, yaw = [0.0], 0.0
    while yaw < 200:
        yaw += 1.0
        if e.update(att(yaw % 360 if yaw % 360 <= 180 else yaw % 360 - 360)).hint == Hint.SHOOT:
            e.mark_shot(att(yaw if yaw <= 180 else yaw - 360)); shots.append(yaw)
    steps = [b - a for a, b in zip(shots, shots[1:])]
    assert len(steps) >= 3 and all(44 <= d <= 48 for d in steps)
