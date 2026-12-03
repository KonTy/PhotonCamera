import cv2
import numpy as np
import pytest
from panorama_core.session import Cancelled, CancelToken
from panorama_core.stitch import StitchConfig, stitch


def scene(w=2400, h=900, seed=1):
    rng = np.random.default_rng(seed)
    img = cv2.GaussianBlur(rng.integers(0, 255, (h, w, 3), np.uint8), (0, 0), 3)
    img = cv2.normalize(img, None, 40, 215, cv2.NORM_MINMAX)
    for _ in range(300):
        c = tuple(int(v) for v in rng.integers(0, 255, 3))
        p = (int(rng.integers(0, w)), int(rng.integers(0, h)))
        cv2.circle(img, p, int(rng.integers(5, 25)), c, -1)
        cv2.rectangle(img, p, (p[0] + int(rng.integers(10, 50)), p[1] + int(rng.integers(10, 50))), c, 2)
    return img


def frames(sc, fw=1000, overlap=0.30, gains=(1.0, 0.92, 1.05)):
    step = int(fw * (1 - overlap))
    out = []
    for i, g in enumerate(gains):
        crop = sc[:, i * step:i * step + fw].astype(np.float32) * g
        out.append(np.clip(crop, 0, 255).astype(np.uint8))
    return out


@pytest.mark.parametrize("tile_rows", [0, 256])
def test_plane_stitch_size_and_content(tile_rows):
    sc = scene()
    fs = frames(sc)
    pano = stitch(fs, StitchConfig(warp="plane", tile_rows=tile_rows, work_megapix=0.9))
    expected_w = 1000 + 2 * 700
    assert abs(pano.shape[1] - expected_w) < 60 and abs(pano.shape[0] - 900) < 40
    # content check on the central overlap region vs ground truth (gain-compensated, so loose)
    h = min(pano.shape[0], 900)
    ref = sc[:h, :pano.shape[1]]
    ox = (pano.shape[1] - expected_w) // 2
    a = cv2.cvtColor(pano[200:700, 200:1200], cv2.COLOR_BGR2GRAY).astype(float)
    b = cv2.cvtColor(ref[200:700, 200:1200], cv2.COLOR_BGR2GRAY).astype(float)
    best = min(np.mean(np.abs(a - b[:, :a.shape[1]])), 255)
    assert np.corrcoef(a.ravel(), b.ravel())[0, 1] > 0.9 or best < 25


def test_tiled_equals_single_pass_closely():
    fs = frames(scene())
    a = stitch(fs, StitchConfig(warp="plane", tile_rows=0, work_megapix=0.9)).astype(float)
    b = stitch(fs, StitchConfig(warp="plane", tile_rows=200, work_megapix=0.9)).astype(float)
    assert a.shape == b.shape
    assert np.mean(np.abs(a - b)) < 2.0


def test_cancel_stops_early():
    t = CancelToken()
    seen = []

    def stage(name):
        seen.append(name)
        if name == "match":
            t.cancel()
    with pytest.raises(Cancelled):
        stitch(frames(scene()), StitchConfig(warp="plane"), token=t, begin_stage=stage)
    assert "blend" not in seen


def test_progressive_preview_emitted():
    previews = []
    stitch(frames(scene()), StitchConfig(warp="plane", tile_rows=300, work_megapix=0.9),
           progress=lambda f, p=None: previews.append(p) if p is not None else None)
    assert len(previews) >= 2 and previews[-1].shape[1] <= 800


def test_preview_tiles_grow_monotonically_and_final_matches_output():
    prevs = []
    pano = stitch(frames(scene()), StitchConfig(warp="plane", tile_rows=200, work_megapix=0.9),
                  progress=lambda f, p=None: prevs.append(p.copy()) if p is not None else None)
    filled = [int((p.sum(axis=2) > 0).any(axis=1).sum()) for p in prevs]
    assert filled == sorted(filled) and filled[0] < filled[-1]
    assert prevs[-1].shape[0] >= 0.9 * pano.shape[0] * prevs[-1].shape[1] / pano.shape[1] - 2
