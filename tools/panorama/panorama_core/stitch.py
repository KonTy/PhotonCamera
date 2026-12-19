"""OpenCV (Apache-2.0) detail-pipeline stitcher with full-resolution tiled compose.

Registration (features, homography/bundle adjustment, wave correction), exposure
gains and seam masks are computed on downscaled copies. Composition happens at
full resolution in horizontal tiles so peak memory is bounded by one warped
frame plus one tile.
"""
from __future__ import annotations

from dataclasses import dataclass
from typing import Callable, List, Optional

import cv2
import numpy as np

from .session import Cancelled, CancelToken


@dataclass
class StitchConfig:
    work_megapix: float = 0.6
    seam_megapix: float = 0.1
    warp: str = "spherical"        # plane | cylindrical | spherical
    match_conf: float = 0.3
    conf_thresh: float = 0.6
    bands: int = 5
    max_features: int = 1500       # OpenCV zeroes pair confidence when inliers/(8+0.3*matches) > 3
    tile_rows: int = 1024          # output rows composed per tile; 0 = single pass
    ev_comp: str = "gains_blocks"  # gains | gains_blocks | none
    seam: str = "dp_color"         # dp_color | gc_color | voronoi


class StitchError(RuntimeError):
    pass


def _scale(img, megapix):
    if megapix <= 0:
        return 1.0
    return min(1.0, (megapix * 1e6 / (img.shape[0] * img.shape[1])) ** 0.5)


def _ev(kind):
    E = cv2.detail
    if kind == "none":
        return E.ExposureCompensator_createDefault(E.ExposureCompensator_NO)
    if kind == "gains":
        return E.ExposureCompensator_createDefault(E.ExposureCompensator_GAIN)
    return E.ExposureCompensator_createDefault(E.ExposureCompensator_GAIN_BLOCKS)


def _seam(kind):
    D = cv2.detail
    if kind == "voronoi":
        return D.SeamFinder_createDefault(D.SeamFinder_VORONOI_SEAM)
    if kind == "gc_color":
        return cv2.detail_GraphCutSeamFinder("COST_COLOR")
    return D.DpSeamFinder("COLOR")


