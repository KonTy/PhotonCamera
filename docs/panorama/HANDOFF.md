# Panorama handoff for the Photon owner

## Canonical integration status (2026-11-21)

Panorama is now integrated in the canonical Photon app rather than maintained as
a second capture implementation. `CameraMode.PANORAMA` is appended at ordinal
6; `CaptureController` owns one guarded sweep, the one-shot interval lease, the
locked preview/still recipe, cancellation and the final render. `PanoramaGuidance`
and `XmpGPano` are the retained pure-Java research helpers. The research
`PanoramaController`, session and Java stitch pipeline are not shipped because
their role was replaced by the app's camera lifecycle and `PanoramaNative`.
Their source and tests remain preserved in `panorama-module.patch` and
`tools/panorama/` for provenance.

Every source frame is a single rendered JPEG in app cache, forced per shot
without changing the user's RAW/HEIC preferences. AE, AWB, lens focus and lens
selection remain locked through the sweep. The final JPEG is spherical, receives
copied EXIF plus GPano XMP and is published beside a JSON manifest only after a
successful stitch. Intermediate JPEGs are neither media-scanned nor published
and are deleted after success, failure or cancellation. Arm64 uses the static
OpenCV native implementation; armeabi-v7a has an explicit unsupported stub.

The original handoff below remains as design/provenance context. Its "nothing in
`app/` was touched" statements describe the source research branch, not the
canonical integration.

Everything is new files; nothing in `app/` was touched. Read `OPTIONS.md` (licenses, go/no-go), `DESIGN.md`
(pipeline, memory, benchmark), `INTEGRATION.md` (hook map by real class/line).

## Copy-in Java (pure Java 17, no Android deps)
`tools/panorama/java/com/particlesdevs/photoncamera/processing/panorama/` → `app/src/main/java/com/particlesdevs/photoncamera/processing/panorama/`

| Class | API |
|---|---|
| `PanoramaGuidance` | `overlapForYaw(fov,Δ)`, `yawForOverlap(fov,ov)`, `new PanoramaGuidance(fov).markShot(yaw)`, `update(yaw, dir)` → `START/HOLD/SHOOT/TOO_FAST` (25–35 % window, 30 % target) |
| `PanoramaSession` | `arm() / frameCaptured() / finishCapture(min) / stitchProgress(f) / cancel() / checkCancel() / acknowledgeCancel() / complete() / fail()`; states IDLE→ARMED→CAPTURING→STITCHING→DONE, CANCELLED, FAILED |
| `StitchPipeline` | `new StitchPipeline(session, Engine, Listener).run(frames, tiles, outPath)`; implement `Engine` in the JNI/OpenCV wrapper (features, matchAndHomography, bundleAdjust, exposureCompensation, findSeams, blendTile, encode); `Listener.onStage/onPreview` for UI |
| `ExposureGains` | `solve(meanA, valid)` per-image gains (pure-Java fallback / sanity check for native gains) |
| `DpSeam` | `find(cost[][])` seam per row |
| `XmpGPano` | `buildPacket(outW,outH,hfovDeg,headingDeg,centerPitchDeg)`, `insert(jpegBytes, packet)` (APP1 after EXIF APP1) |

Tests: `tools/panorama/run_java_tests.sh` (JDK 17; 2 suites, all pass) — move into `app/src/test/...` as JUnit if desired.
Reference algorithm/benchmarks: `tools/panorama/panorama_core/*.py`, `pytest` (28 pass), `bench.py`.

## Owner-side edits (see INTEGRATION.md for lines)
1. `CameraMode.PANORAMA` appended (ordinal persisted) + `mode_panorama` string.
2. `CameraUIViewImpl.initModeState` + new `PanoramaModeState`; `CameraUIController.onCameraModeChanged` case; back → `session.cancel()`.
3. `CaptureController`: AE/AWB/focus lock while armed, single-shot stills to cache; `Gyro` quaternion getter feeds `PanoramaGuidance`.
4. NDK: trimmed static OpenCV (Apache-2.0 ≥4.5) + JNI `Engine`; strip-wise JPEG; `ParseExif` EXIF then `XmpGPano.insert`.

## Verification status / caveats
* GPano: verified that the packet is well-formed XML, fields are internally consistent (cropped area inside full pano, centred
  crop), and the APP1 length/placement is correct. **Not** validated against Google Photos or the live Photo Sphere spec text — check once on a device/viewer.
* `StitchPipeline` is tested against a fake engine (order, per-tile previews, monotonic progress, cancel mid-blend, failure); the
  OpenCV math is exercised by the Python reference only. Native build, APK size, device memory/time are **not measured**.
* Naive tiling re-warps per tile (2–6× slower in the prototype): the native engine must warp each frame once per strip.
* Do not push; branch name carries an app-generated prefix that should be renamed via the app before any publication.

## Added: JNI-free blender and homography
* `MultibandBlender.blend(a, b, mask, w, h, levels)`: Laplacian-pyramid blend of single-channel float images (call per channel); can back `Engine.blendTile`.
* `HomographyRansac.fit(src, dst, idx)` / `estimate(src, dst, thresh, iters, seed)`: normalised DLT + RANSAC over supplied correspondences; can back `Engine.matchAndHomography`.
* Tests: `java-test/BlendHomographyTest.java` (run via `run_java_tests.sh`).

