# Panorama design

Prototype of the testable pieces: `tools/panorama/` (`guidance.py`, `session.py`, `stitch.py`,
pytest suite). Java/Kotlin port should reuse the same math and test vectors (see
`tests/test_guidance.py`).

## 1. Guided capture

* **Overlap target 30 % (accept 25–35 %).** For rectilinear frames the pixel shift is `f·tan θ`, so
  overlap vs yaw difference `δ` is
  `overlap = (tan(h) − tan(δ − h)) / (2·tan h)`, `h = FOV/2`; inverse
  `δ = h + atan(tan h · (1 − 2·overlap))`. Example: 65° FOV → 46.8° step at 30 %.
  FOV is along the **sweep axis** (image width in portrait orientation): `fov = 2·atan(sensorDim / 2f)`
  from `LENS_INFO_AVAILABLE_FOCAL_LENGTHS` + `SENSOR_INFO_PHYSICAL_SIZE`/crop region.
* **Yaw guidance:** use `TYPE_ROTATION_VECTOR` (already registered in `control/Gyro.java`, which exposes
  damped `getYaw()/getPitch()/getRoll()`). The prototype takes the quaternion directly and derives
  yaw/pitch/roll of the *camera optical axis* (not Euler of the device) so it is orientation-independent
  once `image_right_dev` is set from the display rotation. Gyro-integrated yaw is a fallback when no
  magnetometer (rotation-vector drifts less than integrating gyro).
* Hints: `HOLD` (<target), `SHOOT` (overlap in [25 %, target]; auto-trigger or pulse the shutter),
  `TOO_FAST` (overlap < 25 % → "move back"), plus pitch drift (±4°) and horizon roll (±3°) flags.
  Wrap-around at 0/360° handled; left/right sweep via `direction`.
* **Horizon level:** roll from the quaternion (atan2 of image-right Z over image-up Z). Show a level line;
  warn, don't block. Pitch is locked to the first frame ±4° for single-row panoramas.
* **AE/AWB/AF lock (critical for blending):** on arm set `CONTROL_AE_LOCK=true`, `CONTROL_AWB_LOCK=true`,
  freeze focus (`CONTROL_AF_MODE_AUTO` after converge, then trigger cancel / `LENS_FOCUS_DISTANCE` fixed),
  fixed ISO/exposure copied from the first metered preview result. Release locks on done/cancel. Also hold
  the same physical camera id (no lens switching mid-sweep; `LensSwitchScheduler` must be suspended).
* Optional later: multi-row (grid) mode; per-frame rotation vector is still stored and reused as
  an initial guess for bundle adjustment.

## 2. Pipeline (OpenCV `cv::detail`, implemented in `stitch.py`)

1. Downscale to ~0.6 MP, SIFT features (cap ~1500).
2. Pairwise matching (`BestOf2NearestMatcher`, conf 0.3), `leaveBiggestComponent` (drop non-overlapping frames).
3. `HomographyBasedEstimator` → `BundleAdjusterRay` (mask: fx, cx, cy, skew-free) → wave correction (horizontal).
   Gyro quaternions can seed `R` to improve speed/robustness in low-texture scenes (future).
4. Warp at seam scale (~0.1 MP) (spherical / cylindrical / plane), **exposure compensation** (`GAIN_BLOCKS`),
   **seam finding** (DP colour; graph-cut optional).
5. Full-res composition with **multiband blending (5 bands)**: seams/gains from step 4 are upscaled and applied.
6. Crop to the largest inscribed rectangle (or keep GPano cropped-area metadata, see §5).

## 3. Full-resolution tiling and memory

Output canvas e.g. 28 000 × 3 000 × 3 B ≈ 250 MB: never hold canvas + blender pyramid + warped frames at once.
`stitch.py` composes **row strips** (`tile_rows`, default 1024) with `2^bands` px of padding so multiband
blending is seam-free across tile borders; each strip warps one frame at a time and is cropped to the
strip. Prototype test `test_tiled_equals_single_pass_closely` shows mean abs diff < 2/255 between
tiled and single-pass output. For Android: stream strips into a JPEG encoder (`jpeg_write_scanlines`, libjpeg-turbo
or `AImageDecoder`-free path) or memory-mapped file instead of a full `Bitmap`; JPEG hard limit is 65 535 px/side.
Use column strips if the canvas is portrait-sweep. Free source frames lazily (decode from disk per use).

## 4. Progressive preview, progress, cancel

* Frames are written to cache storage as captured (JPEG, or the DNG/YUV Photon already produces); the
  stitcher reads from disk so memory is O(1 frame).
* Preview: while capturing, show a low-res (≤800 px) live strip using gyro placement (no feature work);
  while composing, `stitch()` emits a ≤800 px preview after each tile via `progress(frac, preview)`.
* `PanoramaSession` (`session.py`) is the state machine:
  `IDLE → ARMED → CAPTURING → STITCHING → DONE`, `CANCELLED`/`FAILED` terminal, `reset → IDLE`.
  Weighted progress (capture 25 %, features 15, match 10, adjust 10, exposure 5, seams 10, blend 20, encode 5),
  monotonic non-decreasing. `cancel()` is idempotent and thread-safe: immediate in ARMED/CAPTURING;
  during STITCHING it trips a `CancelToken` that the worker checks between frames/tiles (`Cancelled`), then
  `acknowledge_cancel()`. A late `complete()` after cancel resolves to CANCELLED. Cancel must delete temp frames
  and release AE/AWB locks.

