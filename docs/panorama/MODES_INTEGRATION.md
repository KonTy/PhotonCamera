# Mode-set integration spec (for the Photon owner; nothing here is applied)

Verified in this worktree: `app/src/main/java/com/particlesdevs/photoncamera/api/CameraMode.java` is
`UNLIMITED, RAWVIDEO, MOTION, PHOTO, NIGHT, VIDEO`. Ordinals are persisted (`pref_camera_mode_default`), so **append only**.
Timelapse, night-sky, hyperlapse, slow-mo, screen-off and saved modes do not exist in this source tree; if they exist in the live checkout, apply the same checklist.
Hook lines are in `INTEGRATION.md` (`CameraUIViewImpl.initModeState`, `CameraUIController.onCameraModeChanged`, `CaptureController`).

## Per-mode checklist (identical for PANORAMA and any new mode)
1. Append the enum value + `R.string.mode_*` in `CameraMode`; never reorder.
2. Add a `*ModeState` in `CameraUIViewImpl.initModeState` (visible controls) and a case in `CameraUIController.onCameraModeChanged`.
3. Capture path in `CaptureController` selected by mode; leaving the mode (or back / app pause) calls the mode's `cancel()` and releases locks.
4. Exclusivity: one active session at a time. Stitch/timelapse writers must not run while a video/RAW-video recording is active.
5. Output through the existing MediaStore/gallery path; metadata via `ParseExif` (+ `XmpGPano.insert` for panorama).

## Proposed mode table
| Mode | Capture | Needs from this module | Notes |
|---|---|---|---|
| PANORAMA | Guided sweep, N stills | `PanoramaController` + `StitchPipeline` | Spec below |
| Timelapse / night-sky | Interval stills, AE/AWB lock, fixed focus (infinity for sky) | `PanoramaSession`-style cancel/progress pattern only | Pure scheduler; stack/encode on a worker; cancel = stop scheduler, keep frames |
| Hyperlapse | Stabilised video from stills/gyro | Gyro orientation stream; `BundleAdjust` rotations for stabilisation | Out of scope of this prototype |
| Slow-mo | High-fps video session | none | Capability-gated by `CameraCharacteristics` high-speed ranges |
| Screen-off | Foreground-service capture | none | Must hold wake lock + keep exposure locks; PANORAMA must not be launched screen-off |
| Saved modes | Persist per-mode settings | none | Key by enum **name**, not ordinal |

## PANORAMA wiring (the only mode with code in this branch)
Copy `tools/panorama/java/com/particlesdevs/photoncamera/processing/panorama/*` to the same package under `app/src/main/java`.
Implement `PanoramaController.Host`:
* `lockExposure(b)` -> CaptureRequest `CONTROL_AE_LOCK`, `CONTROL_AWB_LOCK` (and AF lock) on the repeating request; false restores.
* `requestCapture(i)` -> existing still pipeline (`CaptureController.takePicture`), write JPEG/DNG to `cacheDir/pano/<session>/f<i>`, then call `controller.onFrameSaved(path)` on the controller thread.
* `showSweep(SweepUi)` -> overlay: progress ring = `nextShotFraction`, arrow direction, level bar = `rollDeg`, red when `!levelOk`, "slow down" when `tooFast`, counter = `frames`.
* `runBackground` -> single-thread executor; `showPreview/onFinished` must post to the UI thread.
* `engine()` -> JNI/OpenCV `StitchPipeline.Engine` (or `FeatureMatcher`+`HomographyRansac`+`BundleAdjust`+`MultibandBlender` for a pure-Java fallback).
Feed `Gyro` (`getYaw/getPitch/getRoll`, rotation-vector listener) to `controller.onOrientation(yaw, pitch, roll)` at sensor rate (>=50 Hz), FOV from `CameraCharacteristics` (sensor size / focal length).
Controls: shutter button toggles `start`/`finish`; back/mode-change/pause -> `cancel()`. Single-threaded contract: all controller calls on one thread.
Auto-shutter fires on START/SHOOT hints only when roll <= 5 deg and pitch drift <= 12 deg; 25-35 % overlap window, 30 % target.

Tests for all of this: `tools/panorama/run_java_tests.sh` (`ControllerTest`, `LatencyTest`, `EndToEndStitchTest`, ...). Not verified on a device.