def stitch(images: List[np.ndarray], cfg: Optional[StitchConfig] = None,
           token: Optional[CancelToken] = None,
           begin_stage: Callable[[str], None] = lambda s: None,
           progress: Callable[[float, Optional[np.ndarray]], None] = lambda f, p=None: None,
           ) -> np.ndarray:
    """Returns BGR uint8 panorama. Raises Cancelled / StitchError."""
    cfg = cfg or StitchConfig()
    token = token or CancelToken()
    n = len(images)
    if n < 2:
        raise StitchError("need >= 2 frames")
    D = cv2.detail
    ws = _scale(images[0], cfg.work_megapix)
    ss = _scale(images[0], cfg.seam_megapix)

    begin_stage("features")
    cv2.setRNGSeed(0)  # deterministic RANSAC
    finder = cv2.SIFT_create(cfg.max_features)
    feats = []
    for i, im in enumerate(images):
        token.check()
        small = cv2.resize(im, None, fx=ws, fy=ws, interpolation=cv2.INTER_AREA)
        feats.append(D.computeImageFeatures2(finder, small))
        progress((i + 1) / n, None)

    begin_stage("match")
    token.check()
    matcher = D.BestOf2NearestMatcher_create(False, cfg.match_conf)
    matches = matcher.apply2(feats)
    matcher.collectGarbage()
    idx = D.leaveBiggestComponent(feats, matches, cfg.conf_thresh)
    idx = [int(i) for i in np.asarray(idx).ravel()]
    if len(idx) < 2:
        raise StitchError("frames do not overlap enough")
    images = [images[i] for i in idx]
    n = len(images)
    progress(1.0, None)

    begin_stage("adjust")
    token.check()
    est = D.HomographyBasedEstimator()
    ok, cams = est.apply(feats, matches, None)
    if not ok:
        raise StitchError("homography estimation failed")
    for c in cams:
        c.R = c.R.astype(np.float32)
    adj = D.BundleAdjusterRay()
    adj.setConfThresh(cfg.conf_thresh)
    adj.setRefinementMask(np.array([[1, 1, 1], [0, 1, 1], [0, 0, 0]], np.uint8))
    ok, cams = adj.apply(feats, matches, cams)
    if not ok:
        raise StitchError("bundle adjustment failed")
    focals = sorted(c.focal for c in cams)
    warped_scale = float(focals[len(focals) // 2] if len(focals) % 2 else
                         0.5 * (focals[len(focals) // 2 - 1] + focals[len(focals) // 2]))
    if cfg.warp != "plane":
        rmats = cv2.detail.waveCorrect([np.copy(c.R) for c in cams], cv2.detail.WAVE_CORRECT_HORIZ)
        for c, r in zip(cams, rmats):
            c.R = r
    progress(1.0, None)

    # Seam/exposure resolution
    begin_stage("exposure")
    token.check()
    seam_ratio = ss / ws
    warper_seam = cv2.PyRotationWarper(cfg.warp, warped_scale * seam_ratio)
    corners, sizes, imgs_w, masks_w = [], [], [], []
    for im, c in zip(images, cams):
        token.check()
        small = cv2.resize(im, None, fx=ss, fy=ss, interpolation=cv2.INTER_LINEAR_EXACT)
        K = c.K().astype(np.float32)
        K[0, 0] *= seam_ratio; K[0, 2] *= seam_ratio
        K[1, 1] *= seam_ratio; K[1, 2] *= seam_ratio
        corner, wimg = warper_seam.warp(small, K, c.R, cv2.INTER_LINEAR, cv2.BORDER_REFLECT)
        mask = 255 * np.ones(small.shape[:2], np.uint8)
        _, wmask = warper_seam.warp(mask, K, c.R, cv2.INTER_NEAREST, cv2.BORDER_CONSTANT)
        corners.append(corner); sizes.append((wimg.shape[1], wimg.shape[0]))
        imgs_w.append(wimg); masks_w.append(wmask)
    comp = _ev(cfg.ev_comp)
    comp.feed(corners=corners, images=imgs_w, masks=[cv2.UMat(m) for m in masks_w])
    progress(1.0, None)

    begin_stage("seams")
    token.check()
    finder_seam = _seam(cfg.seam)
    imgs_f = [i.astype(np.float32) for i in imgs_w]
    masks_s = finder_seam.find(imgs_f, corners, [cv2.UMat(m) for m in masks_w])
    masks_s = [m.get() if hasattr(m, "get") else m for m in masks_s]
    progress(1.0, None)

    begin_stage("blend")
    full_ratio = 1.0 / ws
    warper = cv2.PyRotationWarper(cfg.warp, warped_scale * full_ratio)
    fcorners, fsizes, Ks = [], [], []
    for im, c in zip(images, cams):
        K = c.K().astype(np.float32)
        for a, b in ((0, 0), (0, 2), (1, 1), (1, 2)):
            K[a, b] *= full_ratio
        Ks.append(K)
        roi = warper.warpRoi((im.shape[1], im.shape[0]), K, c.R)
        fcorners.append((roi[0], roi[1])); fsizes.append((roi[2], roi[3]))
    x0 = min(c[0] for c in fcorners); y0 = min(c[1] for c in fcorners)
    x1 = max(c[0] + s[0] for c, s in zip(fcorners, fsizes))
    y1 = max(c[1] + s[1] for c, s in zip(fcorners, fsizes))
    W, H = x1 - x0, y1 - y0
    out = np.zeros((H, W, 3), np.uint8)
    pad = 2 ** cfg.bands
    th = cfg.tile_rows or H
    tiles = [(y, min(y + th, H)) for y in range(0, H, th)]
    bands_arg = int(cfg.bands)
    for ti, (ty0, ty1) in enumerate(tiles):
        token.check()
        py0, py1 = max(0, ty0 - pad), min(H, ty1 + pad)
        roi = (x0, y0 + py0, W, py1 - py0)
        blender = D.MultiBandBlender(0, bands_arg)
        blender.prepare(roi)
        for k, (im, c) in enumerate(zip(images, cams)):
            if fcorners[k][1] + fsizes[k][1] <= roi[1] or fcorners[k][1] >= roi[1] + roi[3]:
                continue
            token.check()
            corner, wimg = warper.warp(im, Ks[k], c.R, cv2.INTER_LINEAR, cv2.BORDER_REFLECT)
            _, wmask = warper.warp(255 * np.ones(im.shape[:2], np.uint8), Ks[k], c.R,
                                   cv2.INTER_NEAREST, cv2.BORDER_CONSTANT)
            # exposure gains were estimated at seam scale; apply at full scale
            wimg = _apply_comp(comp, k, corner, wimg, wmask, corners[k], imgs_w[k], masks_w[k])
            sm = cv2.resize(masks_s[k], (wmask.shape[1], wmask.shape[0]), interpolation=cv2.INTER_LINEAR_EXACT)
            wmask = cv2.bitwise_and(sm, wmask)
            # restrict to the tile (+pad) so memory stays bounded
            r0 = max(roi[1], corner[1]); r1 = min(roi[1] + roi[3], corner[1] + wimg.shape[0])
            if r1 <= r0:
                continue
            sub_i = np.ascontiguousarray(wimg[r0 - corner[1]:r1 - corner[1]]).astype(np.int16)
            sub_m = np.ascontiguousarray(wmask[r0 - corner[1]:r1 - corner[1]])
            blender.feed(sub_i, sub_m, (corner[0], r0))
        res, _ = blender.blend(None, None)
        res = np.clip(res, 0, 255).astype(np.uint8)
        out[ty0:ty1] = res[ty0 - py0:ty1 - py0]
        progress((ti + 1) / len(tiles), cv2.resize(out, None, fx=min(1.0, 800 / W), fy=min(1.0, 800 / W)))
    begin_stage("encode")
    progress(1.0, None)
    return out


def _apply_comp(comp, k, full_corner, wimg, wmask, seam_corner, seam_img, seam_mask):
    """Apply the seam-scale exposure gain to a full-resolution warped frame.

    GainCompensator exposes per-image gains; block gains are applied by
    computing the gain ratio on the seam-scale image and resizing it.
    """
    comp_img = seam_img.copy()
    comp.apply(k, seam_corner, comp_img, seam_mask)
    g = (comp_img.astype(np.float32) + 1.0) / (seam_img.astype(np.float32) + 1.0)
    g = cv2.resize(g, (wimg.shape[1], wimg.shape[0]), interpolation=cv2.INTER_LINEAR)
    return np.clip(wimg.astype(np.float32) * g, 0, 255).astype(np.uint8)