## 5. Metadata and output

* **JPEG** (primary): write EXIF from the first frame (`ParseExif.parse` / `setAllAttributes`): Make/Model,
  DateTimeOriginal, focal length/35 mm equiv. (for the *stitched* FOV leave 35 mm blank or set to the
  single-frame value), ExposureTime/ISO of the locked exposure, GPS if enabled, Orientation=1 (already upright).
  Software tag = Photon.
* **XMP GPano** APP1 segment (`http://ns.google.com/photos/1.0/panorama/`) so Google Photos/Gallery shows
  a panorama viewer: `UsePanoramaViewer=True`, `ProjectionType=equirectangular` (only value the spec permits; for
  partial sweeps this is the accepted convention), `CroppedAreaImageWidthPixels/HeightPixels` = output size,
  `FullPanoWidthPixels = round(outW · 360 / hfovDeg)`, `FullPanoHeightPixels = FullPanoWidth/2`,
  `CroppedAreaLeftPixels = (FullPanoWidth − outW)/2` (for a centred partial sweep; use 0 for full 360°),
  `CroppedAreaTopPixels = (FullPanoHeight − outH)/2 − pitchOffset`, `PoseHeadingDegrees` = start yaw.
  `androidx.exifinterface` does not write XMP, so inject a second APP1 (`http://ns.adobe.com/xap/1.0/\0` + packet)
  immediately after the EXIF APP1 (`ParseExif.buildApp1Segment`/`extractApp1` already do APP1 plumbing).
  *(GPano key set recalled from Google's Photo Sphere XMP spec; verify against the spec before shipping.)*
* **Total FOV:** `hfov = (n−1)·step + fov_frame` before crop; estimate from the final canvas width and the
  bundle-adjusted focal (`canvasW / focalPx`) rather than the nominal step.
* **DNG:** stitch from RAW is out of scope for v1 (needs linear-space warp + CFA-free demosaic first). Option:
  run Photon's existing RAW→RGB path per frame (HDR+ pipeline), stitch the processed 16-bit/8-bit RGB, and save
  JPEG (+ optional 16-bit TIFF/linear DNG later). Keep DNG per-frame in the working dir only when the user
  enables "save source frames".

## 6. Memory budget (full-resolution compose)

Assumptions: RGB 8-bit (3 B/px), 8 frames, 360° sweep, canvas ≈ n·0.7·W × H, tile = 1024 rows + 2·2^bands padding,
multiband blender holds ≈ 2× tile as int16 pyramids (≈ 4/3 overhead per level sum).

| Frame | Canvas (≈) | Naive full canvas + blender | Tiled peak (1 warped frame + 1 tile + pyramids + seam masks) |
|---|---|---|---|
| 12 MP (4000×3000) | 24 000×3 000 → 216 MB | ~216 MB + ~860 MB int16 pyramids ≈ 1.1 GB | ≈ 36 MB warped frame + 24 000×1 090×3×2×(4/3)≈ 210 MB ≈ **~250–300 MB** |
| 50 MP (8160×6120) | 49 000×6 100 → 900 MB | ≈ 4.5 GB (infeasible) | ≈ 150 MB frame + 49 000×1 090×6×4/3 ≈ 430 MB ≈ **~600–700 MB** — use `tile_rows` 512 / column strips, ≤ 4 bands, or downscale to 50 % |

Mitigations: strips by default; keep sources on disk; seam/gain data at ~0.1 MP (a few MB); registration at 0.6 MP;
cap output side at 65 535 px (JPEG); on low-RAM devices halve `tile_rows` and bands. Figures are estimates, not device measurements.

### Measured prototype benchmark (desktop x86-64, Python+OpenCV 5.1.0, `tools/panorama/bench.py`)

Synthetic textured scene, plane warp, 30% overlap, 600 SIFT features, peak RSS includes the input frames held in RAM.

| Frames | Output | Single pass | Tiled (512 rows) |
|---|---|---|---|
| 4 × 12 MP | 12 403×3 002 | 4.3 s, peak 1 441 MB | 8.1 s, peak 1 088 MB |
| 3 × 50 MP | 19 810×6 221 | 25 s, peak 4 698 MB | 154 s, peak 3 306 MB |

Findings
* Tiling cuts peak by ~25-30 % here but **costs 2× (12 MP) to 6× (50 MP) time** because every tile re-warps every overlapping
  full frame. The prototype also holds all inputs in RAM and does float32 gain compensation on whole warped frames, so absolute
  peaks are far above the native target. Not a phone number.
* Native implementation must: decode one source at a time from disk, warp each frame **once per strip using `warpRoi`/sub-rect remap**
  (or cache the warp map and remap only the strip), apply gains in 8-bit/int16 per block, and encode strips as they finish.
  Expected native peak ≈ one warped strip of one frame + blender pyramid of one tile (see §6 table).
* 50 MP on a phone should default to a 50 % downscaled compose (≈12 MP-class budget) with full-res as opt-in.
* Frame-dropping risk: with 1 500 SIFT features on a very dense synthetic texture, registration produced a wrong 8 022×5 361 result
  (matches mis-estimated); 600 features was correct. Real scenes are less pathological, but keep the "inlier/confidence sanity check
  + retry with fewer features" fallback and validate output size against expected `(n-1)·step + frame` before saving.
