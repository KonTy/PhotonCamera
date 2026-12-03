import pytest
from panorama_core.session import *


def test_happy_path_progress_monotonic():
    s = PanoramaSession(expected_frames=4)
    s.arm()
    seen = []
    for _ in range(4):
        s.frame_captured(); seen.append(s.progress)
    s.finish_capture()
    for name, _ in STAGES[1:]:
        s.begin_stage(name); seen.append(s.progress)
        s.stage_progress(0.5); seen.append(s.progress)
        s.stage_progress(1.0); seen.append(s.progress)
    assert all(a <= b + 1e-12 for a, b in zip(seen, seen[1:]))
    assert seen[-1] < 1.0 and s.state is State.STITCHING
    s.complete()
    assert s.state is State.DONE and s.progress == 1.0


def test_cancel_while_capturing_is_immediate():
    s = PanoramaSession(); s.arm(); s.frame_captured()
    s.cancel()
    assert s.state is State.CANCELLED and s.token.cancelled
    s.cancel()  # idempotent
    s.reset(); assert s.state is State.IDLE and not s.token.cancelled and s.frames == 0


def test_cancel_while_stitching_is_cooperative():
    s = PanoramaSession(); s.arm(); s.frame_captured(); s.frame_captured(); s.finish_capture()
    s.cancel()
    assert s.state is State.STITCHING
    with pytest.raises(Cancelled):
        s.token.check()
    s.acknowledge_cancel()
    assert s.state is State.CANCELLED


def test_complete_after_cancel_is_cancelled():
    s = PanoramaSession(); s.arm(); s.frame_captured(); s.frame_captured(); s.finish_capture()
    s.cancel(); s.complete()
    assert s.state is State.CANCELLED


def test_illegal_transitions():
    s = PanoramaSession()
    with pytest.raises(ValueError): s.frame_captured()
    s.arm(); s.frame_captured()
    with pytest.raises(ValueError): s.finish_capture(min_frames=2)
    s.frame_captured(); s.finish_capture()
    with pytest.raises(ValueError): s.begin_stage("capture")
    s.fail("boom"); assert s.state is State.FAILED and s.error == "boom"


def test_progress_never_regresses_when_expected_grows():
    s = PanoramaSession(expected_frames=2); s.arm()
    s.frame_captured(); s.frame_captured(); p = s.progress
    s.frame_captured()
    assert s.progress >= p


def test_cancel_mid_capture_then_late_frame_rejected():
    s = PanoramaSession(); s.arm(); s.frame_captured(); s.cancel()
    with pytest.raises(ValueError):
        s.frame_captured()