## Added: feature matching and end-to-end test
* `FeatureMatcher.detect(gray, w, h, maxFeatures)` / `match(a, b, ratio, maxDist)`: Harris + BRIEF-256 + Hamming ratio/cross-check; output feeds `HomographyRansac.estimate(m.b, m.a, ...)`. Not rotation invariant (guidance keeps roll level). For `Engine.features/matchAndHomography` use this, or OpenCV ORB/SIFT natively.
* `java-test/EndToEndStitchTest.java`: synthetic 3-frame run guidance -> match -> homography -> gains -> DP seam -> multiband -> GPano; mosaic matches ground truth (mean abs err ~0.005). Free 8-DoF chaining drifts ~0.5 px across 3 frames, so real use needs bundle adjustment/rotation-only refinement.

## Added: bundle adjustment and spherical/cylindrical warp
* `BundleAdjust.optimize(rotVecSeed, fSeed, obs, cx, cy, maxIter)`: LM over per-frame rotations (frame 0 fixed) + shared focal, from pairwise matches. Seed rotations from `Gyro` and focal from EXIF/FOV. Noise-free recovery is exact; with 0.3 px noise focal is within ~1% and rotations within ~0.5 deg (focal/yaw coupling at small overlap), so prefer fixing focal from calibrated EXIF when known.
* `SphericalWarp`: `outputToRay`, `rayToOutput`, `sourcePixel` for SPHERICAL (equirectangular) and CYLINDRICAL; `gpano(...)` returns a packet only for SPHERICAL (FullPanoWidth = 2*pi*scale); cylindrical output must not carry GPano (or must be resampled to equirectangular first).
* Tests: `java-test/BundleAdjustWarpTest.java`.

## Full pipeline order and full-res budget (8 GB phone)

Order: capture (AE/AWB/AF locked, gyro guidance, 25-35 % overlap, frames cached as JPEG/DNG on disk) -> features (`FeatureMatcher`/ORB on a
<=2 MP proxy) -> match + RANSAC homography -> `BundleAdjust` (gyro-seeded rotations + shared focal) -> `ExposureGains` (per-frame gain) ->
`SphericalWarp` -> `DpSeam` on the proxy -> `MultibandBlender` per output strip (progressive preview after each strip) -> strip-wise JPEG encode -> `XmpGPano.insert`.

Budget (estimates from the desktop benchmark in DESIGN.md section 6; **not measured on the device**): do all matching/BA/seams at proxy resolution (<2 MP, ~50 MB). For
the full-res compose keep source frames on disk, decode one frame at a time, warp once per strip with an 8-bit RGB strip of 256-512 rows plus
`2^bands` px padding; float working set per strip = out_width x rows x 3 x 4 B (a 20k px wide, 512-row strip = ~120 MB, x2 for the pyramid). Target native peak
<= 1.5 GB (Android typically allows far less than 8 GB per app: plan for a 512 MB-1 GB heap and fall back to smaller strips). The Python prototype peaks at 1.1 GB
(12 MP x4) and 3.3 GB (50 MP x3, float32) tiled, so the native engine must use 8-bit/half buffers and warp-once-per-strip.

Latency (`java-test/LatencyTest.java`, simulated engine): cancel stops within one tile (31 ms for a 30 ms tile); first preview arrives within ~25 % of total time.
Real cancel latency = longest native tile, so keep tiles <= ~200 ms and poll `PanoramaSession.checkCancel()` between tiles.

Licence/notice table: `NOTICE.md` (no borrowed code).

## Added: guided-sweep controller and mode-set spec
* `PanoramaController` (Android-free): `start/onOrientation/onFrameSaved/finish/cancel` + `Host` interface (exposure lock, capture, overlay, executor, preview, engine). Tested by `ControllerTest` (4-frame 150 deg sweep at 30 % overlap, level gate, too-fast, cancel, late-event safety).
* Mode-set spec: `MODES_INTEGRATION.md` (append-only enum, per-mode checklist, PANORAMA wiring).

## Ready-to-apply patch
`docs/panorama/panorama-module.patch` adds the 12 Java files under `app/src/main/java/com/particlesdevs/photoncamera/processing/panorama/` (verified with `git apply --check`; new files only, no existing file changes). Apply: `git apply docs/panorama/panorama-module.patch`. Tests stay in `tools/panorama/java-test` (plain main-class suites via `run_java_tests.sh`); convert to JUnit under `app/src/test` if wanted.

## Projection (fisheye look)

Feature stitching warps onto a cylinder when the yaw span plus the FOV is at most 140 degrees,
and onto the sphere only for wider sweeps. The sphere bowed every horizontal line on ordinary
sweeps and read as stacked fisheye frames. Cylindrical results carry no GPano claim
(`reprojected` stays false); spherical results keep the validated GPano geometry. Host evidence
is synthetic (pinhole wall, straight vertical lines); a handset sweep is still unverified.
