# Panorama: integration hooks in Photon (canonical status added)

## Applied canonical status (2026-11-21)

The hooks below were completed in the maintained app. The stable mode identity
is `built-in:panorama`; UI selection maps to the appended `CameraMode.PANORAMA`
and a dedicated `PanoramaModeState`. CaptureController now dispatches each
guided one-shot through the real Camera2 RAW still/burst path, forces a resolved
JPEG in an app-cache workspace, resumes the locked preview between frames and
uses a cancellable OpenCV arm64 JNI stitch with an armeabi-v7a unsupported
stub. The final output is EXIF + GPano JPEG plus JSON manifest. A new panorama
cannot start until any cancelled native worker has retired.

The source below is retained as the original hook study. References to
`PanoramaSession`/`StitchPipeline` describe the research option; canonical state
is `PanoramaCaptureSession`, and duplicate Java controller/pipeline classes are
not shipped. Actual native-image and gallery/viewer qualification remains a
device-only gate; no APK was installed while applying this integration.

Paths are relative to the repo root; `pc/` = `app/src/main/java/com/particlesdevs/photoncamera/`.
**No existing file was edited** by this task. Line numbers are from commit `b2eff821` (dev).

## Hook map

| # | Where (real file / symbol) | Change |
|---|---|---|
| 1 | `pc/api/CameraMode.java` — enum `CameraMode` (UNLIMITED, RAWVIDEO, MOTION, PHOTO, NIGHT, VIDEO) | Add `PANORAMA(R.string.mode_panorama)`. **The ordinal is persisted** (`PreferenceKeys.getCameraModeOrdinal`, `Key.CAMERA_MODE`, default `pref_camera_mode_default` in `app/src/main/res/values/default_prefs.xml:30`) and also defines picker order via `CameraMode.nameIds()` / `HorizontalPicker.java:206`. Appending at the end (ordinal 6, after VIDEO) is migration-free; inserting earlier shifts users' saved mode. Unknown ordinals already fall back to PHOTO (`CameraMode.valueOf(int)`). |
| 2 | `app/src/main/res/values/strings.xml:146-151` (`mode_*`) | Add `mode_panorama` (other locales fall back to English until translated). |
| 3 | `pc/ui/camera/CameraUIViewImpl.java` — `initModeState(CameraMode)` (~l.79) and inner `CameraModeState` classes `VideoModeState`, `UnlimitedModeState`, `PhotoMotionModeState`, `NightModeState` (l.388+) | Add `case PANORAMA: currentState = new PanoramaModeState();` and a `PanoramaModeState implements CameraModeState` whose `reConfigureModeViews` hides timer/HDRX/fps/EIS entries (same `settingsBar.setChildVisibility(R.id.*_entry_layout, View.GONE)` pattern as the other states) and shows the guidance overlay. The calls at l.173/l.257 need no change. |
| 4 | `pc/ui/camera/CameraUIController.java` — `onCameraModeChanged(CameraMode)` (l.193) | Add `case PANORAMA:` to the pass-through list (it already calls `restartCamera()` → `CaptureController.restartCamera()` l.1820). Shutter is `R.id.shutter_button` (l.46; timer code l.158): in PANORAMA, first tap = arm/start, second = finish. Cancel: `CameraFragment.cameraBackCallback` (l.885) and mode change → `session.cancel()`. |
| 5 | `pc/api/Settings.java:95` — `selectedMode` | No change; `PhotonCamera.getSettings().selectedMode == CameraMode.PANORAMA` is the test. Audit the mode conditionals in `CaptureController` (l.717, 2311, 4036-4037, 4286, 5299) and `pc/processing/parameters/IsoExpoSelector.java` (l.83-250) so PANORAMA takes the PHOTO path with **fixed** exposure. |
| 6 | `pc/capture/CaptureController.java` — `takePicture()` (l.3625), `captureStillPicture()`, `lockFocus()` (l.2470), `abortCaptures()` (l.4378), `restartCamera()` (l.1820), `isZslMode()` | One single-shot still per trigger (no burst). Arm: preview request with `CONTROL_AE_LOCK` / `CONTROL_AWB_LOCK` = true and focus frozen after convergence; suspend `LensSwitchScheduler` while armed; release in cancel/finish. Save frames via the existing JPEG path (`pc/processing/JPEGSaver.java`, `ImageSaverSelector.getImageSaver`) into `cacheDir/pano/<session>/` instead of the gallery. |
| 7 | `pc/control/Gyro.java` — `getYaw()/getPitch()/getRoll()` (l.414-436), rotation-vector listener (l.123), `PhotonCamera.getGyro()`, `register()` (l.187) | Feed `GuidanceEngine.update()`. Gyro exposes damped Euler angles; the prototype wants the quaternion — add a getter (e.g. `getRotationVector()` using `SensorManager.getQuaternionFromVector` on the same `TYPE_ROTATION_VECTOR` event) or port the math to the Euler path. |
| 8 | New package `pc/processing/panorama/` | **Already ported**: copy `tools/panorama/java/com/particlesdevs/photoncamera/processing/panorama/{PanoramaGuidance,PanoramaSession,XmpGPano}.java` verbatim (pure Java 17; tests in `tools/panorama/java-test/PanoramaCoreTest.java`, run with `tools/panorama/run_java_tests.sh`, portable to JUnit next to `app/src/test/java/com/particlesdevs/photoncamera/capture/ZoomSliderMapperTest.java`). Map `PanoramaSession` progress/cancel/error onto `pc/processing/ProcessingEventsListener.java` (`onProcessingStarted/Changed/Finished/Error`); `captureProgressBar` (shown in `PhotoMotionModeState`) can display it. |
| 9 | `app/src/main/cpp/CMakeLists.txt` + `app/build.gradle` (`externalNativeBuild.cmake` 3.22.1, `abiFilters "arm64-v8a","armeabi-v7a"`, minSdk 26) | Add trimmed static OpenCV (OPTIONS.md) + a JNI `PanoramaStitcher` mirroring `stitch.py` (stage callbacks, `std::atomic<bool>` cancel, tile loop). The repo has **no OpenCV dependency today**; this is the biggest decision. Consider arm64-v8a only for this lib to bound APK size. |
| 10 | `pc/api/ParseExif.java` (`parse`, `setAllAttributes`, `buildApp1Segment`, `extractApp1`), `pc/processing/ImageSaver.java` (l.138/175) | After the strip-wise JPEG encode, write EXIF from the first frame via `ParseExif`, then inject the XMP GPano APP1 (DESIGN §5). Publish via `ProcessingEventsListener.notifyImageSavedStatus`. |
| 11 | `pc/gallery/` (`GalleryViewModel`, `ExifDialogViewModel`) | Optional: wide-aspect items; very wide JPEGs rely on tiled decode (SSIV is already a dependency). |

## Top 3 integration steps (in order)

1. **Mode plumbing, no stitching (hooks 1-5):** append `CameraMode.PANORAMA` (keep ordinals), string,
   `PanoramaModeState`, `onCameraModeChanged` case. Verify every existing mode still launches and the
   quick-panel/settings icons remain, not just that the viewfinder renders.
2. **Guided capture with AE/AWB lock (hooks 6-8):** port `GuidanceEngine` + `PanoramaSession` to Java with the
   same test vectors, wire the Gyro rotation vector → hints, lock AE/AWB/focus, save frames to cache,
   cancel on back/mode change. Demo with frames only (no stitch) first.
3. **Native OpenCV stitch + output (hooks 9-10):** trimmed static OpenCV in the NDK build, JNI wrapper of the
   `detail` pipeline with tiled full-res compose, cancel flag and stage progress; write JPEG + EXIF + XMP GPano.
   Gate on measured APK-size and peak-RSS budgets on the target device (not measured here; no device access).

## Constraints respected

* No device, adb, install or flash was used.
* No existing app files edited; all new content is under `docs/panorama/` and `tools/panorama/`.
* The Python prototype is the reference for math/state/pipeline structure; it is not shipped in the APK.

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
