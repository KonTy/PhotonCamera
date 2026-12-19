# Integration checklist (Panorama + mode set), for the Photon owner

Both patches add new Java files only and apply cleanly (`git apply --check`) against local `dev` and two other local branches. Nothing was compiled inside `app/`, and nothing was run on a device.

1. `git apply docs/panorama/panorama-module.patch` adds 12 files under `app/src/main/java/com/particlesdevs/photoncamera/processing/panorama/`. Implement `PanoramaController.Host` (capture, AE/AWB lock, gyro feed, MediaStore output).
2. `git apply docs/modes/modes-module.patch` adds 7 files under `.../processing/modes/`.
3. `CameraMode` (persisted by ordinal): append new values only. Key saved modes by name (`SavedModes`).
4. UI hooks: `CameraUIViewImpl.initModeState`, `CameraUIController.onCameraModeChanged`. Add a "Modes" button that opens the tile sheet built from `ModeCatalog.tiles(slowMoSupported, hasGyro, fgServiceAllowed)`. Spec: `docs/modes/MODES_SPEC.md`.
5. Capture hooks: `CaptureController.takePicture` / `abortCaptures` for cancel, and `Gyro` for orientation. Write metadata through `XmpGPano`. Spherical output only, not cylindrical.
6. Manifest (only if screen-off is enabled): foreground service, `WAKE_LOCK`. No network permission is needed. Everything is offline.
7. Licence: `docs/panorama/NOTICE.md`. No third-party code is borrowed. The OpenCV Apache-2.0 option, if adopted later, needs a notice entry.
8. Tests on the host: `tools/panorama/run_java_tests.sh` (7 suites: guidance, cancel/progress, gains, seam, blend, GPano, latency) and `tools/modes/run_java_tests.sh`.
9. Not verified: on-device memory/time at 12-50MP (the budget in `DESIGN.md` is an estimate), the Google Photos GPano key set, and the native build.

## Camera path note (0.6x / camera3)
The stitcher is camera-agnostic: the Host supplies the active lens's horizontal FOV (`Host` FOV/focal input) and frames. Use the 0.6x lens's own FOV for yaw-step math (a wider FOV gives a larger step at the same 30% overlap), and lock AE/AWB on that camera id. Nothing here opens or probes other camera ids, so the unavailable Camera2/1x provider is not retried. Output is a JPEG saved through the app's existing save path. The module has no audio code, so USB-C and Bluetooth audio routing is unaffected.
