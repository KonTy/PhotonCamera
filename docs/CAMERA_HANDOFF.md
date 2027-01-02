# Camera consolidation handoff

## HARD REQUIREMENT: menus never disable options (also in AGENTS.md)

- Never disable, grey out or hide a menu option in any camera mode.
- Picking a conflicting option (240 fps slow-mo, 8K60, 8K 4:2:2, ...) shows a confirmation dialog listing the exact changes. Yes: apply it and set every conflicting setting to the highest compatible value per `VideoRules`. No: keep the previous selection.


## Device capability probing (row 42)
- `probe/ProbeSuite` state machine + `Store` (key `probe_results_v1`, per device+ROM+app fingerprint); `DeviceProbes` real Camera2 probes; UI in Settings > Setup > Device capability test.
- Lens probe tries YUV, JPEG, PRIVATE. Video probes fall back to the exact regular Video Lab session when a mode is not advertised (4K60/8K). HFR sets capture/operating rate keys and reports the HAL capture-result count.
- 8K/APV 8K probes drain the encoder and write no file (nothing to delete).
- `ProbeGate`: FAILED/UNSTABLE/disabled results make the matching resolution/fps/codec/HDR choice a `conflict` (selectable, confirm dialog, switch to highest verified combo). Nothing is greyed out. "Disable mode" is the persisted flag read by the same gate.

- 27775 (not live-verified): lens probe is tolerant of `onCaptureFailed` when a later frame completes and iterates `DeviceProbes.candidates` (YUV/JPEG/PRIVATE/RAW, ~640x480 and ~1280x720, max 5). HFR probe tries the record surface alone, then adds `DrainedPreview` (EGL pbuffer + `updateTexImage`), because an undrained SurfaceTexture stalled the camera (0 frames). Lens 1/lens 6/HFR still need a live rerun.

## Preview provider CPU (27775, not live-verified)
- Baseline on 27774: `vendor.qti.camera.provider` ~125-130% in Photo and in Video 8K60, 0% with Photon closed; Photon ~25%.
- Cause found: `getSelectedFpsRange()` returned the global fps (60 from the video setting) for the Photo/Night/Panorama preview. `PreviewFpsPolicy.useAutoRange` now selects the auto range (max <=30) for those modes when not recording; Video is unchanged.
- The repeating preview request enabled `STATISTICS_LENS_SHADING_MAP_MODE_ON`; it is now set only when not recording and not in video mode.
- Preview YUV/RAW ImageReaders are only capture targets (repeating target only in ZSL) and were left alone; face detect is already OFF in the repeating request. Re-measure on the phone; if still high, next suspects are the 4080x3064 RAW16 stream and the Video preview fps.

## HFR crash guard (not live-verified)
- Live 27779: a constrained high-speed session (hfr-120 and hfr-240) SIGABRTs `vendor.qti.camera.provider` (`raise` <- `CSLAcquireDeviceHW` <- `SensorDevice::InitializeHardware`); camera 0 is "unknown device" for ~6 s. Build 28938 also guards regular high-rate trials after a 720p240 provider crash and removes the debug override. See [measured limits](VIDEO_EDGE_MATRIX.md).
- 120/240 fps picks now have no high-speed table, so they fall back to the regular-session 4K ceiling via the existing confirm dialog.
- Not done: the idle Video session (2560x1920 photo surface + RAW reader) is the LIVE_MODE dual-surface design for instant Photo/Video switching (`prepareIdleDualPreview`); trimming it would reintroduce a reconfigure on every tab switch, so it was left pending a phone A/B of CPU vs switch latency. 30 fps idle preview not attempted for the same reason.
- Saved high-speed clamp (not live-verified): `VideoStart` builds `VideoInput` in a try; on `IllegalArgumentException`/`IllegalStateException` it calls `PreferenceKeys.clampSavedHighSpeed()` (clears the Lab slow-motion flag, sets fps mode 3 = 60 fps when the saved fps is >60 and `HighSpeedGuard` blocks), toasts, and retries once. Only the pure helpers (`HighSpeedGuard.clampedFpsMode/clearsSlowMotion`) have host tests.
- Debug A/B (gated by the `lapse_segment_seconds` file, session-only, always `-p com.particlesdevs.photoncamera`): `DEBUG_PROBE --es idle baseline|noraw|fps30|both` (`IdleDebug`: omit the RAW surface from the idle dual session / force a 30 fps idle Video range) and `--es mode photo|video` (same `selectCaptureMode` path as the tabs; logs `mode X begin` and `call_ms`). `ab_turn.sh` (session files) runs all four variants with no UI taps: provider CPU in Video idle and Photo, switch time from the app's logs (`mode begin` -> next `Rendered preview frame`; `none` means no new first frame was needed), and `dumpsys media.camera` stream/frame counts to show whether the 4080x3064 RAW reader is a repeating target or only configured. Decide on trimming/30 fps from those numbers.
- **30 fps idle Video preview (CANDIDATE, not qualified, not for image promotion).** Live 27787 A/B (`ab_turn.sh`), provider CPU Video idle / Photo: baseline 132% / 58%, noraw 132% / 63%, fps30 102% / 60%, both 98% / 64%. RAW reader removal gave nothing; the 30 fps cap saves ~30 points. Change: `IdleDebug.idleCapFps` (now OFF by default so production behaviour is unchanged until live recording evidence supports it; `--es idle fps30|both` opt in, `default|baseline|noraw` = cap off) caps the repeating range to 30 only when Video mode, not recording and the selected rate is 60 (fpsMode 3); 24 fps, high-speed, lab/hike/RAW/lapse routes and Photo are untouched, dual surfaces and the RAW reader are kept, and recording restores the selected rate through `getSelectedFpsRange` with no session rebuild coded for it. Pending scheduled live check on 8K60 comparing baseline vs capped: record-start latency, initial frames and sustained cadence. Roll the default back if it adds a reconfigure, visible glitch or latency regression. Caveat: the 24 switch timings (`first_frame_ms=none`, `call_ms` 7-13) only show that no new-first-frame log line occurred (the dual-surface switch reuses a running stream) and measure the mode-commit call; they do not measure physical render/display latency. Photo Sequence: stored `sequence=1` maps to Off in `CameraQuickSettings` (interval 8 s preserved).

## Label rotation after window flips (not live-verified)
- Report: phone placed USB-right, labels did not flip. Source audit (no device evidence yet): `UiOrientation` kept a window-relative quarter and rebased it in `onDisplayRotationChanged`; a sensor event delivered after the window flipped but before that callback was compensated twice, leaving labels 180 deg off. It now tracks the absolute pose and derives the label rotation from the display rotation current at each update, so event/callback order cannot matter. `WindowOrientationPolicy`, preview geometry, touch mapping and media orientation are unchanged. A leftover `UI_ORIENTATION_TEST` override (sensor ignored) is now cleared on every resume. Each application logs `PhotonUiOrientation labels rotation= deviceQuarter= display= windowReverse=`.
- Host tests cover portrait -> USB-right and USB-right -> portrait -> USB-left -> portrait with window-flip ordering. Still needs a physical sensor-driven check (ADB display rotation is not equivalent).

## Video provider CPU and HFR probe findings (offline, 27775 follow-up)
- Video preview size is already capped: `matchVideoPreviewSize` limits it to <=1920x1080 (`VIDEO_PREVIEW_MAX_AREA`), so shrinking the preview will not lower the ~128% video provider CPU. Remaining suspects: sensor/ISP mode chosen for the idle video session (check `dumpsys media.camera` streams in Video mode for an 8K recorder-sized stream) and the fixed 60 fps range. Measure live before changing; a 30 fps idle range only pays off if the record-start reconfiguration adds no start latency.
- Camera 0 advertises `availableHighSpeedVideoConfigurations` (e.g. 3840x2160 and 1920x1080 at 60-120, fixed 120/120) and CONSTRAINED_HIGH_SPEED_VIDEO, so the vendor does expose HFR; the probe still gets 0 capture results. The HAL log during the HFR probe shows the sensor starting with `num_batched_frames` 2 then 4, so the session reaches the sensor and results/buffers do not reach the app callback. The real app submits the first high-speed request with preview + recorder targets and later ones recorder-only; the probe uses a MediaCodec surface with one request list. Next step: mirror the real app's two-target list (`recorderCounts`/`targetCounts` logic near `createHighSpeedRequestList`) and use MediaRecorder's surface as the app does.

## 27729 window orientation, ModeChipPolicy, test-phone notes

- Window orientation: `CameraActivity` is always landscape. `WindowOrientationPolicy` (fed by `OrientationEventListener`, hysteresis 35/55 degrees) requests REVERSE_LANDSCAPE only for USB-left landscape (~90 degrees); portrait, upside down and USB-right request LANDSCAPE, flat readings keep the state. The old SENSOR_LANDSCAPE left the bottom controls at the top after the sequence landscape(USB left) -> portrait. Icons counter-rotate via `UiOrientation`; EXIF comes from `Gravity`. Real-hold sequence is still unverified on hardware.
- `ModeChipPolicy` is the one table of quick chips per mode (hiding irrelevant chips, never greying; hidden chips keep saved values). The slide-out settings bar was removed: the top-bar chips and the side rail are the only controls (METER and GRID on the rail, battery saver in Settings). Legacy top-bar button visibility, which gates the FPS/timer/quad/flash chips, is set per mode in `CameraUIViewImpl` `*ModeState`.

| Mode | Visible chips (bar order) |
|---|---|
| Photo | PIPELINE, RESOLUTION, OUTPUT, COLOR, FPS, FOCUS, AF_AREA, METERING, BRACKET, SUBJECT, RESPONSE, SEQUENCE, INTERVAL, TIMELAPSE |
| Night | as Photo without SUBJECT/RESPONSE, plus ASTRO |
| Unlimited | PIPELINE, RESOLUTION, OUTPUT, COLOR, FPS, ASPECT, FOCUS, AF_AREA, METERING, BRACKET |
| Raw video | PIPELINE, RESOLUTION, OUTPUT, COLOR, FPS, ASPECT, FOCUS, AF_AREA, STABILIZATION, BITRATE, BRACKET |
| Video | Raw video chips without BRACKET, plus SCREEN_OFF, SUBJECT, RESPONSE |
| Slow-mo (Video Lab) | PIPELINE, RESOLUTION, FPS, ASPECT, FOCUS, AF_AREA, BITRATE, SCREEN_OFF (fixed AVC SDR8, silent, no tracking) |
| Hyperlapse | PIPELINE, HYPERLAPSE_SPEED, BITRATE, FOCUS, AF_AREA |
| Super steady | PIPELINE, SUPER_STEADY_PRESET, BITRATE, FOCUS, AF_AREA |
| Panorama | PIPELINE, RESOLUTION, COLOR, ASPECT, FOCUS, AF_AREA, METERING |

- `ModeChipPolicy` is the single canonical chip table. It drives the quick-settings panel directly (`visible`) and the visible top bar, the registry overlay strip (`ControlLayoutConfig` + binding `available()`), through `filterOverlay`, which maps overlay ids to the same fields (fps->FPS; quad/format/codec->OUTPUT; bit_depth->COLOR; stabilization->STABILIZATION). Hyperlapse therefore hides fps, quad, format, stabilization, codec, bit depth (fixed 30 fps HEVC SDR8, silent); Slow-mo (Video Lab) hides quad, format, stabilization, codec, bit depth (fixed AVC SDR8). Photo, Night and plain Video overlays are unchanged. Super steady and timelapse/lapse-video rows are not yet narrowed (owned with the lapse session). Hyperlapse BITRATE stays (CaptureController caps the pref).
- Phone scripts: after a run the screen is off with stayon false; `dumpsys power` reports `mWakefulness=Dozing` on this device, which is accepted (not Asleep).

## 27617 capability matrix + confirm-and-switch (8K)

- `VideoRules` (processing/encoder) is the single evaluator for size, fps, color, codec and bitrate; its limits and measurements come from `app/video-profiles/*.json` (see the README there). On this phone APV and HEVC are both offered up to 60 fps at 8K. Unlisted or previously failed modes are tried at record time and fall back only after a real failure.
- Stills are processed later, one at a time, on `STILL_SAVE_QUEUE` (interval and handheld Night shots excepted). Each shot carries a `ShotSettings` copy, and `PhotonCamera.getSettings()` returns that copy on the thread processing it. New processing code must not read live camera state (`CaptureController.m*`, `IsoExpoSelector` statics); add it to `ShotSettings`. `ReaderHold` keeps the 50/200 MP reader open until its frames are read.
- No option is ever disabled. A conflicting pick (FPS 60 while APV; codec APV while 60 fps) goes through `ConflictConfirm` (AlertDialog registered by `CameraFragment`): Yes applies it plus the compatible settings (HEVC, SDR 8-bit, bitrate clamped to 200 max), No changes nothing. Without a handler (tests) it applies directly.
- Coverage: every disabled Video RES/FPS/COLOR/OUTPUT/BITRATE choice (including 120/240 fps slow-mo) is rendered as a selectable conflict choice and goes through `resolveVideoPick` and the confirm dialog (`CameraQuickSettings` choice list, `open.conflict`).

## APV live results (27753-27757)

- 4K30 APV clip: apv 3840x2160, ~30 fps, ~350 Mbit/s (AUTO <=398M), 241 frames/8 s. 8K30 APV recorded earlier.
- APV keeps its codec on a resolution or fps pick up to the profile's `apvMax` (60 on this phone).
- Lab + APV: the FPS chip shows the capped (30) fps instead of the stale lab value, since the recorder ignores lab fps above the APV limit (8K APV live clip: 7680x4320, ~29.7 fps, 971 Mbit/s, clean).
- Lab-mode FPS pick now also writes the fps mode, which the APV recorder reads (lab fps alone gave 30 fps).

## 27597 APV 10-bit 4:2:2 video codec

- Codec picker gains "APV 10-bit 4:2:2" (pref `pref_video_apv_key`, boolean, default false; existing HEVC/HDR prefs untouched). Shown only when `ApvRecorder.isAvailable()` (Android 16+, hardware `video/apv` encoder, prefers `c2.qti`).
- MediaRecorder has no APV encoder, so `ApvRecorder` runs MediaCodec (surface input, VBR, APVProfile422_10) + MediaMuxer MP4 + AAC from AudioRecord. `VideoInput.apv` routes `prepareApv`/start/stop/release in `CaptureController`; `exact()` is false for APV.
- Auto bitrate: `VideoCodecOptions.apvAutoBitrateMbps` (~1.6 bit/px, 1.2 above 20 MP; 4K30=400, 4K60=800, 8K30~1.2 Gbit/s).
- Camera input stays the camera's normal output; the encoder converts to 10-bit 4:2:2 internally.
- Not applied for Super steady, Hyperlapse, Video Lab or qualification.

## 27595: user resolution is never overwritten by modes; frozen-frame cover

- The **Video → STEADY** menu differs from the standalone Hike/run recipe. Super steady and Horizon lock move the current video configuration to at most 4K30 SDR. OIS only uses the lens without HAL EIS, Standard requests the lens and HAL EIS where supported, and Off parks OPPO OIS. Test native modes before switching to gyro modes if comparing at 8K60.
- PMA110 can advertise only OFF for optical stabilization. Check actual capture results for `android.lens.opticalStabilizationMode` and `com.oplus.ois.control.mode` (0 normal, 1 parked). A successful request is not an optical bench measurement. Compare identical handheld shots of a fixed, detailed subject at the same focal length, exposure and frame rate.
- Gyro modes leave independent lens motion off. The finder uses a causal centre-row approximation; the encoder uses delayed per-row GPU correction. Preserve sensor timestamps for gyro matching, then convert REALTIME to MONOTONIC only when presenting to MediaRecorder. Test after device sleep: compare audio/video start times and durations, and inspect `EisGl` final warped/reused counts. Auto framing needs the same clock conversion.
- `CaptureModeOverrides` stores the values it staged (`capture_mode_staged_v1`); `recover()` restores only keys that still equal the staged value, so user edits made inside the mode survive a crash.
- `PreviewBlackout` now freezes a 96px PixelCopy of the last GL frame, scales it up (soft) and dims it instead of showing black; black remains the fallback if the copy fails. Timeouts and `PreviewFrameWatchdog` unchanged.

## Settings registry (2026-12-07)

`ui/settings/SettingsRegistry.java` is the single place that decides where each
setting lives. Widgets (title, summary, entries) stay in `res/xml/preferences.xml`;
`SettingsLayout` rebuilds the inflated tree into Sony-style tabs and groups
(Shooting, Exposure/Color, Focus, Playback, Setup, My Menu). To move a setting,
change its `group` id (and the group's `Tab`) and its `order`; no pipeline code
reads the registry. Each entry carries mode (still/movie/both), processing path
(HDR+/JPEG) and an `advanced` flag; the Setup switch `pref_show_advanced_settings`
(default off) reveals advanced entries and every mode's entries. `MY_MENU` is a
plain key list. Pref keys and defaults never change: `SettingsRegistryTest` checks
every XML key is registered exactly once with the XML default.

## Lighthouse (LineageOS) is not guarded (2026-12-04)

`CameraProviderRouteGuard` was written for stock ColorOS CPH2841, where opening
physical camera2/4 or logical0 crashes the vendor provider in `camPDInit`. The
self-built LineageOS `lighthouse` image spoofs that exact fingerprint, so the
guard also fired there and hid 1x/3x. The guard now applies only when `Build.ID` and `Build.VERSION.INCREMENTAL` also
match the stock fingerprint segments (lighthouse has its own; apps cannot read
`ro.lineage.*` under SELinux; a runtime with unknown identity stays guarded). Stock-ColorOS
protection and the notes below are unchanged. Versioncode 27406.

## Current OPPO lens-route boundary (2026-11-23)

Release27355 is installed in place with UID10194, original first-install/data
identity and byte-equal SHA256
`552196c3341feea6931aa842855f7c83c7bef948ad36cc43473f19ed9a1bca02`. For the
exact CPH2841 firmware, the UI still exposes only0.6x/camera3 and
9.8x/camera5; physical1x/camera2,3x/camera4 and bare/default logical0 remain
rejected before provider open. Both debug/release matrices pass1,426 cases
with zero failures/errors and16configured skips.

The settings file copied into the27355 preinstall receipt was not freshly
captured at install: `PCAM_BKP_20261122_27337_PREINSTALL.json` metadata says
2026-11-22 23:03:46.509 PST (1795417426509ms), and it was merely copied on
2026-11-23 05:29:26.432 PST. It remains restore-readable recovery evidence
(105 main preferences,6 lens records), not a current27355 admission snapshot
and not admission for any later write. No fresh framework Photon backup was
available; LocalTransport restore set1 remained active.

The earlier unlit27354 dark sample is retained as a diagnostic observation, not
the current live-acceptance result. Its return/black-preview classification is
superseded by27355. PID14766 produced camera3 CaptureResult
timestamp8782825610614 and owned texture timestamp8782791785614. MainRenderer
captured the same buffer's `getTransformMatrix()`, bound `sTexture` at
location7 to texture unit0/name1, and GL program3 completed a2112×1188 draw with
`glError=0`. The post-draw listener fired at the same texture timestamp and the
controller recorded `Rendered preview frame`. The framebuffer OES sample was
near-uniform black in that unlit run (luma4–9, mean5.72, variance0.67); it did
not prove a producer-content, route or handback failure once controlled light
was applied.

The retained27354 dump is now conclusive: PID17388 main held controller
`mVideoLock` and waited for `MainRenderer`; GLThread held `MainRenderer` and
waited for that same controller lock; CameraBackground waited behind it. This
was not a handler-join trace. 27355 snapshots first-preview callbacks outside
the renderer monitor, rejects stale listener generations, and uses
`quitSafely()` with no ordinary callback-join waiter while retaining RAW and
diagnostic drain ownership.

The 27355 live gate passed the exact routes. Saved RAW Video cold-launched
camera5 and resumed after Home in the same PID18971 without recording. A Photo
IMAGE_CAPTURE cold open also rendered nonzero camera5 producer output. The first guarded5→3
return completed in PID19387 with camera3 open, camera5 closed and the
same retained ANR timestamp (the preinstall27354 05:28:03 record). The symmetric
Photo3→5→3 repeat completed again with no new ANR. On camera5, the scene-only
OFF crop was mean4.1734/255 and Torch ON was mean146.7155/stddev3.6542,
unique1,254; restoring OFF returned to4.1693. Camera3 Torch ON was
mean51.1366/stddev35.0819, unique14,188, and OFF was4.9476. The final return
landed camera3 with Torch OFF and real route ownership.

Photo camera5 Home→resume is now separately closed. Camera5 was lit before
Home; all camera clients closed while Home, PID20753 stayed alive, and an
explicit IMAGE_CAPTURE re-entry returned HOT to the existing Photo task with
camera5 reopened, camera3 closed and no new ANR. The uncontaminated scene ROI
was mean142.5033/255,stddev4.3396 before Home and mean142.4695,stddev7.3642
after resume. It was a lit textured field, not an identifiable in-focus target.
The current physical setup cannot be repositioned or supplied a9.8x target
through ADB, so identifiable scene-detail acceptance remains a physical
positioning blocker; no renderer fix is proposed.

The timed follow-up proves persistent viewport shrink on installed27355. The
before-Home sharp area was approximately1,334×750 in the2,000×909 capture,
while HOT re-entry remained approximately563×316 at0.503s,2.402s and10.786s;
A/Fn moved with the smaller16:9 frame. The host race is now reproduced:
external-capture mode can expose a transient portrait Resources orientation
while `CameraLayout.isLandscapeLayout()` still owns the retained landscape
constraints. `CustomBinding.setAspectRatio()` trusted Resources alone and wrote
the9:16 portrait ratio into that active landscape owner, reducing a3,056-wide
viewfinder to783 in the regression. Current source also checks the layout
owner's state before writing; the focused red/green regression and full
debug/release matrices pass1,427 cases with16skips. This fix is not built or
installed, so the27355 viewport result remains failed and no device recovery
claim is made.

The offline packaging gate is closed with a narrow opt-in on the existing
pipeline. `:app:packageDebug -PcameraUnsignedVerification=true` clears the
selected debug signing config, refuses injected signing and rejects
assemble/release task graphs, including dry-runs. Presence-only rejection
covers effective project properties from command `-P`,
`ORG_GRADLE_PROJECT_*`, `-Dorg.gradle.project.*` and user
`gradle.properties`; values are never read or printed. The retained offline
test `tools/test_unsigned_verification_guards.py` covers those four channels
plus assembly/release rejection in five dry-run cases. It produced the explicitly
named unsigned artifact
`app/build/outputs/apk/debug/PhotonCamera-0.9727356-debug-unsigned-verification.apk`
with SHA256
`a5e97cf530bef11b73e146f9342b2bb08b5dcded701556761af27bd90429cf19`.
The APK is81,463,543bytes, contains no signature entries, has nine arm64 and
eight armv7 native members, passes zip alignment and is not an install or
release candidate. The27355 release output remained absent and
`version.properties` stayed byte-identical.

The subsequent saved-mode provider-route repair is source newer than that
artifact. `CameraUIViewImpl.requireSavedSensor()` rejects the guarded OPPO
0/2/4 route before recall journal, settings, ticket or rebind mutation, and
`CaptureController.beginSavedModeRecall()` independently refuses the same route
before reserving recall ownership. The supported-route recall sequence remains
unchanged. The focused UI/controller/route-guard matrix passes10/10 in both
debug and release.

The explicitly admitted normal release assembly completed in36s. It produced
`app/build/outputs/apk/release/PhotonCamera-0.9727356-release.apk` for
`com.particlesdevs.photoncamera`, versionCode27356/versionName0.97,72,953,469
bytes and SHA256
`bb0f0a1492f518177f75e2f5dd97312c07966f14f86deb820c58bfda6bc06fe2`.
Both arm64-v8a and armeabi-v7a are present, ZIP/zipalign pass and apksigner
verifies one APK-v2 signer with certificate SHA256
`255cb09eaddd26a9cc680786e4985372cf24d0e54bb120fc44d48f3273ff3956`, exactly
matching the installed signer. The packaged `classes.dex` SHA256 is
`8a347c4cb953d637c041ca85d80246e66f068df24e3cb3970526c497cb9f51fb`, byte-equal
to the14:26:41 current R8 output. Its mapping retains source174-175 for
`CustomBinding.rememberAspect/isLandscapeLayout`, source10398-10401 for the
controller saved-route guard before recall ownership and source337-340 for the
UI saved-route guard before mutation.

The build source receipt was captured at2026-11-23T22:25:24Z on branch`dev` at
HEAD`5f715d90ec73956c2abefcc2f20e6e0f9a97819d`. Tracked diff-vs-HEAD SHA256 is
`582d06766ba089ef381525e27dcbe50769c99d3d45a682cfe764bb882cec19cf`, the1201-file
untracked manifest SHA256 is
`bddcd78d0a5e15595de337a6100e100333497d61dca76617d4c7be49fb58f6c6`, porcelain
status SHA256 is
`5ae34effcb3a56bc42f0d92578272d622de3242bab536f6166825d3ab8d4fb25`, and the
receipt-file SHA256 is
`eecd30f4609c3ac6ab855ab550ed26ece0a8d453c673b5925700a4d96d768832`.
The normal build advanced`version.properties` to27357 after packaging27356.
No ADB, install or image action occurred. A separately admitted install is the
next exact device gate; the same signer avoids a data-wipe branch, but it does
not itself authorize that install.

Post-build23:17 source hardening is newer than27356. An authorized duplicate
screen-off `START` after foreground promotion is now idempotent: it retains the
active lease and notification and cannot stop the recorder;15 focused service
tests pass. Super Steady now creates the physical-producer witness only inside
the owned recorder/Camera2-alignment pipeline: public caller strings, PTS-only
alignment, dimensions and local hashes stay`UNVERIFIED`;10 focused
capability/planner/pipeline tests pass. The27356 APK is consequently
source-stale. The exclusive23:35:08Z host window was then used for one
retained-landscape regression at
`app/src/test/java/com/particlesdevs/photoncamera/ui/camera/LandscapeCameraLayoutTest.java`
as
`realModeToggleCannotOverwriteRetainedLandscapeGeometryDuringTransientPortrait`.
It constructs a real`CameraUIViewImpl`, not a CALLS_REAL_METHODS mock, using the
actual inflated binding while surrounding listeners/drawables are hosted
fixtures. It drives`CameraUIViewImpl.initModeState(PHOTO→VIDEO→PHOTO)` while
Resources expose portrait orientation but`CameraLayout` still owns landscape,
asserts the live viewfinder/frame/container constraints after each binding and
then checks a normal portrait transition. The exact focused selector passed1/1
in6.044s with0skips/failures/errors.

The same fence then ran exactly one guarded
`:app:packageDebug -PcameraUnsignedVerification=true`. It produced
`app/build/outputs/apk/debug/PhotonCamera-0.9727357-debug-unsigned-verification.apk`,
81,481,975bytes, SHA256
`091f1523e988987ebc63b3fbc5a98e713ba132cbbf493c2fe4ac147a2e7e541e`,
package`com.particlesdevs.photoncamera`, version27357/0.97, target35/compile36.
ZIP validation and zipalign pass; native members are9 arm64 plus8 armv7.
apksigner exits1 with`DOES NOT VERIFY / Missing META-INF/MANIFEST.MF`, and no
signature entries exist. The counter stayed27357 and its source receipt
bookends match:
HEAD`5f715d90ec73956c2abefcc2f20e6e0f9a97819d`, tracked diff SHA256
`3a207a12fb0c819337a5c85865d59c47ead4a2cc08a00a00895d03c9d4f5bc08`,
untracked manifest
`4e97cfaa153f1c3cd5d3bbeadd3f4a64979530cd41cf79151438d3e9a80ee932`, porcelain
SHA256
`1237f9076ab94df5e31f485b837cb23df9ed2f71618967e1c23fe76a846bd223`.
Signed27356 remains byte-unchanged at
`bb0f0a1492f518177f75e2f5dd97312c07966f14f86deb820c58bfda6bc06fe2`.
The compiler handback is complete: no active Gradle/compiler/aapt2 invocation
remains. No release assembly, signing, version bump, ADB, install or image
action occurred.

The reviewed autofocus terminal-return delta is now integrated in canonical
`CaptureController.waitingLockProcess`. The pinned production preimage SHA256 is
`745afddd1a71b1271e6f6c5ca29fe42c9bafe86ad1e0c837b73f7c1097760964`; the
postimage SHA256 is
`79cac6a9f676ad80266a1c9467119aa1aaceac4de5b1ce5dbf5c7b532717c494`. The
only delta is `return;` immediately after the existing expired-wait release
`captureStillPicture()`. Reverse application of that one-line patch passes. The
existing 100ms `PRECAPTURE_TIMEOUT_MS`, release fallback, non-timeout AF-lock and
AE-convergence/precapture branches, manual/fixed admission, RAW ownership, ZSL
direct-capture route and interval owner remain unchanged. The mock-based private
regression is intentionally not integrated: clearing the reader and fabricating
AF/time values proves fall-through control only, not the vendor callback
boundary.

Unsigned27357 and signed27356 remain byte-identical, but27357 is now evidence
only for the previously recorded pre-AF-return/trace source snapshot. It is not
an AF-fixed or traced artifact; no replacement APK was built.

The completion-aware AF trace is now integrated as default-off source. It uses
the existing `CAMERA_STARTUP_TIMING` / `PhotonStartup` opt-in and does not change
the terminal return, timeout, ownership, request timing or submission behavior.
Private patch
`3240b617c30fa32ce2cd256a5a31ee4d1d0ce09f4015a3e38b4a98f49026903e`
reverse-checks against the current tree, and the matching private pre/postimages
compare byte-for-byte with the canonical source.
Current source postimages are `CaptureController`
`18ba567b29e95000d65d5be1af08b5fd7d7bea16e2718e4315e29e84f97c9ed8` and
`CameraStartupTiming`
`712f859f64d90f27c9e449d9de886ff88ccc7cc760da20d3f0117f701e157394`. One
immutable trace is created only for a real locked callback with known AE state:
the diagnostic callback ID binds actual frame/sequence, request revision/hash,
run/open token, exact origin session/request, owner gate, AF/AE, bounded elapsed
wait and callback state. AE/still submission records the exact live session,
request and returned sequence; completion/abort records only the matching owned
submission sequence. A session replacement abandons any pending trace. Default-off
calls allocate no trace/submission holder. The run holds at most32 trace records.
Stale run/open/session/request identity, no START/END, cap exhaustion, deferred
safe/dual submission or missing matching sequence/output evidence is
inconclusive, not a pass.

Real AF acceptance for a future separately admitted CPH2841 window must first
build with `-PcameraStartupTiming=true` and retain that exact source receipt, then
capture an owned callback/request chronology rather than a simulated result.
For one qualifying timeout, require a real elapsed wait greater than100ms with
`FOCUSED_LOCKED` or `NOT_FOCUSED_LOCKED` and known non-converged AE. The same
immutable callback identity must contain `LOCK_TIMEOUT_START`, exactly one
`STILL_SUBMIT` with the Camera2-returned sequence, then `LOCK_TIMEOUT_END`, and zero
`AE_PRECAPTURE_SUBMIT`; the existing callback must later emit matching
`STILL_SEQUENCE_COMPLETE` or `STILL_SEQUENCE_ABORT`. Only a completed sequence
paired with one owned output receipt can pass. An abort is abort/inconclusive
even if a file exists. A normal direct control must instead emit `LOCK_DIRECT_START`,
`STILL_SUBMIT`, `LOCK_DIRECT_END` and matching completion. A normal
non-converged control must emit `LOCK_AE_START`, one `AE_PRECAPTURE_SUBMIT`,
`LOCK_AE_END`, then the owned still submission/completion sequence. Keep
manual/fixed, ZSL and RAW/interval owner controls explicit; ZSL remains on its
direct-capture entry. No physical AF claim is made from host apply-check,
truncated trace, synthetic metadata or an unpaired output.

The timed-run handback chronology contains one violation that is now explicit:
the operator force-stopped Photon and slept the OPPO at07:34:33, but later
preference-restoration work relaunched the app at07:49:48 as PID22888, opened
camera5, switched to camera3 at07:49:56, and was finally killed at07:50:05.
That relaunch after handback is invalid even though it restored the0.6x selection;
the final safe stop does not erase the violation.

The retained viewport procedure is therefore ad-hoc, not a maintained device
operator. Its ownership and abort contract is terminal: before every
wake/launch/tap, verify the exact handback token/window and that this run owns
the handset. While ownership is still live and no capture/save writer is active,
one normal EXIT cleanup may release Photon and sleep it, followed by read-only
verification. Once handback/revocation/cancellation is observed, do no further
handset command—not even Home, force-stop, Torch or preference restoration.
Any incomplete restoration remains pending for a new authorized window. There
is no existing host device-runner seam for abort-before-restore automation; the
receipt records it as a required operator gate.

The old screenshot receipt is corrected: `photon-torch-subcontrol-on.png` was
dark5.01647/255, `photon-torch-subcontrol-restored.png` was the lit camera3
frame84.85286, and `photon-torch-final-off.png` was restored OFF5.28473. The
27354 camera5 all-zero patches were unlit evidence, not proof of a composition
or torch failure. Photon was finally force-stopped with0 PID/client, all cameras
closed, LocalTransport set1, thermal0 and OLED OFF. Evidence:
`docs/evidence/camera-return-lock-27355.json`.

## Canonical camera image-integration invariant

Every camera change intended for the OPPO release must finish in the final
bootable image, not only in source or a data-app update. A valid image receipt
requires one canonical signed APK/package identity, the exact source/build
receipt that produced it, the package/version/hash/signer, the ROM owner's
product/system partition path and final-image digest/identity, and a post-boot
readback proving that the image-installed package matches. A sideloaded or
privileged data-app copy with the same package does not replace this evidence.

Release27355 is recorded only as the in-place data-app verification candidate:
`com.particlesdevs.photoncamera`, version27355, SHA256
`552196c3341feea6931aa842855f7c83c7bef948ad36cc43473f19ed9a1bca02`, signer
SHA256`255cb09eaddd26a9cc680786e4985372cf24d0e54bb120fc44d48f3273ff3956`.
The current viewport repair and unsigned verification artifact are newer
source/host work and are neither approved image inputs nor install candidates.
For a future approved factory promotion, OPPO will reuse the existing
`OppoPhotonCamera` admission for destination
`product_a:/app/OppoPhotonCamera/OppoPhotonCamera.apk`. The canonical receipt
must include package, versionCode/versionName, byte count, APK SHA256, signer
SHA256 and the exact source/build receipt (including tracked revision and any
uncommitted build-defining input hash). No promotion is authorized by27355;
the future signed APK is a separate explicit approval gate.

The OPPO master owns firmware inputs and final-image verification; Photon owns
the canonical app build receipt and must hand that exact identity to the ROM
owner without creating another package, copied checkout or parallel app.

The next host-safe slice closes slow-motion advertisement overreach. The mode
exposes the active physical camera's constrained-high-speed size/FPS inventory,
selects exact1080p240 when available or720p240 otherwise, and requires a direct
Camera2 CHS route plus an exact AVC recorder before the picker admits it. A
regular fixed240fps route, variable CHS range, missing capability, wrong size or
missing encoder rejects explicitly with a visible reason. Existing pins are
hidden without being removed. A recording separates Camera2 capture cadence
from30fps MediaRecorder playback, embeds the capture/playback ratio and owned
cadence snapshot in one MP4 UUID atom, and keeps the temporary in app-private
cache until stop succeeds; runtime storage/thermal failure or cancellation
removes it instead of publishing a partial shared file. This strengthens source
provenance only; no genuine sensor acquisition, decoded240fps uniqueness or
moving-scene slow-motion acceptance was performed.

Night-sky Timelapse now owns one finite Night plan: the current physical camera
must advertise manual sensor controls plus bounded ISO/exposure, the active
focus must be fixed and valid, and 45-second default slots must outlast the
selected bounded long exposure. The recipe persists Astro/timing settings, but
every generated JPEG/HEIC/DNG frame stays in one app-cache workspace until the
owned movie and manifest commit; Stop, resource failure and cancellation remove
that workspace. The encoder precomputes bounded luma gains before rendering,
uses those gains without retiming source capture slots, and writes a second MP4
UUID atom that separates slot interval/FPS from playback PTS. Storage, battery
and thermal guards own capture and rendering, while the receipt keeps
`physical_sky_acceptance=UNVERIFIED`. No real sky, tracker, thermal endurance or
moving Night acceptance is claimed.

The prior27354 route and screenshot evidence remains retained for provenance,
but it is superseded for3/5 return qualification by27355. This still does not
qualify camera2/4/default logical0, genuine HFR, moving Super Steady quality,
thermal/battery endurance or8K. See
`docs/evidence/supported-lens-route-27354.json` for the old failure boundary.

The Nov19 ROM bracket is now more specific than a same-fingerprint inference.
The same Photon27300 configured ID2 at18:03:59 and18:05:25; the refreshed image
booted at20:26:22 and the first retained ID2 failure followed at22:01:49.
No app-version change occurred. The refreshed ODM (`e9d09235…`) retained the
PDAF core/wrappers/tuning but omitted
`/odm/lib64/libPDParamParser.so` (`a7ad9d4f…` expected). The exact successful
pre-refresh ODM was not hashed, and the host-reviewed parser-restored pair
(`super4ab7bbc2…` + `vbmeta_vendor58476bfa…`) has not run, so parser restoration
remains a concrete firmware lead rather than runtime proof. This brackets the
failure on the ROM refresh and strengthens the case for keeping current1x
fail-closed until a separately approved parser comparison.

The retained27290 evidence narrows the separate1x question. On the same
recorded Android/vendor fingerprint, Photon PID2401 used direct camera2 for an
8K60 Main10 SDR Video Lab recording with a SurfaceTexture plus recorder surface,
fixed[60,60] session parameter, regular session0, OIS ON and AF-C. It recorded
186,742 decoded frames over3,126s. Current `CameraProviderRouteGuard` is not
request-shape aware: it blocks camera2 before `CaptureController` can classify
that exact recorder route, even though the later provider-crash proof only
exercised an ordinary0.6x→1x preview path. This is a concrete over-broad
containment gap, but not proof that today's provider accepts any camera2
request: the retained module bytes were unreadable and the exact historical
recording was not replayed. Any future code change must use a narrow Video Lab
request-context admission and keep ordinary camera2 preview fail-closed.
Evidence: `docs/evidence/camera2-historical-route-comparison-27290-27354.json`.

The Nov19 ROM bracket is stronger than an equal-version inference: the same
Photon27300 configured ID2 at18:03:59 and18:05:25, the refreshed image booted at
20:26:22, and the first retained ID2 failure followed at22:01:49. The refreshed
super (`94d7443…`) exposed ODM `e9d09235…`; its PDAF core and wrappers matched,
but `/odm/lib64/libPDParamParser.so` was absent. The previously prepared
parser-restored ODM is `219b9b8d…`, and the corrected November pair
(`super4ab7bbc2…`, `vbmeta_vendor58476bfa…`) is host-reviewed but unflashed.
There is no recorded ODM digest for the last successful ID2 run, and the parser
candidate is not runtime-qualified. This is therefore a concrete firmware-side
lead, not a permission to open1x or deploy the ROM.

## 0.6x to1x lens-switch containment candidate (2026-11-22)

Read-only OPPO evidence maps the reported0.6x camera to physical ID3 and the1x
route to physical ID2. At14:43:48/51 and14:44:16/20 the vendor
`camera.provider-service_64` SIGSEGVed in `libOplusPDCore.so` at `camPDInit`.
Photon PID5878 then crashed separately at14:45:37 on `CameraBackground`:
`ConcurrentModificationException` in `Gyro.getYaw` while rotation-vector
orientation history was being mutated during Panorama guidance.

Candidate27331 fixes both app-side paths. `Gyro` now publishes one immutable
yaw/pitch/roll/timestamp snapshot after synchronized history updates, and
Panorama consumes that snapshot atomically. `CameraProviderRouteGuard` blocks the
exact OPPO fingerprint's physical camera2 route, including composite and logical
member aliases, before `CameraManager.openCamera`; a cold open that had persisted
camera2 redirects to camera3/0.6x. An active Panorama capture/render owns the lens
until finish/cancel, and stale guidance callbacks cannot survive an open-token
teardown. This is provider containment, not a camera2/PDAF repair or an EIS
substitute.

The27332 camera inventory closes the alternative-1x question. Logical camera0
advertises rear physical IDs3/2/4/5 and repeats camera2's7.73mm focal length and
11.424×8.5792mm sensor, so its unqualified1x/default route is still camera2.
Physical camera3 is0.593x, camera4 is2.963x and camera5 is9.810x; camera1 is
front and camera6 is depth-only. No other physical rear sensor is a genuine1x.
Cropping camera3 to1x would be a synthetic/digital route and is not admitted.
`CameraProviderRouteGuard` now blocks plain logical0 as well as2/0-2/0#2 while
retaining safe member aliases through3/4/5. Live27332 opened camera3, switched
to the safe camera5/9.8x preview for8s, refused1x before provider open while
retaining camera5, and restored camera3; totals were0 connects to camera0/2,2
to camera3,1 to camera5 and0 provider/app crashes. The dedicated1x feature
therefore requires vendor/PDAF repair; Photon can only provide the bounded safe
fallback without a fake crop. Evidence:
`docs/evidence/alternative-1x-route-27332.json`.

The provider crash can leave the Activity foreground with a black/stale
SurfaceView after `CameraService` has already closed all devices. Production27335
therefore owns a first-preview deadline as separate recovery state:
`PreviewFrameWatchdog` is armed only after successful configure, removed by the
first owned CaptureResult or rendered texture timestamp, and invalidated on
teardown/open-token replacement. `PreviewFallbackLatch` admits exactly one
transition from failed2/0 to camera3. Configure failure, device error,
disconnect, session failure or timeout all use the same one-way fallback, show an
explicit0.6x toast and never requeue2/0. Production BuildConfig has
`CAMERA_PROVIDER_PROBE=false`.

The diagnostic-only black-state proof opened safe camera3, with a build-gated
intent withholding the watchdog disarm and naming2 as failed. At4.000s the
watchdog fired, `runLensSwitchCycle(Request{3})` ran, camera3 reconnected0.426s
later on the same PID,0.6x stayed selected and a visible camera frame returned;
there were0camera2 connects,0 provider crashes and0 Photon crashes. The three
real request variants—bare TEMPLATE_PREVIEW, AF_OFF/face-regions-disabled, and
CONTROL_MODE_OFF—had all still reached physical2 and crashed `camPDInit` before
configure; no request-level1x path was found.

Full debug/release matrices pass1,411 tests (16skips). The107 focused watchdog/
provider/lifecycle/recovery selectors pass in both variants. Production27335 is
installed byte-for-byte, SHA256
`59e1615c7973f736562e664b9033e6c06d7441592bfb7f61b893ea3b7f56bfc9`,
original signer, both ABIs and17 native members. Its normal no-extra launch
connected camera3 and rendered a visible preview; it was then force-stopped
with0 clients/OLED asleep. Evidence:
`docs/evidence/preview-watchdog-27335.json`.

The full forced debug/release matrices each pass1,401 tests with16configured
skips; the focused lens/provider/Gyro/Panorama selector passes71/71 in both
variants. Release candidate
`app/build/outputs/apk/release/PhotonCamera-0.9727331-release.apk` is
72,918,645bytes, SHA256
`87d2a856dcde3e04257bef618b09f4397b8f6487f00d5fb0d71d2547c33cf9f8`, v2 original
signer
`255cb09eaddd26a9cc680786e4985372cf24d0e54bb120fc44d48f3273ff3956`, both ABIs,
17 native members and valid ZIP/zipalign. Its native member manifest matches
installed27330 byte-for-byte. Dirty source remains anchored at
`5f715d90ec73956c2abefcc2f20e6e0f9a97819d`; tracked package-input hash is
`742d9e27f64ac8b2af11995ff214388235bf053cccffe740fb06965ed627c7d4` and
untracked package-input hash is
`44fc9a4979a66b32e81d9ab5284dd265a5851d7fa30ed8fa1180a34c73fb5d55`.

Preinstall used the independent package-data archive
`photon-27331-preinstall-data-20261122.tar.gz`,492,954,538bytes,276 entries,
SHA256
`88fa1ced70bda9f3da286524eea541ea55ce24df9a4f38e3032205eb927539ba`,
covering both `/data/user/0` and `/data/user_de/0` Photon roots.27331 installed
in place with the candidate/installed hash byte-equal, original signer, UID10194
and first-install/data identity retained. A clean cold launch connected physical
camera3 and selected0.6x. Three bounded1x taps each logged the exact known-route
refusal before any CameraManager open; PID8813 remained alive, active camera
stayed3 and the0.6x button remained selected. There were zero camera2 connects,
zero provider SIGSEGVs and zero Photon fatal/CME entries. A bounded Panorama
start reached guide1/16 and stop/cancel returned cleanly on camera3 without
publishing media or crashing. Photon was then force-stopped; no PID/camera
client remained, thermal status0 and OLED asleep. This qualifies containment and
the live Gyro/Panorama path, not camera2/PDAF repair,1x preview, moving Panorama
stitch quality or moving-scene Super Steady. Evidence:
`docs/evidence/camera-lens-switch-27331.json`.

## Shared-media output integrated candidate (2026-11-22)

The maintained Panorama and Timelapse/Hyperlapse output paths no longer create
raw NIO temporaries beside their final DCIM destinations. `SharedMediaOutput`
creates app-cache temporaries and, for shared storage, exclusively reserves the
final file through `SimpleStorageHelper.openFdForNewFile` before copying,
syncing and publishing. Host paths retain ordinary move semantics and reject
replacement. Panorama's JPEG and JSON now share this publication primitive, and
failure cleanup uses the same exact SAF/delete path. Mode admission, capture
ownership, MediaStore scanning and final filenames are unchanged.

Focused `SharedMediaOutputTest`, `TimelapseMovieEncoderTest`,
`PanoramaManifestTest`, `TimelapseManifestTest`,
`NightSkyTimelapseManifestTest` and `HyperlapseMoviePipelineTest` selectors
pass19 cases in both debug and release with zero failures/errors/skips. The full
debug/release matrices for this packaged source each pass1,394 cases with
16configured skips and zero failures/errors. Release27328 is
`app/build/outputs/apk/release/PhotonCamera-0.9727328-release.apk`, SHA256
`e2d783f46e75ffd05db808c4ead71fc24861ea937cc6b4c5e22ac6950aae8dae`,
72,918,137bytes, package `com.particlesdevs.photoncamera`, original-signer v2,
both ABIs/17 native members and valid ZIP/zipalign. It was installed in place
while UID10194, the original signer, data directory and first-install time were
retained. Current dirty source still anchors at
`5f715d90ec73956c2abefcc2f20e6e0f9a97819d`; the packaged tracked APK-input diff is
`50d1d6d6354f909d6cdb62eaf3a33de7b8cd2f3eb2ab37745bb350c08a4e4f00` and the
untracked package-input list/content hash is
`93257544cc066efd59e41e535da37d290c80d8bf6c479d9ca01ad300af78338a`.
`app/version.properties` has advanced to27329 as the next post-build counter.

Preinstall guards used a restore-readable own-app backup
`DCIM/PhotonCamera/PCAM_BKP_20261121_115316.json`, SHA256
`a6ba3ed200f0e2c14846afd0ae9435de266c457f036af6d225df870e28e8d833`
(metadata2.1,99 main preferences,6 lens records); LocalTransport restore set1
remained active. The framework denied a fresh Photon backup, so no framework
restore was replayed. At install, the phone was the exact OPPO serial/fingerprint,
display OFF, storage9% used, thermal0, battery73 and no camera client; candidate
and installed signer both remained
`255cb09eaddd26a9cc680786e4985372cf24d0e54bb120fc44d48f3273ff3956`.

The live shared-output test was a camera3/0.6x two-frame Timelapse. It published
`TIMELAPSE_20261122_010110.mp4` and its JSON manifest with HEVC1920×1080,30fps,
2 frames,0.066667s and a0/33,333,333ns manifest PTS pair. Movie SHA256 is
`0caf3a4324f08c5f66bd87596a986b0bc62982ee3a73134a03983578c2e4160a` (35,963bytes);
manifest SHA256 is
`6044df3b5e1f358d9646eca7dd774c6851b1ba35429398c9213a1b67aa577298`
(455bytes). Both source stills were retained and the MP4 decoded without error.
Photon was force-stopped, the display returned OFF and no camera client remained.
This proves the shared output boundary only; it is not a Hyperlapse/Panorama or
moving-scene Super Steady qualification.

## Super Steady source candidate (2026-11-22)

Canonical `dev` now includes the stable `camera-super-steady` capture ID as an
advanced Video mode with a saved Hike / run recipe. Admission is exact and
fail-closed:4K30 HEVC, physical-route identity, `SENSOR_INFO_TIMESTAMP_SOURCE`
set to elapsed realtime, no digital zoom, device EIS/OIS off, native FlowNet
ready and an advertised exact source/encoder combination. The mode does not
enable or claim8K. A future8K→4K path still requires independent physical
producer evidence, exact size/FPS/codec/readout and the verified capability
record described in the package's `DEVICE_ACCEPTANCE.md`.

The Camera2 owner records the consecutive source sequence, first-row sensor
timestamp, frame number and rolling-shutter skew. Gyro and rotation-vector
samples use that same elapsed-realtime domain and one named axis map. Capture
and render each sample thermal, battery and power-saver state; severe/critical
or unknown thermal state, low uncharged battery and power saver stop rather
than falling back to ordinary EIS. The15-minute source is decoded one frame at
a time. A512×384 RGBA pair drives FlowNet, whose current/reference timestamps
and sequence numbers are checked against the exact owned frame pair before the
latest estimator applies intentional-motion low-pass, horizon/roll, translation
and top/bottom rolling-shutter transforms.

Output ownership is split between an exclusively reserved video/manifest pair
and exactly one MediaCodec/EGL encoder. The package adapter validates every
source sequence, clock domain/origin, readout, crop, output PTS and presentation
duration. The encoder must return the admitted format and frames/PTS, muxes
audio shifted to the source video origin, closes the per-frame JSON evidence
stream and publishes only after finish. Cancellation/constructor/write/mux/
reservation failure aborts and closes both resources without scanning or
replacing a prior target. The original4K media remains and is scanned on
failure/cancel; a successful path scans both the original and stabilized
output.

Current candidate27330 is
`app/build/outputs/apk/release/PhotonCamera-0.9727330-release.apk`, SHA256
`3a308a0e130e784780ce4d19c0c4ba3d3e11043d6278a0f4007a4702d473fbb5`, size
72,918,137bytes. It is package `com.particlesdevs.photoncamera`, version27330,
min/target26/35, compileSDK36, with the original v2 signer certificate
`255cb09eaddd26a9cc680786e4985372cf24d0e54bb120fc44d48f3273ff3956`, both
ABIs,17 native members and valid ZIP/zipalign. Full debug and release matrices
each pass1,396 cases with16configured skips and zero failures/errors. The source
remains dirty/uncommitted at anchor
`5f715d90ec73956c2abefcc2f20e6e0f9a97819d`; the post-build counter is27331.
The release was installed in place with UID10194, the signer, data directory and
first-install time retained. The earlier four camera3 runs remain valid history:
all showed77 active plus5 post-stop callbacks, one66.650ms gap and80 decoded
pictures, which made the prior hardcoded exact-route rejection fail closed.

27330 replaces that device-specific route denial with a bounded, exact suffix
alignment check. Sorted MediaCodec presentation PTS stay anchored to recorder
time zero; owned sensor timestamps stay anchored to the first CaptureResult.
Candidates may trim at most4 leading frames from either stream and5 trailing
frames, must retain at least2 frames, every compared time must stay within20%
of the nominal frame period and every source interval remains exact/bounded.
No timing is interpolated or synthesized. The selected frame and timing indices
rebase the pipeline's sequence, optical-flow pair and output PTS while retaining
the original sensor timestamps and camera frame numbers in evidence. A
zero-length EOS buffer is handled as finalization metadata, never as an encoded
frame; payload-bearing final buffers keep the exact PTS checks.

A real camera5/9.8x3-second4K30 run admitted76 active plus5 draining Camera2
results, one66.776667ms startup gap and80 HEVC source pictures. Alignment
selected video index2 and timing index1, discarded3 trailing video frames, and
processed75 consecutive original-timing frames. It published
`SUPER_STEADY_20261122_014843_b7277cd6-3727-4ed5-acec-4d91eaabedc0.mp4`
with75 1920×1080 HEVC frames,29.95fps,2.504122s,117 AAC frames/2.496s and
SHA256
`c55799375ac19765c31ff5a8c91c7b3dee24ef17143390a5d784588a522ac96e`.
Its manifest records75 admitted/74 stabilized frames and output timestamps0
through2,470,736,666ns; SHA256
`f308b0b9e45f3d6efbdbdd5566676d7039435dc41cf35b13f8f5a00a417fa4c9`.
The4K retained source, SHA256
`639e4f8021b41a3681b6a68c61b91b5ef06c1dbf2d978d17384fa50ac408c0ea`,
and the stabilized output both decoded without error. Evidence is
`docs/evidence/super-steady-aligned-camera5-27330.json`.

The remaining Super Steady gate is one real paired moving-scene qualification:
the retained identity source and stabilized export must come from the same
walk/run/hike camera/IMU/FlowNet sequence. It must measure static-feature
jitter/p95 and horizon, deliberate-motion path/velocity, crop/borders, retained
FOV, 1x cadence, actual decoded codec/FPS/bitrate, sensor/readout alignment,
thermal/battery history and cancellation/no-publication. Host fixtures are not
acceptance and crop/EIS alone cannot pass.

## Panorama source candidate (2026-11-21)

The canonical source now integrates `CameraMode.PANORAMA` at appended ordinal6,
one guarded Camera2 still owner and a native spherical-stitch output. The sweep
accepts2-16 rendered JPEG frames at25-35% overlap, rejects oversized/backward
motion and is driven by circular-mean azimuth. AE, AWB, the active focus
distance and lens selection are locked; user RAW/HEIC values are neither
changed nor journaled. The per-shot saver resolves only JPEG, writes the
intermediate to app cache, and suppresses its gallery/MediaStore publication.
Finish waits for an admitted in-flight still; stop/back/close cancel and clean
the cache, and a cancelled native worker must retire before another panorama can
start. `libphotonPanorama.so` uses OpenCV4.14.0 SIFT/BestOf2/BundleAdjusterRay/
spherical warper, GraphCut seam and multiband blend on arm64. Armv7 carries an
explicit unsupported JNI stub rather than pretending to stitch.

Final output is copied from the first rendered frame's camera EXIF (with the
stitched dimensions/orientation updated), receives an equirectangular GPano
XMP APP1 and is published only beside a JSON provenance manifest. Arm64 input
RGB retention is hard-capped at768 MiB, but the whole OpenCV workspace/thermal
budget is not a host-distribution proof. Full-resolution image quality,
registration, memory peak, cancellation latency, GPano reader compatibility and
Camera2/gyro behavior remain physical-device gates. The original OpenCV
Apache2 license is now packaged byte-identically as
`assets/native_notices/opencv-LICENSE.txt`.

Off-device candidate27321 is
`app/build/outputs/apk/release/PhotonCamera-0.9727321-release.apk`, SHA256
`3091cadfa637255b16e56b48fee6aa5a976a5453749dac21f74bd54df54c5416`, size
72,859,593bytes. It is original-signer, one v2 signer certificate
`255cb09eaddd26a9cc680786e4985372cf24d0e54bb120fc44d48f3273ff3956`, package
`com.particlesdevs.photoncamera`, version27321, min/target26/35, compileSDK36,
two ABIs and17 native members. ZIP, alignment, R8 and signing pass. The
complete debug and release JVM matrices each pass1,332 cases with16configured
skips and no failure/error. Neither APK nor device data was installed/read or
mutated; installed27303 remains unchanged and the normal counter is27322.

Dirty `dev` provenance remains anchored at
`5f715d90ec73956c2abefcc2f20e6e0f9a97819d` with115 modified tracked and101
untracked non-ignored paths, no staged diff. The tracked APK-input diff hash is
`650d089e4e47c9d8ff07daaeee88ab02e61156640c3f39fe0389fc39cb0a539c`; the
untracked APK-input path/content-list hash is
`2df605f5bb4455ba3493605db89dfe8b553062a4edae98694702a67c8da3ba7b`. These
identify the host artifact, not a clean-tree rebuild authority or install
permission.

## Current concise handoff (2026-11-19)

Current installed artifact is original-signer release27303, SHA256
`5c74737aab3fd8e5a14617b9f13253ed4c7d97f4de4e3db4d8d1a0c93a10d028`;
it is **not device-qualified**. At23:58:29 the first Camera2 configure crashed
the vendor provider in `/odm/lib64/libOplusPDCore.so` (`camPDInit`). The new
bounded RAW-less retry configured exactly one TextureView surface, applied
AF_OFF plus no AF regions to the session/request path, and still crashed the
same PDAF finalization path at23:58:33. The app stopped retrying; no frame or
fallback still was produced.

27303 preserves the original signer certificate
`255cb09eaddd26a9cc680786e4985372cf24d0e54bb120fc44d48f3273ff3956`, both ABIs,
UID10194 and prior app data/grants. Its installed APK hash exactly matches the
source build. The handset is on the launcher with no active camera client.
Exact screenshot, logcat, focused trace and tombstones are retained in this
session's `files/camera2-af-off-27303/` evidence directory. Further handset work
requires a repaired vendor Camera Provider/`libOplusPDCore.so`; repeating the
same graph is not a software workaround.

One normal reboot was completed on2026-11-20 after camera/audio/writer
preflight. `boot_completed=1`, Photon27303 UID10194, first-install time, data
directory and installed SHA256 all remained unchanged. Stock Aperture then
connected camera0 and crashed the same vendor provider in
`libOplusPDCore.so`/`camPDInit` with zero active camera client after failure.
Per the admitted branch, Photon was not launched again. This is now an
OS/vendor Camera Provider ownership item; exact stock evidence is retained in
`files/reboot-discriminator-27303/`.

Alternate-route recovery is admitted separately: on the later safe handoff,
Photon27303 used persisted camera3/0.593x from startup, avoiding camera2.
It held one camera client for30s of Video preview and through Photo
reconfiguration, completed8 RAW frames/HDRX JPEG processing, and saved
`/storage/emulated/0/DCIM/Camera/IMG_20261120_100244.jpg` (5,305,940bytes,
4096×3072,SHA256
`af5dbd9f0f3ec68902f176759ca4e46ca626b848a202f63fa546a6071b2dfe1e`).
There was one connect and one clean disconnect, no `camPDInit` failure and
cameraserver plus vendor provider remained alive. The prior XML preference
state was restored byte-for-byte; Home had zero clients and the OLED is off.
This does not reopen main-camera2 qualification or absolve the provider bug.

Current source ahead of installed27303 now latches the exact camera route after
its RAW-less configure/recovery path also fails. The latch survives Activity
resume only for that process, blocks another open of the proven-failed route,
and leaves other rear cameras on their normal RAW policy. It does not persist a
camera exclusion or rewrite the saved selection; process/ROM restart clears it.

The maintained external-capture source contract is now closed separately:
`IMAGE_CAPTURE` and its secure form copy a completed JPEG/HEIC to the caller's
`EXTRA_OUTPUT`, return `RESULT_OK`, or return a≤320px thumbnail when no output
URI was supplied; failure returns `RESULT_CANCELED` once. The real
Splash→CameraActivity→CameraFragment listener path is exercised by synthetic
local fixtures, including `content://` output and RAW-before-JPEG ordering.
Capture-for-result prepares a private cache workspace before the saver runs;
RAW/DNG companion output and gallery/media-scan publication are suppressed for
that shot, and cleanup runs after delivery, write failure or Activity
destruction. `CameraLauncherRoutingTest` plus the HDRX output assertion pass
15cases on both debug and release.

Off-device integrated candidate27305 was assembled on2026-11-20 at
`app/build/outputs/apk/release/PhotonCamera-0.9727305-release.apk`, SHA256
`0543621f133c83029a840b71504afb296070fb9b02f6e892533646a66a4cfa23`.
It retains signer
`255cb09eaddd26a9cc680786e4985372cf24d0e54bb120fc44d48f3273ff3956`, package
`com.particlesdevs.photoncamera`, min/target26/35, both ABIs and all15 native
members. ZIP verification and `apksigner`/badging inspection pass. This is the
integrated source candidate containing the process-local provider latch and
external-capture contract; its archive also carries exact ncnn, glslang and
Halide license files with upstream-matching hashes. No install or handset
action occurred, installed27303 is unchanged, and the next normal package
counter is27306.

| State | Items |
|---|---|
| Bounded complete | #2,#3,#12,#13,#19 build/OS-admission boundary,#20 host/release regression,#22,#23,#24,#31,#32 |
| Partial / physical | #1,#4,#5,#7,#8,#9,#10,#11,#14,#15,#17,#18,#25,#26,#27,#28,#29,#30 |
| Partial / external producer evidence | #21 source-header snapshots and component license assets are bound; producer recipes/options and per-object attribution remain |
| Partial / new capture modes | #34 timelapse, #35 night-sky timelapse, #36 hyperlapse host integration, #37 screen-off recording, #38 saved modes, #39 mode-bar manager, #40 panorama host integration; #27 remains the genuine slow-motion requirement |
| Blocked or deferred | #6 actuator-control recipe, #16 user-deferred O-Log2, #33 OEM charging/HAL/firmware repair |

**Capture-mode request map2026-11-20:** `camera-timelapse` is new backlog34:
normal Photo/RAW interval ownership now feeds an ordered JPEG/HEIC frame list
to a fixed-rate AVC/HEVC surface encoder. `camera-night-sky-timelapse` is new
backlog35 and depends on Night Astro/HDRX for aligned stacks per movie frame;
real registration/stack-to-movie integration remains partial and it is not a
duplicate of `camera-night-astro`. `camera-hyperlapse` is new backlog36:
confidence-gated visual translation, exact frame-skip presets and path smoothing
now route through a canonical offline Camera2-video job. The stable Hyperlapse
tile records an exact1080p30 silent EIS source, supports2/4/8/16×, combines
bounded gyro-roll with affine visual corrections, uses a600-frame/20-second
maximum, retains and media-scans the original on render success/failure/cancel
and publishes the stabilized MP4 only after encoder completion. Speed/EIS and
the Hyperlapse identity are saved-mode values. Real Bitmap PTS, crop/borders,
gyro/readout alignment and physical stabilization remain device gates.
`camera-slow-motion` maps to
existing27 rather than a duplicate ID; genuine240 fps encoded/sensor evidence is
still unresolved. `camera-screen-off-recording` is new backlog37: recorder-only
capture has a persisted Fn request, requires one visible per-attempt consent,
retains ownership across Activity pause and starts `MediaRecorder` only after
the camera+microphone foreground-service notification is promoted. Permission,
storage and thermal guards are rechecked while recording; Stop remains a
foreground owner through recorder close and private-cache publication cleanup,
so a failed/cancelled attempt cannot publish a partial shared file. No
privileged sleep is used.
The OPPO host trace
`research/camera-screen-off-platform-lifecycle-20261120.json` found no ROM
exception for this lifecycle: ordinary display timeout alone does not revoke a
correctly typed service that was promoted while visible. A separate background
restriction can still demote it after the Activity loses TOP; permission loss
and system Stop must remain distinct from ordinary timeout. The physical gate is
one finalized clip with independently advancing visual markers before, during
and after actual timeout, optional audio when selected, a working notification
Stop and no silent restart. This is ROM/host evidence only; no device work was
authorized or performed.
`camera-saved-modes` is backlog38 and `camera-mode-bar-manager` is backlog39;
b08b5274 owns those UI/store files and the Samsung-like four-column More/Edit
plus-minus manager. The store now exposes UUID-preserving rename plus stable-ID
move/exact reorder with persisted list order as the pinned-tile order and
failures reported before UI mutation. This session owns capture/encoder/service/
controller backends and the saved-mode recall reservation hook.

| Capture-mode app ID | Backlog state / first source behavior | Camera2 / codec / sensor / service dependencies and unresolved gates |
|---|---|---|
| `camera-timelapse` (#34) | Integrated host source: a persisted Photo/Night Movie output control routes the shutter through the exact timelapse owner, rejects a single-frame movie explicitly, collects rendered JPEG/HEIC and writes exact timing/config provenance before publishing configured AVC/HEVC MP4. `TimelapseMovieEncoder` accepts every expected output PTS exactly once, rejects a non-key first codec sample, sends a zero-length MediaMuxer EOS sample at the exclusive `frameCount/outputFps` end and reports success only after one successful `MediaMuxer.stop()`. It writes a uniquely owned temporary file and publishes without replacement; stop/mux failure cannot delete or truncate a pre-existing destination. The combined stable-ID UI/backend boundary is green in debug and release | The next real Photon export must reopen the selected video track and compare its exclusive end to frame count/playback FPS, not the last PTS or whole-movie duration. Four25fps pictures start at0/40/80/120ms and must end at160ms. OPPO's checker accepts independent count/FPS; add `--chart-ids 1,2,4,7` and optionally `--video-track-id` for the96×64 fixture, retaining JSON beside settings/source-picture checks. Exit0 is timing-only,1 mismatch,2 unsupported/error. Acquisition evidence is separate: retain the acquired still identity/session/reader/clock and exact `Image`↔`CaptureResult` or readout-start SENSOR match; a VIDEO_ENCODE reader cannot use that direct match. Evidence: `camera-timelapse-final-frame-duration-20261120.json`, `camera-timelapse-picture-order-20261120.json`, `camera-timelapse-acquisition-clock-20261120.json` and `photon-timelapse-27310-eos-20261121.json`. No Photon export was run |
| `camera-night-sky-timelapse` (#35) | Partial integrated source: the Movie output control builds a Night-sky session, HDRX emits aligned contributor/timestamp proof, grouped offline input exactly recovers16/16 five-exposure translations and materializes JPEGs, and provenance is written before the existing encoder path | The OPPO16-group decoder recipe is ready at `research/camera-night-sky-movie-reference-20261120/generate.py`; Photon receives only generated `input/index.json` plus relative PNGs, never truth/shifts/controls. `compare_movie.py` checks all16 actual PTS and tracker-pole/core/noise; crop and luma range are explicit inputs when known. Host controls are not handset thresholds. Real RAW/HDRX, `SENSOR_INFO_EXPOSURE_TIME_RANGE`, MediaCodec decode, thermal/storage and sky behavior remain physical. Evidence: `docs/evidence/night-sky-timelapse-20261120.json` |
| `camera-hyperlapse` (#36) | Integrated host path: enabled stable-ID tile,2/4/8/16× recipes, exact1080p30 silent/EIS Video admission, bounded600-frame source, cancel-aware sampler/planner/materializer, gyro-roll + scaled visual affine corrections and stabilized Surface/MediaCodec output; original source retained/scanned, final published atomically after encoder success | The existing `MetadataDecoder` explicitly requests `OPTION_CLOSEST`; values are requested seeks, not Bitmap-delivered PTS. OPPO's ready marker protocol must retain actual520000µs return, decoded marker5/500000µs, planned output slot/transform and same-run export. Real crop/borders, gyro/readout alignment, retained FOV, PTS cadence, rolling-shutter, thermal and visual stabilization remain device gates |
| `camera-super-steady` (#41) | Integrated stable-ID Hike / run mode: exact4K30 HEVC source, elapsed-realtime Camera2/gyro/rotation plus consecutive FlowNet pair ownership, bounded source/media alignment, exact first-row/readout/sequence contract, guarded1x1080p30 crop/horizon/rolling-shutter correction, exclusive reservation/encoder owner, aligned audio and per-frame output manifest. Original media is retained; no8K claim is made | Full debug/release matrices prove alignment/planner/estimator/flow/crop/timestamp, EOS, reservation, publication, cancel/abort/close and UI/saved-mode wiring. Installed27330 passes one real camera5/9.8x source-to-output trial:80 input pictures→75 stabilized1080p30 HEVC frames, both MP4s decode and the aligned JSON is retained. This removes the historical camera3 hardcoded route denial, but camera3 has not been retested; real same-input moving walk/run/hike quality, jitter/horizon, FOV and thermal/battery evidence are still required |
| `camera-slow-motion` (existing#27) | Existing CHS/regular recorder route and exact returned sequence ownership now back the stable Slow-Motion tile using the maintained 1080p240/15M AVC recorder-only/silent30 preset; genuine240fps has failed physical trials | CHS target/list/callback-domain provenance remains separate from playback. OPPO's `tools/camera-slow-motion-reference/measure.py --frames ...` reads the native80×32/120Hz chart (or exact `--origin`), separating visible source samples/s, repeats/unseen ticks, frame-PTS playback FPS and slowdown; exit1 is insufficient evidence and `sensor_acquisition` stays UNVERIFIED even on exit0. The separate OPPO host checker now also accepts `--reference 480hz-crc16 --frames` for the288×32 layout described in the2026-11-23 reference receipt. It can distinguish240 states/s at30fps playback (8×) from retimed120 states/s (4×) with identical PTS, but only after the physical480Hz target/clock is independently verified; it does not attest target accuracy or sensor acquisition. Do not run it without that prerequisite. Existing evidence: `camera-slow-motion-batch-timestamps-20261120.json` and `camera-slow-motion-marked-export-20261120.json` |
| `camera-screen-off-recording` (#37) | Partial source: a persisted Video Fn request is restored into the recorder-only controller path, Activity pause retains the canonical session, and a camera+microphone foreground-service lease supplies notification Stop after explicit permission preflight; normal timeout/power-key only | The ROM trace shows no timeout exception for a correctly typed, already-promoted visible-start service, but a later background restriction can demote it. A future separately authorized paired power comparison must start both runs visibly, use equal steady unplugged windows and the same workload ON→OFF then OFF→ON, prove the built-in panel is committed OFF (not dim/AOD/black preview), measure nWh/µAh with valid nonstale reads, finalize both clips and retain advancing chart/audio evidence. Otherwise report no savings conclusion. Protocol: `research/camera-screen-off-power-measurement-20261120.json`; this is not a device result |
| `camera-saved-modes` (#38) | Integrated store/UI recall: the first stable ready stages route/mode structural preferences and requests one rebind; the Fragment forwards the second ready for exact configured-size, EIS/OIS, codec, bitrate, interval and Movie output admission, then owned manual/zoom replay and completion | Current camera characteristics/ranges for ISO/exposure/focus/WB, route/zoom, exact session request, physical failure/background qualification; legacy snapshots default Movie output Off and each rejected setting is reported before staged rollback |
| `camera-mode-bar-manager` (#39) | Integrated stable-ID More/Edit grid; permanent final …, named saved-mode tiles, plus/minus/move pinning and lossless `v1` enum-order → `v2` identity migration route timelapse, night-sky, Hyperlapse, slow-motion and screen-off modes through their exact existing paths | UI/layout/accessibility and physical persistence qualification; backend rejects mode changes during active capture and relies on the ticketed recall/recipe transaction |

Capture-mode host gate2026-11-21: the scoped capture/saved-mode selector passes
331 tests in both debug and release with zero failures, errors or skips,
including stable-ID mode migration/dispatch, timelapse and grouped Night
provenance, hyperlapse planning/smoothing, CHS target/list evidence,
screen-off/service ownership, saved-store fidelity/corruption/recovery,
More/Edit lifecycle, two ready phases, exact configuration diagnostics,
same-Kelvin Spot-WB reset, unavailable-ParamController no-mutation rejection,
manual/zoom replay and the real Fragment-to-UI event bridge. This is
source/host integration evidence only; no APK, package, codec decode, sensor,
physical UI or vendor Camera2 path was qualified by this gate.

The scoped release-variant selector passes331 tests with zero failures, errors or
skips, including capture, timelapse/Night provenance, grouped Night-stack/JPEG
ownership, hyperlapse, screen-off, stable-ID mode manager, HFR target provenance,
saved-mode, and recorder ownership surfaces. The bootstrap-safe build
source is represented by the refreshed candidate below.

The complete debug and release JVM matrices also pass1,312 cases each, with
16configured skips and zero failures/errors. The broad-scope test fixtures now
initialize non-null preference-key values independently, preserve stable-ID
RAW/Photo/Video order and enter owned-close behavior through the real quick-mode
path rather than stale reflection or shared-classloader assumptions.

Integrated off-device candidate27314: `:app:assembleRelease` succeeded through
both-ABI native build, release resources, R8 and APK packaging. Artifact
`PhotonCamera-0.9727314-release.apk` is SHA256
`c81ac3f081354eb341560252f2b91abc80223a639fbb59f8b22c8a0553cda1e2`, has one
valid v2 signer with certificate SHA256
`255cb09eaddd26a9cc680786e4985372cf24d0e54bb120fc44d48f3273ff3956`, passes
ZIP validation and contains all15 native members across arm64/armv7. No install,
package role, ADB read, camera client or device/media action followed; installed
27303 remains unchanged and the normal counter now starts at27315. APK package
identity is `com.particlesdevs.photoncamera`, version27314, min/target26/35 and
compile SDK36. The exact current source anchor is dirty `dev` at
`5f715d90ec73956c2abefcc2f20e6e0f9a97819d`:106 modified tracked paths,86
untracked non-ignored paths, no staged diff, tracked APK-input diff SHA256
`e9530f9e086b1de012660c24d702dd207552975e36dabf50a5a08a8602e30fe2`
(limited to `app/src`, `app/build.gradle`, library source/build paths and root
Gradle inputs, excluding the post-build-only counter), and untracked APK-input
path/content-list SHA256
`b47fb645907b99c73d8c1ce03b125fceaa4af9c2a96b0d68fa50185119bae060`.
These hashes identify this host candidate; they are not a commit, clean-tree
rebuild authority or permission to install.

The seven-gate27314 runtime/operator handoff is retained in the OPPO workspace:
`/mnt/development/sources/oppo-lineage/research/photon-27314-runtime-handoff-20261121.md`.
It defines commands, required artifacts and pass/fail/inconclusive outcomes for
candidate identity, timelapse timing/order/acquisition, Night, hyperlapse,
slow-motion, screen-off and DNG. Each future gate requires separate
authorization and an independently identified input/build; a missing
prerequisite is inconclusive. A one-picture Photon movie must be explicitly
rejected rather than published, and the120Hz native chart can measure export
cadence but cannot prove240fps sensor acquisition. No gate in that handoff has
run and it is not install authority.
Read-only handoff readiness was exercised on2026-11-21: timelapse,
hyperlapse-marker and slow-motion CLIs load their required interfaces; the
Night decoder controls pass5/5; the DNG primary/sample/tag probe passes17/17.
These establish checker execution only, not Photon capture, export, sensor or
device evidence.

Latest host facts for the containment source: the updated startup lifecycle
suite, viewfinder suites, exact AF-off session/request assertions, and the
current full debug and release JVM matrices pass:1,186 cases on each variant,
16configured skips, zero failures/errors; the two later raw-less tap/subject
interaction regressions and all17 external-capture tests also pass on debug
and release, and the complete
video-evidence host suite passes91/91; the native-input provenance verifier
passes10/10. Release27305 assembles and verifies with the original signer and
all15 native members. These host results do not qualify the physical
camera path because the vendor provider crashes on camera2 even with no RAW
output, while the separate camera3 route is bounded runtime evidence only.

### Exact next integrated handset commands

Run only after the user returns, the handset is unlocked, the future integrated
build is booted, ownership/data/resource preflight is admitted, and the real UI
has been configured for the named case. Set `EVIDENCE_ROOT` to an existing
absolute directory outside this repository; every command requires a unique
nonexistent output directory.
Before either the direct recorder/UI commands below or their maintained
operator wrapper, the external admission owner must also provide:

```bash
: "${ADMITTED_OPERATOR_REVOKED_FILE:?missing admitted revocation path}"
: "${ADMITTED_OPERATOR_DEADLINE_NS:?missing admitted reservation deadline}"
export PHOTON_CAMERA_OPERATOR_REVOKED_FILE="$ADMITTED_OPERATOR_REVOKED_FILE"
export PHOTON_CAMERA_OPERATOR_RESERVATION_DEADLINE_NS="$ADMITTED_OPERATOR_DEADLINE_NS"
```

The marker is an absolute, initially nonexistent revocation path and the
deadline is the exact admitted Unix-epoch nanosecond value. The tools inherit
that pair unchanged; no command derives, resets or extends it. Missing, partial,
relative, invalid or expired admission fails before ADB, `am`, UI or final
Home/cleanup dispatch.

```bash
export ADB=/home/blin/Android/Sdk/platform-tools/adb
export SERIAL=3B164H00N0900000
export UI=$PWD/tools/video-lab/operators/camera-ui.py
export EVIDENCE_ROOT=/absolute/existing/evidence-root

"$ADB" -s "$SERIAL" shell dumpsys package com.particlesdevs.photoncamera
"$ADB" -s "$SERIAL" shell dumpsys activity activities
"$ADB" -s "$SERIAL" shell dumpsys media.camera
"$ADB" -s "$SERIAL" shell dumpsys battery

# Obtain the exact displayed HUD after configuring the requested case:
HUD=$(python3 -B "$UI" | python3 -c '
import ast,sys
rows=[ast.literal_eval(s) for s in sys.stdin if s.startswith("{")]
hits=[r["text"] for r in rows if r.get("resource-id")=="com.particlesdevs.photoncamera:id/capture_configuration_hud"]
assert len(hits)==1, hits
print(hits[0])')
```

1. APV/P210 Home-retirement and physical AV-sync gate:

```bash
python3 -B tools/video-lab/record.py \
  --adb "$ADB" --serial "$SERIAL" --ui-helper "$UI" \
  --output "$EVIDENCE_ROOT/apv-p210-home-$(date +%s)" \
  --expected-hud "$HUD" --container apv --apv-input p210 \
  --seconds 60 --retire-with-home
```

2. MCRAW Home-retirement exact final-frame metadata gate:

```bash
python3 -B tools/video-lab/record.py \
  --adb "$ADB" --serial "$SERIAL" --ui-helper "$UI" \
  --output "$EVIDENCE_ROOT/mcraw-home-$(date +%s)" \
  --expected-hud "$HUD" --container mcraw \
  --seconds 60 --retire-with-home
```

Then compile and run the existing inspector on that one transferred file:

```bash
(cd app/src/main/cpp/mediacinemaraw/test &&
 g++ -O2 -std=c++14 -I../include roundtrip_test.cpp \
   ../src/Encoder.cpp ../src/ContainerWriter.cpp \
   -o "$EVIDENCE_ROOT/mcraw-inspector")
"$EVIDENCE_ROOT/mcraw-inspector" --inspect-exact-metadata \
  "$EVIDENCE_ROOT/<mcraw-capture-dir>/<exact-transferred-file>.mcraw"
```

3. Main rear8K30 HLG10/4:2:0/limited/200Mbit/s sustained evidence:

```bash
python3 -B tools/video-lab/record.py \
  --adb "$ADB" --serial "$SERIAL" --ui-helper "$UI" \
  --output "$EVIDENCE_ROOT/hlg8k30-200m-$(date +%s)" \
  --expected-hud "$HUD" --container mp4 --seconds 61 \
  --sample-resources --endurance-until-limit
python3 tools/video-lab/analyze.py \
  "$EVIDENCE_ROOT/<capture-dir>/<exact-transferred-file>.mp4" \
  --output "$EVIDENCE_ROOT/<analysis-dir>" --target-fps 30 \
  --requested-bitrate-mbps 200 --expect-width 7680 --expect-height 4320 \
  --expect-bit-depth 10 --expect-chroma 4:2:0 --expect-transfer hlg \
  --expect-color-range limited --require-audio \
  --expect-audio-channels 2 --expect-audio-sample-rate 48000
python3 tools/video-lab/bitrate.py \
  --analysis "$EVIDENCE_ROOT/<analysis-dir>/report.json" \
  --output "$EVIDENCE_ROOT/<bitrate-dir>"
```

4. Item4 near/far AF, item7 face/eye and item11 Astro remain separate real-scene
sessions; use the canonical app/UI, preserve request/result/session and
restoration receipts, and do not substitute these commands for optical or
PDAF evidence. No firmware, actuator, HFR-force or default-app role experiment
is admitted by these commands.

**Coordinated execution update 2026-11-19:** the canonical dirty checkout on
`dev` was not replaced, committed, pushed or staged. Both-ABI debug27291 was
assembled from that checkout; its SHA256 is
`e5c9738df8ba0e91addb7939065d22afc77d75b5e3414c056b5ea7d7e6536b57`.
APK signing matches the original
`255cb09eaddd26a9cc680786e4985372cf24d0e54bb120fc44d48f3273ff3956`, all15
native libraries exactly match the qualified27290 payload and UID10194/grants
remain unchanged. The prebuild snapshot held482 records, and guarded
`adb install -r` left every record hash unchanged. The counter now reads27292
for a future build, not the installed version.

Fresh real-app evidence is under
`/mnt/code/copilot-preserved/PhotonCamera/qualification-20261119/`. Cold-start
Photo/Video persistence, the manual dial to3.00 with global-A restoration,
Small/Wide AF readback, a preview tap mapped to an exact281×281 Camera2 region,
main/0.6x/3x/9.8x rear JPEG decode and Home/process retirement all passed.
Main HEVC15M decoded361 frames at29.9321538fps/15.644482Mbit/s plus continuous
48kHz stereo AAC. The separate AF-C/tap-tolerance control decoded421 frames at
29.9320827fps/49.236122Mbit/s with continuous audio; no `TouchFocus` line was
emitted during recording, so tap non-disruption is not promoted to PDAF or
optical focus tracking. Main MCRAW independently decoded187 frames/6.214s,
1,221,120 PCM bytes in51 chunks and2,581 gyro samples; every frame index,
audio/gyro index and footer matched.

Fresh27291 P210 APV runtime is now bounded by a real60-second four-file run:
1280x72010-bit4:2:2 BT.709 APV,1,802/1,802 fully decoded frames at
29.866048fps/97.709268Mbit/s;2,901,120 stereo48kHz16-bit FLAC samples and24,346
gyro rows. Strict PTS monotonicity holds, but four estimated missing intervals,
one not-ready drop and four queue-full drops fail the sustained timing/no-drop
screen. `fileSampleZeroMappingVerified` and
`audioVideoSynchronizationQualified` both remain false. A maintained operator
fix now restores the two APV keys in both global and per-lens JSON, and the APV
cleanup proof admits only exact receipt-bound video/FLAC/clock/gyro companions.
The four current outputs/751,236,800bytes were removed after off-device
hash/readback. Final APV post-QA has487 records with global/per-lens APV values
exactly restored to the pre-run baseline.

**Host-only item18 follow-up:** the MCRAW exact-metadata miss path no longer
substitutes the recording-start `CaptureResult`. It now emits an empty
`metadataTimestamp`, `metadataMatched=false` and
`metadataSource=recording_parameters`; exact callbacks emit
`metadataSource=capture_result`. This preserves pixels and calibrated fallback
exposure/ISO/white balance without inventing a per-frame sensor timestamp.
43 focused RawVideo drain/APV/start/output JVM cases pass, including late
result, retirement, queued-frame, and cleanup interleavings. This is a
canonical source-stage closure, not a fresh handset qualification of Home or
all callback schedules; those remain the item18 device gate.

The maintained preservation wrapper now handles a verified-copy fallback only
for cross-filesystem `EXDEV`; unrelated errors propagate, copied bytes must hash
before atomic promotion and three focused host cases cover the boundary.
JVM1,132 tests (0failures/errors,16skips),177 host tests and192 MCRAW
roundtrips plus264 Java-geometry controls pass. The retained endurance
reconciler test cannot be re-executed because the2026-11-18 migration retained
the reports but not the raw `capture.json` fixture; historical565/567 evidence
is not replaced or manufactured.

Current generated-output cleanup is complete. Exactly the two new MP4s and one
1.04GB MCRAW file were removed through an independently inspected three-file
plan after preserved-copy/hash checks:1,152,996,712bytes. The new baseline is
`device-data-20261119-27291-generated-video-cleanup-postqa`:487 records, all
four new JPEG test stills retained, all prior retained media hashes unchanged,
all132 unproven videos untouched, and Home/camera/audio idle. Package27291
remains installed. Nothing in this pass qualifies moving/face/eye/distant
physical targets, PDAF use, optical stabilization/rotation, genuine HFR,
O-Log2, APV effective precision/GPU causality, actuator transition control,
native producer/license provenance or a permanent charging repair.

**Native provenance follow-up:** host audit
`/mnt/code/copilot-preserved/PhotonCamera/qualification-20261119/27291-native-input-audit.json`
binds all13 current archives,562/562 extracted ELF members and only
AArch64/ARM architectures. All4 pinned source headers match CMake, ncnn has29
headers per ABI, and the two expected ABI differences are recorded:
`platform.h` (Vulkan/ARM8x capability flags) and generated
`layer_shader_type_enum.h` (Vulkan layer list absent on armv7). Halide carries
Clang21.1.1; ncnn/glslang carry Android Clang18.0.2. The native notice asset
still covers exactly4 source headers, and the dependency trees contain0
standalone license files. Local import commits bind the paths, and fourteen
installed NDK/OpenMP candidates were hashed, but the exact build-selected
OpenMP archive, complete producer recipes/options and all transitive licenses
remain unclosed. This advances item21 without promoting it.

**Integrated native provenance follow-up:** NDK27.0.12077973 is now pinned in
Gradle; CMake verifies all13 repository static archives plus each ABI's exact
OpenMP archive before building. Fresh host-only configure/link passes for
arm64-v8a and armeabi-v7a. All13 generated shared objects have the expected
ELF ABI and no `DT_NEEDED` dependency on `libomp.so` or `libc++_shared.so`;
the current Ninja graphs bind the exact static OpenMP archive and all seven
arm64 ncnn/glslang inputs. The source-bound manifest
`docs/evidence/camera-20261119-native-provenance.json` binds the historical
producer roots/options/compilers and the ncnn/glslang NDK mismatch. On
2026-11-20, both ABI header sets independently matched all25 non-generated
ncnn headers at upstream
`ed9466b4281b97fd36bbfbfd0801b0c3368f2a35`; that revision pins glslang
`780b6a209132dc74e99458f62ebe5fa7e57c41cf`. The retained Halide runtime and
buffer headers are byte-identical to v21.0.0 target
`b629c80de18f1534ec71fddd8b567aa7027a0876`, and exact upstream license files
are hash-bound. This binds the public source-header snapshot, not the origin
of every compiled object. Complete producer CMake caches, AOT
alignment-generator recipe/options and copied per-archive notices remain open,
so item21 is still partial. No APK was packaged in that source-resolution pass.

**Host-only integration27292:** after the item18 metadata-source fix and
native pinning, the full1,132-case JVM suite passes and a both-ABI27292 debug
APK assembled with the original signer, valid ZIP, original notice asset and
all15 native hashes exactly matching installed27291. APK SHA256
`4fa55d65932c225ae4bd9236d516d328c212bd5f77b6b3568712eae65e2652cb`; it is
Library-only, not installed or handset-qualified. Build counter27293 remains
for the next build. No ADB command was issued after OPPO's handback.

**Human/face AF and Astro source integration:**27293 deployed the new
local-only Camera2 `AUTO_FACE` and `AUTO_EYE` policies. They acquire/reacquire
only when exactly one valid face is present, use no identity/enrollment/storage,
and retain the existing500ms loss deadline, continuous-AF ownership,1x mapping,
OIS/EIS-off and multi-face refusal gates. Night now has an OFF-by-default Astro
tripod policy using a500-rule focal bound capped by30s and the advertised sensor
range; ordinary Night/tripod behavior remains when OFF. A real27293 MCRAW normal
Stop decodes187/187 exact metadata frames. Home retirement decodes186 exact plus
the final frame187 explicitly as `recording_parameters` with an empty metadata
timestamp, proving the stale-start snapshot is gone but not all exact final
callback metadata. Both MCRAW files/2,057,029,747bytes were preserved then
receipt-cleaned, and final487-record readback passes. Keyguard blocked a live
face/Auto UI or star-field trial, so27294 remains a1,143-test Library
intermediate rather than an optical face/Astro acceptance.

**APV/HDR/HFR host continuation:** the bounded APV startup wait now admits
initial Images behind encoder construction without resetting its exact-result
deadline, and a pre-read FLAC `AudioTimestamp` can map file sample zero only
after successful boot-time/zero-frame observation with no audio-worker
failure. Timestamp exceptions and incomplete retirement remain explicitly
unqualified. HFR burst submission requires the current owned attempt/session,
fixed FPS, recorder-target and exact generated-request batch; request-less
sequence events cannot bind an unproven callback session. Normal HDR profile
selection now accepts only the exact opened camera's requested HLG10 or HDR10
profile, rejecting cross-camera, stale-cache and opposite-transfer evidence.
Fresh dual-ABI27295 is original-signer and ZIP-valid: SHA256
`ca1e6b8a7b888a62ca9934274131cfabe31532de9fa3206d53e6de916ff27a2a`,
all15 native members exactly match the preceding installed27293,1,153 JVM
cases pass (16configured skips) and87 maintained video-host cases pass.
The guarded `adb install -r` completed in place:27295 has UID10194, the same
certificate and grants, retained app-data files and no active process/camera
client. The OPPO is asleep/USB-connected on its keyguard at74%/24.3C. The
Library copy remains, but no physical qualification was attempted because the
keyguard stayed locked.

**APV retirement host follow-up:**27296 now proves through the canonical JVM
boundary that a successful pre-read audio anchor cannot qualify an empty FLAC,
and that stop/Home retirement admits a late exact capture result only for an
image timestamp registered before stop. The pending set is cleared on success,
rejection, executor failure and final cleanup; unmatched admitted APV tails stay
canceled after their bounded deadline instead of adopting fallback parameters
or failing valid output. The both-ABI original-signer APK is ZIP-valid and
Library-only, SHA256
`13fe31233529f2f1f9681b4602ddf53e11ae9052421614fe89160330c9f241d7`.
All1,155 JVM cases and87 video-host cases pass;16 JVM cases are configured
skips. No ADB, device launch, capture or installation occurred for27296.

**RAW retry-recovery host follow-up:**27297 clears a prior terminal RAW failure
only at the start of a new recording after the completed-retirement/executor
preconditions pass. The reused processor can now retire a fresh DNG/MCRAW/APV
recording without inheriting the old failure, with a real start/end host
regression. Both-ABI original-signer build27297 is ZIP-valid and Library-only,
SHA256
`a6261e15b40825434f9d8b82efef8092df540352b4072943a5f9d20b37c67bd0`.
All1,156 JVM cases and87 host cases pass;16 JVM cases are configured skips.
No ADB, device launch, capture or installation occurred for27297.

**Saved-DNG readability capability2026-11-20:** for an authorized,
already-finalized rear DNG, the OPPO host probe is
`sh /mnt/development/sources/oppo-lineage/tools/camera-dng-probe/run.sh /absolute/path/to/authorized-finalized.dng`.
Exit0 with
`PRIMARY_MOSAIC_UNPACKED` confirms that LibRaw unpacked one supported primary
mosaic and reports full row-major uint16-LE sample count/range/hash separately
from crop and thumbnail metadata. The retained chart recovered136×104/14,144
samples, not its128×96 crop or32×24 RGB thumbnail; ordinary RGB TIFF bytes
renamed `.dng` returned exit1/`NOT_CONFIRMED`. Exit1 can also mean unsupported
or refused input and is not an invalid-DNG verdict; exit2 indicates an
input/host/usage error. The probe is read-only, writes no image sidecars and
establishes only saved-file readability. Sensor preservation needs a matched
`RAW_SENSOR` plane/result; no file acquisition, Photon change or device action
was requested. Exact evidence is in the OPPO host record
`research/rear-saved-dng-probe-20261120.json`.
For an already-authorized, separately identified `RAW_SENSOR` plane, the same
probe accepts `--raw-sensor PLANE --width W --height H --row-stride BYTES
--pixel-stride 2 --byte-order little|big`; padding is ignored while full-raster
numeric samples are compared. JSON reports `MATCH`, `DIFFER` or `NOT_CONFIRMED`.
A sample match does not itself prove the files came from the same exposure;
the original image/result/save association remains required. Evidence:
`research/rear-dng-raw-plane-comparison-20261121.json`.

**Release regression compatibility closure:** the four release27298 JVM
failures were reproducible test-variant issues: a hardcoded debug `BUILD_TYPE`
assertion and R8 removal of circularbar manual-model/knob class/member names
used by maintained release fixtures. The compatibility fix retains those model APIs and the touch-state field at
the release-library/test boundary while removing the variant-inapplicable
assertion. Full debug and release suites now each pass1,156 cases with16
configured skips, zero failures/errors; all87 video-host tests pass. Corrected
release27299 is original-signer, minified, non-debuggable and
`jniDebuggable=false`,63,026,420bytes, SHA256
`4fe661e5f3ab0a60550b73ae846fde431017638b017e17de8c1c7e66b7dc8f99`.
All15 JNI/JNI_OnLoad symbol-name sets match the debug build, both camera intent
handlers and package identity are unchanged, and the artifact is Library-only.
No ADB/install/device/media action occurred;27298 remains retained evidence.

**Integrated release27300 follow-up:** after the release-R8 compatibility
closure, APV post-write clock polling now handles
`AudioRecord.getTimestamp` state/argument exceptions as unavailable metadata
without failing otherwise completed PCM. Debug and release focused regressions
pass, then both complete JVM matrices pass1,157cases with16configured skips;
87/87 video-host cases pass. Release27300 is original-signer, minified,
non-debuggable and `jniDebuggable=false`,63,026,424bytes, SHA256
`7b699f934be83a09f6764863304afe92608692d1c9a12287be5c1f466347b6fd`.
It retains both ABIs,15native libraries and unchanged camera intent/package/
signing identity; all15JNI/JNI_OnLoad symbol-name sets match debug. It is
Library-only. No ADB/install/device/media action occurred;27298/27299 are
retained as superseded evidence.

**OPPO OS admission reconciliation:**27300 is now the single canonical
`OppoPhotonCamera` presigned unprivileged product APK. The OS output matches
APK SHA256
`7b699f934be83a09f6764863304afe92608692d1c9a12287be5c1f466347b6fd`
and certificate
`255cb09eaddd26a9cc680786e4985372cf24d0e54bb120fc44d48f3273ff3956`.
`OppoPhotonCameraDefaults` selects it in lighthouse source, all four
launch/capture preferred intents resolve exactly and all default-app checks
pass. 27298 is retained only as named supersession evidence; no duplicate APK
exists. There was no install, ADB, runtime role/default-camera test, personal
media access or handset action.

**Item28 host follow-up:** requested bitrate is now a validated provenance
field rather than unchecked JSON. Both analyzer creation and retained packet
inspection accept only a finite1-2147Mbit/s number or explicit unknown, reject
bool/string/zero/negative/out-of-range/NaN/infinity before probing, and emit any valid
observed/requested payload ratio with
`effective_bitrate_conformance=UNQUALIFIED_BY_PAYLOAD_DIAGNOSTIC`. The same
host analyzer now requires exact item30 limited/full range as ffprobe `tv`/`pc`
when selected, independently of HLG/PQ transfer and BT.2020 tags. All90 host
cases pass. No Android/JNI/manifest source changed, so27300 and the admitted OS
artifact remain untouched.

**Next physical item28 handoff (unexecuted):** after the user returns and the
OPPO has booted the canonical27300 image, use the main rear lens through the
real HEVC Video Lab path for one exact8K30 HLG main10/4:2:0/200Mbit/s/48kHz
stereo-AAC recording of at least61seconds. Point it at a continuously moving
high-dynamic-range chart/counter with static clock and thermal reference in
frame; preserve the normal settings and Home restoration. Require one owned
startup graph, exact requested recorder/CaptureRequest metrics, terminal
cadence summary, camera/audio retirement, media SHA256 and resource samples.
Analyze with `--target-fps 30 --requested-bitrate-mbps 200 --expect-width 7680
--expect-height 4320 --expect-bit-depth 10 --expect-chroma 4:2:0
--expect-transfer hlg --expect-color-range limited --require-audio --expect-audio-channels 2
--expect-audio-sample-rate 48000`, then feed that hash-bound report to
`bitrate.py`. Accept only full decode plus exact request/signalling and the
existing <=2estimated-missing-intervals/minute sustained screen; retain the
packet-rate ratio as evidence, never as encoder-policy/conformance proof.
This test is deliberately staged, not completed.

**Item18 exact-inspector host result:** the MCRAW standalone verifier now
rejects inconsistent `metadataMatched`/source/timestamp classification and
counts absent classification separately instead of silently treating the frame
as unqualified-but-successful metadata. Synthetic output now carries exact
capture metadata and is checked in exact mode. Fresh optimized run passes192
format roundtrips,264 Java geometry cases, all9packing modes and2/2 exact
metadata frames; frame pixels, PCM, gyro, indexes and footer remain verified.
No phone/ADB/user media or APK rebuild occurred. Real Home retirement still
needs the final187th exact result; its current parameter-sourced fallback is
not promoted.

**Item21 local verifier handoff:** ten native-input provenance tests now bind
the exact13repository-archive and2OpenMP hash multiset to literal CMake
`require_native_file` declarations, verify the ncnn/Halide header snapshots
and hash the exact source/APK native-notice assets. A matching hash in a
comment or unrelated block is no longer sufficient. This closes local
pin-admission and component-notice weaknesses; it still does not infer an
exact binary producer recipe.

**Next physical item11 handoff (unexecuted):** once an unlocked handset runs a
future integrated build containing the new Astro ramp-order guard, select the
main rear lens in real Night with Astro OFF for one stable tripod control,
then Astro ON for an exact sky trial. Verify the UI stays OFF-by-default and
persists separately, the selected equivalent focal length and actual sensor
maximum produce a request with0<start<=end<=min(30s,sensor max), and the app
captures stable stars without unacceptable trail/noise/thermal behavior.
Preserve image, request exposure/ISO, tripod state, resource/thermal samples,
and restoration to Astro OFF. This is separate physical qualification from
the host-bounded exposure policy and is not claimed by release27300.

**Item4 tag-less result admission:** untagged Camera2 fallback now checks
positive AF/AE rectangle overlap with the exact tap-owned region; a stale
non-overlapping region and a mismatched tag both fail, while normalized
overlap and the matching tag pass through the actual `isRegionLiveIn` gate.
Full debug/release matrices pass1,162cases (16skips), and all90 host cases pass.
No APK was assembled;27300 remains byte-identical.

**Item14 ownership handoff (unexecuted):** on a future integrated build,
stress camera close/reopen, Home/resume, lens switch and Video Stop while
capturing callback/session logs. Inject or naturally observe an old session's
partial/terminal frame after the replacement preview exists: the old ordinary
frame must not alter exposure/ISO/WB/flash, UI completion or startup/recovery
state, while the exact retiring video session must still finish cadence and
retirement. Retain session/request identities, result timestamps/sequence IDs,
Home/restore state and no-reader/no-camera-retained proof. This is distinct
from sharp-preview optical timing.

**Resource/APV evidence handoff:** future physical captures must treat30%
battery as a stop boundary in both ordinary and endurance recording, retain
each battery/thermal/memory/storage snapshot with hash, and preserve the
complete four-file APV output only when clock metadata is internally coherent.
A future APV run must report real `CLOCK_BOOTTIME` poll outcomes, first/last
hardware anchors where available, exact sample-zero position/time when claimed,
and explicit false/unqualified sync fields otherwise. Any available hardware
anchor must be monotonic in frame/time and PCM observation count through the
retained audio. Missing, contradictory or boolean-shaped string fields
invalidate transfer; they are not "unknown but successful" evidence.

**Next physical item4 handoff (unexecuted):** after a future integrated build,
record a continuously moving near/far target through the real main rear Video
mode with tap focus at fixed and transitioning distances. Retain exact tap
tag, AF/AE region request, acknowledged states, LENS_FOCUS_DISTANCE trajectory
and moving-scene image/PTS. Require at least one tag-missing HAL frame to prove
the overlap fallback while confirming stale old regions cannot acknowledge;
then compare convergence against optical target focus. This host boundary is
not authenticated PDAF use, moving-scene tracking or optical quality proof.

**Item27 HFR source handoff (unexecuted):** a future integrated build can
prove sequence provenance by logging the exact owned `setRepeatingBurst`
return together with every terminal completion/abort and requiring identity
before cadence admission. Do not infer a real-rate recovery from that proof.
The first physical retry remains the conditional main rear720p240 path only
after the handset route is admitted again; every callback request/sequence,
sensor frame duration, fresh-frame/motion counter, encoded/PTS span and slowed
playback must be retained. The current historical route still failed genuine
rate, so1080p240 and480/520 remain closed dependent gates.

**Master update2026-11-19:** explicit user approval was subsequently obtained
for the exact consolidation selection. Local `dev` commit
`5f715d90ec73956c2abefcc2f20e6e0f9a97819d` contains the128 selected
source/small-manifest paths plus `source-durability-selection.json` itself.
All128 committed hashes match that historical selection; its earlier
authorization-held text was intentionally not rewritten. Existing dirty/
untracked app implementation, raw records, this whole dirty handoff and the
five separately pinned parent helpers were not staged. No push, config repair,
recovered-code execution, build, phone operation or new qualification occurred.

The finite85-source/concrete-nested-lead blocker is resolved, not reopened.
Retirement is still held by live session locks/24-hour recency and remaining
scope-specific preservation checks; the commit does not waive them. Current
coordination is OPPO master `4bbc6792-97b3-485e-8dfa-6fc16c4efbd2`;
the exact eleven completed deletions and four held legacy conversations are in
`/mnt/code/sources/oppo-lineage/backlog-status.json`
under `session_consolidation_20261118`. The paragraphs below retain the original
bounded handback and its then-current Git/authorization state.

**Bounded source/provenance consolidation2026-11-18:** selected maintained
camera operators/reconcilers and their source dependencies now live under
`tools/video-lab/operators/`; fourteen originals are mapped in
`docs/evidence/camera-20261118/source-index.json`. Executable source and explicitly
selected evidence are separate. Relocated source/fixtures are statically parsed
only, not executed or requalified. Thirty-six selected historical dependencies
remain inert `.source` under the existing host-watchdog recovery tree.
Exact selected250/255/257/FAILED261/accepted262 and later27290 records, including
original false/pending fields and independent dispositions, are indexed under
`docs/evidence/camera-20261118/`; no disposable build binaries are backed up.
Selected raw544/570 metadata has separately verified persistent paths listed in
`qualification-inputs.json`, not new runtime bindings or acceptance.
Full-byte accounting verifies713 selected media/companion files across448
capture groups (186,571,950,191 logical bytes), with zero failures. Eighteen
previously unique images now have verified persistent hard links under
`/home/blin/PhotonCamera-user-data/consolidation-20261118-unique-media/objects/`;
no additional media bytes were copied. Other selected media already survives in
verified persistent object stores. See `media-accounting.json`; this is host
preservation, not a new phone observation or permission to delete.
`hal-provenance.json` preserves eight exact historical diagnostics outside the
session and maps the HAL child's saved conclusions to the existing diagnosis/
provenance sections below. Known local module identities still do not identify
loaded modules or corresponding OEM source; no HAL/kernel repair is qualified.
The seven unapplied charging patches/reports survive in OPPO
`research/charging-timeout-draft-20261118/` with their safety-policy change and
unqualified status explicit. No app implementation, Git state, phone, build,
test, signing or root OPPO ledger was changed by this consolidation.
See the evidence README and media-accounting receipt for exact scope and
remaining deletion blockers.

**Same-assignment narrow semantic closure2026-11-18:** all85 initial byte-hash
candidates now have individual dispositions in `source-dispositions.json`.
51 missing implementations/fixtures survive inert under the recovery tree's
`semantic-review/`;34 superseded/one-shot binders were not copied. Concrete
embedded observer16/250/255/257/262 source dependencies are preserved without
frozen runtime data;257's binding-only algorithm duplicates250 and is an alias,
not another implementation. No code was imported or executed. Known MCRAW and
codec-probe source leads already resolve in the canonical checkout.
The source review also identified448 host capture receipts as required
companions:1,212,373 logical bytes now survive outside the session,433 new
hardlinks and zero copied bytes. `capture-receipt-accounting.json` binds the
persistent manifest. `semantic-review-provenance.json` additionally preserves20
directly reached APV/native-archive and working rear DRV-control records
(2,481,517 bytes), including the working control's kernel trace and decode
metadata. These do not promote source precision, GPU causality or a DRV fix.
The85-source blocker is resolved in this finite scope; no claim about all44k
generated files or unrelated earlier evidence follows.
**Git durability is still pending:** master confirmed no explicit user commit
authorization, so no staging/commit occurred. Existing dirty implementation,
raw evidence, device state and refs remain untouched. Unselected authored work/
earlier raw evidence outside the reviewed leads is not certified redundant.
No session/cache deletion is authorized or cleared
merely by preserving this selected source/provenance.

**Latest endurance closure2026-11-17:**544 completed full native video/audio
analysis and normal restoration.567 independently checks all186742 native frame
hashes against every decoded PTS, zero exact adjacent repeats and zero tool
stderr; timing/audio exactly reproduce552/555. All186741 thumbnail pairs are
near-repeat candidates in the nearly static scene, not moving-scene freeze proof.
565 independently reconciles the52-minute run:3126.4215seconds first-to-last,
59.729950fps, nine estimated intervals (0.172721/minute), zero reliable owned
losses, all157 resource observations/628 raw hashes and first host-reserve stop.
Original544 exit1 was strict preceding-path equality after successful483-record
preservation/readback: only diagnostic `log-2026-11-06.txt` disappeared, consistent
with existing ten-day retention.563 freshly verifies its surviving873335byte
content/hash, all previous photos/videos unchanged and every other preceding
path retained. The receipt explicitly keeps `previousPathsRetained:false`.
Maintained462 adds an explicit continuous-only diagnostic exception requiring
exact baseline/current hashes and a single exact preserved diagnostic record;
default strictness is unchanged.14 focused/negative cases pass564 and both
default-strict/continuous-only CLI gates reject invalid use. Real529/532 complete
CLI regressions566 exactly reproduce their original JSON.
Guarded568 removes exactly the70,403,107,036byte proven endurance test video
after surviving off-device hash checks. Independent569 verifies all482 retained
record hashes unchanged,132 unproven videos untouched and Home/camera/audio idle.
Current baseline: `camera-endurance569-post-cleanup-preservation.json`, snapshot
`device-data-20261117-endurance-test-video-cleanup-27290-postqa`.
Its explicit expected-removal receipt keeps `previousPathsRetained:false`;
neither this authorized removal nor563's diagnostic exception is full equality.
No HDD media/evidence cleanup, new capture, app build or deployment.

**Follow-on host570:** fifteen retained HDR8K30 controls pass fresh media-hash
and every packet/frame-PTS checks through the canonical bitrate CLI.
Seven50M controls yield49.775474-50.156813Mbit/s whole-video payload; eight200M
controls yield179.412826-180.471533Mbit/s. Interior full five-second windows
span32.172699-52.735474Mbit/s and157.826925-186.405610Mbit/s respectively.
All preceding timing outcomes remain unchanged, including3x HLG/ultra PQ/3x PQ
failures at200M. Main HLG50M is absent from these batches, not invented.
Different scenes/versions prevent encoder-policy causality; no physical,
native-input or new handset acceptance follows from retained metadata.
Summary: `camera-bitrate570-retained-hdr-controls/summary.json`,
SHA256 `42f69c297e8366e1d99979de047300cab40fff2b82b978164f40da7722178464`.
The bounded endurance goal, restoration, preservation, phone test-video cleanup
and available short host checks are closed. Remaining RAW/per-lens capture,
APV precision/provenance, physical targets and build/deployment gates stay open.
No useful further admitted test was identified; stop rather than repeat tests
merely to fill the6-8hour window. Await additional HDD capacity/user resumption.

**User-directed finish/stop2026-11-16:** close out extreme-mode qualification,
including current544 endurance analysis, normal restoration, independent
preservation/reconciliation and already-approved receipt-proven phone test-video
cleanup when safe, then stop. No unrelated bitrate/RAW/APV work, builds/deployment
or HDD cleanup. The user will add HDD capacity and arrange HDD cleanup separately;
resume the wider backlog only after a new user instruction. Do not interrupt the
active host decoder or bypass reserves to claim a handset limit.

**Later user instruction08:46:** keep making safe progress for the next4-6hours
while the user is away. Continue the existing decoder/closure and low-disk
host-only backlog work; no new captures, app deployment, HDD cleanup or relaxed
reserves. The user considers practical30-60minute clean recording sufficient;
there is no requirement to exhaust phone resources merely to obtain a limit.
Do not call the actual thermal trajectory a plateau: hashed battery observations
show38.3->39.0C in the final10minutes and37.9->39.0C in the final15minutes.

**Later22:56 overnight instruction:** continue current closure, then the next
useful short low-disk tests for6-8hours (through06:56Pacific2026-11-17).
Builds/compilation wait for another HDD; no new captures, HDD cleanup or relaxed
reserves. Host557 exercises real analyzer-to-bitrate CLI, existing-output
non-overwrite and explicit changed-media/frame/failed-decode receipts.
Red558 reproduces silent fractional/bool packet conversion and fractional
decoded-PTS truncation, including an erroneous success through the real CLI.
Canonical bitrate tooling now rejects such evidence; active544 tools are
unchanged. Green559 passes all86 video-host cases. Retained560 freshly verifies
raw report/packet/frame/analysis hashes and exactly reproduces all bitrate/window
fields across fifteen real reports/43829 joins. This is metadata regression,
not another full media hash/decode or new handset qualification.
Evidence: `camera-host557-overnight-cli-tests.log`,
`camera-host558-strict-evidence-red.log`, `camera-host559-strict-evidence-green.log`,
`camera-host560-real-bitrate-evidence-regression.json`.

Follow-on562 inspects seven retained50M SDR8/SDR10 controls through the canonical
CLI with fresh media hashes and full packet/frame joins:49.787430-50.243401Mbit/s
whole-video payload, versus the earlier200M requests near180M. The retained
data do not support a universal90%-of-request output rule; differing capture
conditions/versions still prevent encoder-policy causality.
The original wrapper stopped after its sixth report: it incorrectly equated
packet-span bitrate with the historical container-duration bitrate.
3x SDR10 has22ticks difference at1/90000; fresh packet bytes exactly reproduce
the historical container bitrate under its own denominator. Six completed
reports were retained intact, only the remaining9.8x control was run, and the
summary keeps both metrics plus the initial comparison failure.
Original3x SDR10 timing failure remains false, not recovered.
Evidence: `camera-bitrate562-retained-50M-controls/summary.json`.

**Host-only547-549:** the existing reference muxer coalescing model now matches
every container PTS of the sustained1805-frame APV185 recording, not only the
earlier172 short-control frames. Plain90kHz rounding still does not match;
maximum source error333.556us and installed-writer provenance remain unresolved.
All four retained APV source files for each control were freshly hashed.
Complete per-frame wall records show RGB10 codec-drain median38.398ms versus
2.596ms for sustained P210, but these include synchronization/queueing and do
not establish GPU time or a causal performance fix. Default-off/unqualified APV
and physical/one-tick/memory gates remain unchanged. Evidence:
`camera-apv547-full-source-muxer-model.json` and
`camera-apv549-retained-wall-timing.json`.

Canonical host `tools/video-lab/bitrate.py` adds five-second packet-byte windows
only after checking the completed full-decode report, media hash and every
packet/decoded-frame PTS. All83 video-host regressions pass548; fifteen retained
real endpoint files reproduce their preceding independently measured averages.
3x15M HLG/PQ startup windows reach66.504/61.250Mbit/s; all interior full windows
still reach23.284-25.473/20.416-22.774Mbit/s. This excludes an exclusively
startup-burst explanation, not a particular encoder policy.3x SDR10 starts
at57.944Mbit/s then varies13.132-20.521Mbit/s in interior windows.
All three200M SDR10 controls have interior windows below200M and whole-video
179.928-180.274Mbit/s. Exact requested API values and recorder metrics are
hash-verified; effective encoder mode/clamping/provenance remain unauthenticated.
The summary is `camera-bitrate548-packet-windows/summary.json`.
Its original wrapper stopped after fourteen completed reports on the historical
uncaptured3x468 cell; those reports were validated intact, the remaining9.8x
was inspected, and the historical uncaptured outcome remains unchanged.
No new camera source/backend, app build, handset action or media copy was made.
The active544 analysis tools/scripts were not edited.

Host550 freshly verifies the existing70.4GB media hash and stages186742 video
packets with exact packet span93793147/30000seconds (52m6.438s) and
180.017062317Mbit/s payload. Packet metadata is not the final decoded-frame
span, native-frame-hash/audio result or preservation acceptance.
Host553 independently checks all157 same-PID memory samples: PSS557.720-613.458MiB,
median611.442MiB at minutes5-10 versus612.956MiB in the final5minutes
(+1.514MiB). This is bounded HEVC evidence, not proof of no leaks or APV's
combined128MiB gate. Evidence: `camera-endurance550-packet-scan/report.json` and
`camera-endurance553-memory-trajectory.json`.
Bounded `camera-endurance552-frame-index` completed after observing close-write,
without another decode or polling. All186742 decoded-frame PTS match550:
first-to-last3126.4215seconds,59.729950fps, nine estimated missing intervals
(0.172721/minute), zero reported reliable active owned-buffer losses.
The frame-index timing screen passes, not the unfinished full544/545 acceptance.
Independent555 checks146553 decoded audio frames/150070272 samples per channel:
48kHz stereo AAC,3126.464seconds, zero timestamp gaps/overlaps. Its timestamps
start4.3ms before video and end21.467ms after the container video endpoint;
this is not physical audiovisual-sync qualification.
Independent556 checks all52 complete PTS-minute windows, separating the partial
tail:59.699253-59.733259fps, first-five-minute mean59.722743 versus final-five
59.733188fps. No late-run PTS-cadence deterioration is observed; repeated imagery,
sensor loss, thermal equilibrium and physical throttling remain separate claims.
Reports: `camera-endurance552-partial-frame-index.json`,
`camera-endurance555-audio-index.json`, `camera-endurance556-cadence-windows.json`.
Original544 has advanced into native-frame hash/thumbnail decoding with empty
tool stderr; restoration, preservation545 and full reconciliation remain pending.

**Whole-backlog continuation2026-11-15:** the33-row canonical feature register
in `CAMERA_BACKLOG.md` includes the original30 items, cleanup, continuous
endurance and the newly requested charging investigation. Preserve all93
pre-existing technical tasks;94/95 track reconciliation and charging diagnosis.
Completed technical stages/build delivery are not whole-feature acceptance.
Charging recovered after the user's physical reconnect and reached31%,21.7C,
clearing the original30% recording floor. Serial484-486 completed the missing
3x SDR10/8K60/200M trial, restoration and preservation. Before recovery,
read-only477 identified kernel `COMMON` notify0x200 and `chg_en=0`.
Matching local OEM log layout/source maps0x200 to bit9
`NOTIFY_CHGING_OVERTIME`; its timeout work asserts `CHG_DISABLE/TIMEOUT_VOTER`.
The75% Lineage controller repeatedly reports limit-not-applied/charging allowed.
USB has been continuously connected61.83hours; the local source formula gives
28hours for7050mAh, not an independently read installed timeout setting.
Ordinary disconnect clears the timeout flag/vote in source; after the user's
physical unplug/replug, charging status2 and a rising charge counter verified
recovery. This is not a permanent fix. No timer override,
root ADB, charger setting, firmware write or USB reset was performed. Protected
driver reads/getter and an existing diagnostic-su read were denied; user
unavailability did not authorize escalation. Public kernel logs supplied the
diagnosis without root. Retain `camera-charging477-diagnosis.json` and its
hash-bound raw logs; exact installed-module source identity remains unproven.
Pre-reconnect480 showed24%,27.3C,USB-powered,status4 NOT_CHARGING,
charging state0 and charge counter1512000uAh; cooling alone did not restore it.
Post-reconnect observations show23-24%,25.0-25.6C,status2 CHARGING and charge
counter1514000->1532000uAh. Separate source-only investigation
`6f34ae8f-e090-4d43-a90b-207566b8c683` is complete, without phone access or
source changes. It confirms the online timeout does not follow MMI limit
toggles, and that releasing the limit cannot clear an independent TIMEOUT vote.
The downstream wired USER vote reflects aggregate disable, not necessarily
a user-requested hold. Historical75% hold causality is not proved: weak input
or high load can also keep an online session unfinished. The28h calculation
depends on the actual gauge helper/configuration/debug overrides and is not
the installed timeout. No reconnect-free behavioral repair preserving the
existing approved safety policy was established. Do not clear, restart or
pause TIMEOUT on MMI toggles, fake full/offline or automate USB resets.
The child's `files/charging-timeout-investigation.json` retains33 source ranges,
provenance limits and real-system regression/deployment gates; SHA256
`1e88c7858a2cfba5b84f204775ab6c732c4b74a3234c2a905ad4da4a0c0484b6`.
The user subsequently authorized an isolated source-only functional draft in
that session for safety review, not a build, canonical source change, phone
action or deployment. Its authorization does not relax camera safety guards.
No driver fix is deployed; this session remains the sole phone operator.
The child's subsequent host-only open-source feasibility review identifies a
real OEM module build target, but retained16.0.9.403 prebuilts do not establish
equivalence to published16.0.6.103 sources or the running module. The build
workspace/configuration closure is incomplete. Do not flip the prebuilt-kernel
setting, build or deploy the unapproved draft; preserve both charge limiting
and charging protections. Its `charging-open-source-driver-feasibility.json`
records source/config/toolchain/CRC/DT/signing and baseline-build gates.
Bounded `camera-retry481` reached its one-hour limit at31%, without reaching
the additional self-imposed32% headroom; it never launched the app or recorded.
Its original failure log is retained. Actual31%,CHARGING,21.7C satisfies the
unchanged original30% floor. `camera-retry484` invoked the existing operator
for only3x SDR10/8K60/200M, sixty seconds with resources, against the482-record
cleanup472 baseline.
The operator independently rechecks original identity/version/idle/resource
guards. Successful restoration chained independent preservation485 and exact
cadence reconciliation486. Failures remain retained and trigger a separate
full-data preservation/readback attempt, not a success or UI promotion.
Log `camera-sdr484-retry-and-preservation.log` completed:3913 fully decoded
frames/66.0606556seconds/59.2183fps,20 estimated missing intervals, one reliable
owned-buffer loss/66.0137483sensor seconds and15 callback-gap events.
These counts are distinct; the encoded timing screen fails despite average
rate/decode success. Independent486 verifies startup/shared-preview graph,
exact200M request, media hash and180.185696Mbit/s packet output.
Samples0/20/40/60 retain thermal status0,battery22.3-22.9C,
PSS592758-617944KiB; they do not prove a specific performance cause.
Independent485 checks483 records, all482 prior paths/media and the new hash,
normal settings/Home camera/audio idle. It is the current preservation baseline.
Canonical source now hides only the exact direct3x SDR10/8K60/200M failure,
retaining other bitrate/lens choices and prior50M exclusions. Targeted487 passes
63 Fn cases, including rejected FPS and bitrate transitions without preference
mutation. Full488 passes120 classes/1130 cases, zero failures/errors,16 skips
and assembles27287. Guarded490 installed it with original signer/UID/grants,
15 native equalities and all483 records checked before/after. Baseline491
confirms Home/camera/audio idle, installed hash
`6aa3d8fb7fcd0fb73b8fcf9e693dc5028daa88cc438d649ce6cc1fd15d06b296`
and exact consumed-APK removal after hash/no-reader checks.
Host489 passes79 recorder/analysis and78 operator cases, including whole-row
failure observation at200M. Actual492-494 now owns sustained3x SDR10/8K30/200M
through normal Fn, complete FPS row60-absence, restoration, independent
preservation493 and reconciliation494. No real control acceptance before
that runtime check; no other phone operator.

**Latest492-500:**492 restored normally and confirms the full3x200M FPS row
excludes60, but the30fps recording also fails sustained delivery. Independent494
checks1948 frames/66.0521333seconds/29.476716fps,27 estimated encoded intervals,
13 reliable owned-buffer losses/65.986406666sensor seconds,10 callback-gap
events, exact shared-preview startup/request/media hashes and180.055047Mbit/s
packet output. Samples retain thermal0,battery24.7-25.1C and PSS585974-606198KiB.
Current HAL CPU/GPU readings are distinct from stale cached temperatures.
Preservation493 verifies484 records, all483 prior paths/media and the new hash;
normal settings/Home camera/audio idle. The two new test videos remain retained
for later exact-provenance cleanup;647 historical removals remain complete.
Source excludes the exact3x SDR10/8K30/200M failure as well as60, without
extrapolating to50, other bitrates/lenses/graphs. Targeted495 passes63 Fn cases;
full496 passes120 classes/1130 cases, zero failures/errors,16 skips and packages
both ABIs27288. Original497's outdated AST fixture failure is retained;
corrected497b passes80 operator cases. The maintained operator now uses1080p
as an admissible bridge before candidate color/bitrate/FPS and final resolution,
and restores1080p before a now-hidden old30fps choice. New host regressions
cover this dependent-setting route and exact30/60 absence.
Guarded498 installed27288 with original signer/UID/grants,15 native equalities
and484 records verified before/after; APK SHA256
`98962877e2dd00e24889835f3131f85f054009119c71aded07ba0ce0259452c7`.
Original499 stopped before recording:1080p30 admission correctly disables200M.
Normal restoration/Home idle and independent preservation500 succeeded with all
484 records retained; this was an operator-entry failure, not a camera failure.
Red501 reproduces that constraint. The corrected maintained path enters the
measured1080p50 route before requesting200M, then final geometry/requested FPS;
other bitrates select candidate color/bitrate before geometry and final FPS.
Corrected501b/504 pass80 operator cases.
Actual502 verifies complete3x200M30/60 absence with50 retained,100M30/60
present and200M absent from the bitrate row while30 is selected. All raw UI
observations are hash-bound. No recording was attempted; this is not a50fps
delivery pass. Independent503 verifies484 records/all484 prior paths/media,
no new capture, normal settings/Home camera/audio idle. Baseline504 confirms
the installed hash above and exact consumed-APK removal after hash/no-reader
checks;503 was the preceding484-record manifest.
Serial505-507 completed all four rearSDR10/8K60/15M normal-Fn cells:
15742 decoded frames,66.022-66.105seconds,58.978-59.920fps, zero reliable owned
losses. Main/ultra/9.8x have zero estimated missing intervals;3x has two/66seconds.
All four meet the bounded sustained timing screen, with exact shared-preview
startup/request/media hashes independently checked. Independent packet output
is15.373/14.983/20.246/15.036Mbit/s: the3x request is15M but actual output20.246M,
not exact bitrate conformance or proof of a forced fallback.
Hash-bound0/20/40/60 samples retain thermal0,battery22.6-28.7C,
PSS588960-644433KiB. Independent `camera-sdr508-current-hal-thermals.json`
checks16 current-HAL sections: CPU34.7-45.7C,GPU32.1-43.4C,
skin24.26-29.75C, all sensor statuses0; cached temperatures are excluded.
Normal settings/Home camera/audio idle restored.
Preceding `camera-sdr506-preservation.json` verifies488 records, all484 preceding
paths/media and four fresh hashes; six generated videos since cleanup remain.
Host508 passes80 operator cases and rechecks those real SDR reports unchanged
after adding explicit HDR recorder-only graph/HLG-PQ signalling validation.
The maintained HDR whole-row observer now applies historical50M exclusions only
to50M requests, with a regression preventing extrapolation to200M.
Actual509-511 completes main HLG8K30/200M normal Fn:
2043frames/68.135644seconds/29.969629fps, zero estimated intervals/owned losses,
exact recorder-only graph/HLG tags/startup/request/media hashes verified.
Independent packet180.065441Mbit/s is not exact200M conformance.
Thermal0,battery24.2-24.5C,PSS571291-582026KiB retained; normal settings/Home
camera/audio idle restored. Preceding `camera-hdr510-preservation.json` verifies
489 records, all488 preceding paths/media and the new hash; seven later test
videos remain retained at that checkpoint. Actual512-514 completes the other
seven HLG/PQ rear8K30/200M normal-Fn cells:14313 decoded frames, all seven
recorder-only graphs/HLG-PQ tags/startup/request/media hashes independently checked.
Ultra HLG,9.8x HLG,main PQ and9.8x PQ pass with zero estimated intervals/owned
losses. Three fail:3x HLG13 estimated intervals/12 owned losses/68.059711seconds;
ultra PQ3/0/69.140178seconds;3x PQ12/11/69.097133seconds.
Alongside511 this is five of eight timing passes, not blanket HDR200M acceptance.
Independent packet output179.412826-180.471533Mbit/s is not exact200M conformance.
All28 recording samples retain thermal0,battery23.1-25.7C,
PSS558184-599208KiB. Normal settings/Home camera/audio idle restored.
Historical `camera-hdr513-preservation.json` verifies496 records, all489 preceding
paths/media and seven fresh hashes; fourteen post-cleanup test videos remain.
Source hides only exact direct8K30/200M recorder-only3x HLG/PQ and ultra PQ.
Original516's test-fixture route-mock leak remains retained; corrected516b passes
64 Fn cases, including all eight lens/color pairs, rejected FPS/bitrate/color
changes without preference mutation, other bitrates and non-direct routes.
Full517 passes120 classes/1131 cases, zero failures/errors,16 skips and both ABIs.
Guarded518 installed27289, original signer/UID/grants,15 native equalities and
all496 records verified before/after; APK SHA256
`17ac1f6c7397b71ecc19bd1eb33dedf68c4cb6ad969a3ac91a9a2be6d394bdfa`.
Original519 verifies3x HLG200M absence, then stops because a preceding HDR Lab
route must be reset before choosing SDR8. Normal restoration/Home idle and full
preservation/readback succeed; independent comparison retains all496 prior
paths/media with no new video. Its original failure/INCOMPLETE receipt remain.
The maintained qualifier now uses the canonical Lab reset between cases.
Actual522 verifies all three Fn bitrate exclusions and retained ultra HLG/main
PQ controls at8K30 without recording;15/30/50/100/150 remain available.
Normal settings/Home camera/audio idle restored. Independent523 verifies
all496 preceding paths/media and no new capture. Baseline524 confirms installed
hash/original signer, natural process retirement and exact consumed-APK removal.
Maintained471/472 cleanup operators now accept explicit fresh baseline/plan/
journal/output paths; historical first-deletion recovery is forbidden for new
paths. Eight515 host safety regressions pass. Fresh525 removes exactly fourteen
receipt-proven videos/15856303047bytes after whole-data, surviving host-copy/
hash, Home idle and natural process-retirement checks. Independent526 verifies
exactly496 minus those14 removals: all482 retained record hashes unchanged,
all132 unproven videos untouched. Original failure media/evidence remains
off-device. Its checkpoint baseline is `camera-hdr526-preservation.json`.
Serial527-529 completes all three normal-Fn rear SDR8/8K60/15M cells:11808
fully decoded frames over66.038-66.110seconds, main one estimated interval,
ultra/9.8x zero and all zero reliable owned-buffer losses. Exact shared-preview
graphs/startup/request/media hashes checked; packet output14.998-15.016Mbit/s.
Samples retain thermal0,battery23.3-27.3C,PSS584717-647508KiB. Independent529
checks all12 hashed current-HAL sections: CPU35.1-44.6C,GPU32.5-41.8C,
skin24.70-28.83C,all statuses0; stale cached temperatures excluded.
Normal settings/Home camera/audio idle restored. Checkpoint528 verifies485
records, all482 preceding paths/media and three new capture hashes; those
three videos remain preserved for later exact-provenance handset removal.
Actual530-532 completes all eight normal-Fn rear HLG/PQ8K30/15M endpoints:
16290 decoded frames with exact recorder-only/HLG-PQ/startup/request/media proof.
Seven pass timing with zero estimated intervals/owned losses;3x PQ fails with
three estimated intervals/68.130844seconds despite zero reliable owned losses.
3x HLG/PQ packet output27.615562/24.620290Mbit/s does not conform to15M;
other cells yield14.949529-15.029126M. All32 samples retain thermal0,
battery24.1-26.0C,PSS551694-591300KiB; hash-verified current-HAL CPU33.3-38.4C,
GPU31.4-36.0C,skin25.17-27.05C,all statuses0; cached temperatures excluded.
Normal settings/Home camera/audio idle restored. Checkpoint531 verifies494 records,
all485 preceding paths/media and eight fresh hashes plus the new-day log.
Eleven recent videos were preserved for later exact-provenance phone cleanup.
Installed27290 hides only the exact direct3x PQ8K30/15M recorder-only failure.
Expanded Fn regression533 reproduces the missing gate; targeted534 passes64
cases and full535 passes120 classes/1131 cases, zero failures/errors,16 skips,
assembling both ABIs27290. Guarded536 verifies original signer/UID/grants,
15 native equalities and494 records before/after. Actual537 verifies the new
15M absence, previous200M exclusions and retained controls through real Fn
rows, without recording; normal settings/Home camera/audio idle restored.
Original538's equality failure is retained: only diagnostic
`log-2026-11-05.txt` disappeared, consistent with existing ten-day app retention.
Independent539 verifies its surviving783163byte off-device copy/hash,
all387 preceding non-log shared objects unchanged, no other missing/new paths,
and only the current log/profile marker changed. It does not claim complete
path equality or restore/delete anything. Current493-record snapshot has
independent device bookends/readback. Baseline540 verifies installed hash
`f5e02ab58e4b65da45ea45c5d2805c48d934b1e8d2daf2d6f68f1fbdbd01a3c0`,
natural process retirement/Home idle and consumed-APK removal under a kernel
exclusive no-reader lease.
Fresh541 removes exactly eleven receipt-proven videos/1599640584bytes after
full-data/copy/hash/natural-retirement checks. Independent542 verifies exactly
493 minus those11: all482 retained record hashes unchanged,132 unproven videos
untouched. That historical baseline is `camera-hdr542-preservation.json`;
current569 supersedes it as detailed at the top.
Host543 passes79 recorder/analysis and80 operator cases. Sole serial
`camera-endurance544` recorded one demonstrated main normal-Fn SDR10/8K60/200M
cell,3600second cap with20second resources and original battery/thermal/storage/
double-copy reserve stops. USB stays connected; not unplugged battery life.
Home/camera/audio idle precedes long bounded full decoding. Historical state
at544 launch (superseded by563-569 above): normal restoration
and independent preservation545 are chained; stop-cause/cadence reconciliation
still needs the full continuous timeline, not the60second-only reconciler as-is.
The maintained reconciler now supports explicit `--continuous-endurance`.
Eight focused real-telemetry/negative cases pass; complete CLI reruns of real529
(three SDR cases/11808 frames) and532 (eight HDR cases/16290 frames) reproduce the
original JSON reports exactly. Full continuous execution still requires the
completed544 analysis and545 preservation. Independent partial546 checks all628
resource hashes, the first boundary, output growth and current-HAL-only readings:
CPU39.9-60.8C, GPU38.0-55.8C, skin28.05044-38.34236C, all sensor statuses0.
Its `camera-endurance546-raw-resource-reconciliation.json` explicitly does not
claim full decode, cadence or preservation acceptance.
Independent raw battery/thermal hash checks cover157 contiguous observations
from0 through3120seconds. The final observation stopped at
`TRANSFER_PRESERVATION_RESERVE`; exact reservation arithmetic and the preceding
non-triggering sample agree. Battery74->65%, peak/final39.0C, Android thermal
status0 throughout; final phone free space376803090432bytes. Host copy headroom,
not phone storage/battery/thermal warning, ended this USB-powered run.
Transferred media70403107036bytes has capture SHA256
`ad41b2c83e4983e8692c41ad3b57631052d0d30ec8744ee6a361645062bfe071`.
Capture reports audio released and retirement needing no further verification;
the case confirms Home/camera/audio idle during host decoding.
The approximately52minute observation span is not the final decoded duration.
Capture elapsed3673.977seconds includes transfer/hash overhead. Full host
decoding and preservation545 are still pending; no final cadence/endurance
acceptance yet. Remaining HDR/bitrate/APV/RAW/physical gates are paused by the
user, not completed or newly blocked.

**User follow-up2026-11-15:** after recording retires/preserves, remove only
receipt-proven generated test videos from the handset after verifying surviving
host copies/hashes. Preserve failure evidence, personal media and all app data.
Create explicit expected-removal provenance and a fresh preservation baseline.
After remaining agreed tests, measure a long continuous recording in the most
demanding demonstrated working mode, with CPU/GPU/skin/battery/thermal/memory/
storage/cadence monitoring. Keep original safety guards; report time to the
first safety boundary, not a drain-to-zero or overheat test. Session tasks
`camera-test-video-phone-cleanup` and `camera-extreme-continuous-endurance`
retain this assignment; do not interrupt the active operator to perform it.
Serial476-472 completed this authorized cleanup:647 exact
receipt/manifest-proven test videos,98534076040bytes, with132 unproven videos
untouched. It independently verifies all current data and surviving host objects,
requires naturally retired app/Home/camera/audio idle, hashes each exact file
immediately before deletion and journals exact MediaStore-ID/unindexed-file
removal. Original471 stopped after its first exact deletion because Android's
content CLI returned empty success stdout rather than `Deleted 1 rows`. Read-only
inspection confirmed the intended file/row absent and host object intact; the
original failure is retained. Explicit476 recovery requires a fresh independent
snapshot/readback matching every original record except that one removal before
reconciling its journal and continuing. Empty success is accepted only with
independent file/row absence proof; an in-flight record precedes each mutation.
Fresh full preservation/readback and `reconcile-phone-cleanup472.py` completed:
482 records are exactly1129 minus647 authorized removals, every retained hash
unchanged, all132 unproven videos untouched. Receipt
`camera-sdr472-preservation.json` and its exact verified manifest/alias are the
current baseline. No cleanup operator is active.
Never blindly retry an existing operation journal or reuse the pre-removal
manifest as current; inspect a failure stage first. No concurrent phone operator.

**Earlier checkpoints carried into27288:** actual427 completed four sustained normal-Fn
ultra/9.8x HLG/PQ8K50 captures,13576 decoded frames, zero encoded estimated
missing intervals and zero reliable owned-buffer losses. Startup graph hashes
and exact recorder-only routing independently checked429. Normal settings/Home
idle restored; preservation428 independently verified1093 records, all1089
preceding paths/media and four fresh hashes. Guarded delivery432 completed
with original signer/UID/grants,15 native equalities and all1093 records
independently verified before/after. Baseline432 confirms Home/camera/audio idle
and records exact consumed-APK removal after hash/no-reader checks.
Installed27283 conservatively removes every rear recorder-only8K60 HDR50M
choice based on retained398's timing failures, without inventing original
startup graph proof or equating encoded estimates with exact sensor losses.
Targeted430 passes59 Fn cases; full431 passes120 classes/1126 cases, zero
failures/errors,16 skips and assembles27283 (71037726bytes, SHA256
`bb7b5efc550ff40de3c2fbecc982c38295134e9e2f8fd410d9f9a187f9b4f8d7`).
All67 operator cases pass431, including lens-specific full-row failure scans.
Actual433 completed the seven remaining sustained8K30 HDR Fn cells:14311
decoded frames,29.564-29.932fps,68.069-69.175second spans, zero estimated
missing intervals, reliable owned-buffer losses or capture failures, continuous
audio and normal settings/Home idle restored. Independent435 verifies all media
and startup hashes, exact recorder-only routing and whole failed-rate rows:
main/3x50+60 absent; ultra/9.8x60 absent with50 retained. Main HLG already
passed405, completing bounded sustained delivery coverage for all eight HDR30
cells. Near-repeat imagery remains unqualified without physical references.
Independent preservation434 completed1100 records. Serial436-439 completed
three SDR8 and four SDR10 rear8K60 Fn sustained recordings at50M, with normal
restoration and independent preservation between batches. Preservation439
checked1107 records, every preceding path/media and four fresh SDR10 hashes.
Independent441 verifies27507 decoded frames, exact shared-preview startup
graphs and hashes. Main/ultra/9.8x pass the sustained timing screen in both
colors (main SDR8 one estimated interval/66seconds; other five zero).
3x SDR10 fails with32 estimated intervals/66.064seconds despite59.079fps and
zero reliable owned-buffer losses. Installed27284 hides that exact
firmware/direct4/HEVC50M8K60 SDR10 choice without extrapolating to other bitrates,
logical graphs or passing3x50. Targeted440 passes60 Fn cases; full442 passes
120 classes/1127 cases, zero failures/errors,16 skips and assembles27284.
Corrected443 operator tests pass68 cases;442's selector-fixture error is retained.
Guarded delivery443 completed against preservation439 with original signer,
UID/grants,15 native equalities and all1107 records checked before/after.
Baseline443 confirms Home/camera/audio idle and exact consumed-APK removal.
Actual444 completed all four sustained rear8K50 SDR10 Fn cells and normal
restoration. Independent447 checks13188 frames/media hashes/exact startup
graphs: ultra/9.8x pass timing (two/zero estimated intervals over66seconds);
main/3x fail with16/26 estimated intervals despite49.792/49.634fps and zero
reliable owned-buffer losses. The complete3x row confirms60 absent.
Installed27285 hides exact main/3x direct HEVC50M8K50 SDR10 choices.
Targeted448 passes61 Fn cases; full449 passes1128 cases and assembles27285;
69 host operator cases pass.
Original preservation445 failed historical path equality after a date rollover:
only `DCIM/PhotonCamera/PhotonLog/log-2026-11-04.txt` disappeared, consistent
with existing ten-day retention in util/Log.java. Do not relabel445 as a pass.
Independent446 reverified all1111 current records, all preceding photos/videos,
four fresh capture hashes and the exact missing diagnostic content in its
original preserved object. `previousPathsRetained=false` remains explicit;
no restoration/deletion was performed by the operator. Alias now points to the
verified current manifest. Guarded delivery450 completed against that
reconciled baseline with original signer/UID/grants,15 native equalities and
1111 records independently verified before/after. Baseline450 confirms
Home/camera/audio idle and exact consumed-APK removal.
Serial452-455 completed/restored eight sustained Fn recordings.
Independent458 verifies21079 frames, media/startup hashes and shared-preview
graphs. All four SDR10 rear8K30 cells pass with zero estimated intervals or
reliable owned-buffer losses; main50 and3x50/60 absence is observed across
whole rows. SDR8 rear8K50 ultra/9.8x pass with one/zero estimated intervals;
main/3x fail19/24 intervals over66seconds despite49.747/49.664fps and zero
reported owned-buffer losses. Preservation455 independently checked1119
records, every1115 preceding path/media and four fresh SDR10 hashes.
Installed27286 extends the exact main/3x HEVC50M8K50 exclusions to SDR8.
Full457 passes120 classes/1129 cases, zero failures/errors,16 skips and
assembles27286;71 host operator cases pass. Original456 test fixture failure
(old100M selection retained between iterations) is preserved; explicit50M
initialization corrected it. Guarded delivery459 completed against preservation455
with original signer/UID/grants,15 native equalities and1119 records independently
verified before/after. Baseline459 confirms Home/camera/audio idle and exact
consumed-APK removal. Serial460-461 completed four sustained SDR8 rear8K30
Fn recordings and restoration. Independent462 verifies7889 decoded frames,
29.564-29.951fps over66seconds, zero estimated missing intervals or reliable
owned-buffer losses, media/startup hashes, exact shared-preview graphs and
complete main50/3x50+60 exclusion rows with main60 retained. Each has one
capture-callback gap event, distinct from zero encoded estimates and owned losses.
Preservation461 verified1123 records, all1119 preceding paths/media and four
fresh hashes. Serial465-466 completed three normal-Fn SDR8 rear8K60 routes
at200Mbit/s and restoration. Independent467 rehashes media/startup/resource
files and verifies11802 frames/exact shared-preview graphs. Main has one
estimated interval/66seconds, ultra/9.8x zero; all zero reliable owned losses.
Independent packet-byte/time-span bitrate is179.570-180.233Mbit/s, matching
stream reports but not exact200M conformance or proof of forced fallback.
Twelve recording-time samples show thermal status0, battery26.0-28.8C and
process PSS603586-644762KiB. These are bounded observations, not hours-long
endurance, global-memory or no-leak qualification. Preservation466 verified1126
records, all1123 preceding paths/media and three fresh hashes.
Serial468-469 completed three SDR10 rear8K60 normal-Fn200M endpoint captures,
restoration and independent preservation469:1129 records/all1126 preceding
paths/media/three fresh hashes. Independent470 verifies11797 frames, main one
estimated interval/66seconds, ultra/9.8x zero, all zero reliable owned losses,
exact startup/media/resource hashes and packet bitrate179.928-180.274Mbit/s.
The3x cell is uncaptured, not a camera failure: operator selected60fps while
the old50M bitrate still correctly hid it. The host now chooses the candidate
bitrate before the dependent Fn rate, retaining nonverified entry order.
The initial473 regression expectation failure remains; corrected474 passes74
cases and475 passes75 including verified-manifest/count admission after cleanup.
Cleanup472's baseline is now reconciled. Once the physical charging recovery
and original safety gates pass, retry only3x SDR10/8K60/200M with
`--color-cell 3x sdr10`; do not replay the three completed cells.
Broader HDR/bitrate and continuous-endurance work remain.
The maintained operator's `--verified-8k-bitrate-mbps` explicitly changes the
requested endpoint on existing normal-Fn8K routes; exact HDR50 and warning-only
routes reject it. It does not force unsupported UI choices or confer qualification.
`--sample-resources` requires sustained8K and reaches the canonical host
recorder. It retains hash-proven battery/thermal/PID-memory/device-storage and
host-free-space samples during recording at0/20/40/60seconds, with the original
battery/temperature/host-space guards and normal-stop retirement on violation.
Full464 video host tests pass74 cases;463 operator tests pass72 cases.
This changes host observation only, not installed app code or acceptance gates.
New478 video-host regressions pass79 cases;479 operator regressions pass77,
including the maintained parent-to-child-to-recorder option path. Original478
operator fixture failure (missing synthetic AST line location) is retained;
479 corrects the fixture rather than weakening runtime checks.
`--continuous-endurance-seconds 61..3600` is opt-in and accepts exactly one
previously demonstrated27286 normal-Fn SDR10/8K60/200M main/ultra/9.8x cell,
with `--sustained-8k --sample-resources` and an explicit `--color-cell`.
It reaches canonical `record.py --endurance-until-limit`, which performs
preflight and twenty-second owned-process/foreground/output-growth/resource
checks, retaining hashed raw thermal/HAL data. It retires normally at30%
battery,40C battery temperature, an Android thermal warning,27GiB device
free-space reserve,25GiB host floors, or the double transfer/preservation
reservation plus observation headroom. Unknown telemetry/stalled output remain
failures, not successful endurance limits; partial outputs are retained.
A non-multiple-of-twenty cap is observed exactly. A duration-cap stop is
explicitly distinct from reaching a safety boundary. Large transfer/hash and
full8K decode deadlines are separately bounded; lengthy decode occurs only
after camera/audio retirement/Home, never substituted by a sample-only pass.
This preparation is host-tested only. No long recording or lifetime claim
exists, and no new APK is needed for these host-only changes.
Physical detail/precision/HDR and AV-sync gates remain separately blocked by
missing physical references. Wider bitrate endpoints remain open.

**Latest user UI request (2026-11-14):** add a dismissible preview-pause dialog
for qualified recorder-only8K modes and hide normal UI choices exceeding two
actual dropped frames per minute. This overrides earlier advisory-only loss
policy. Use sustained reliable loss evidence; encoded timestamp gap events are
not exact lost-frame counts. Dialog Fn source and global acknowledgement-only
suppression are implemented; targeted387 passes60 cases and full388 passes
120 classes/1118 cases, zero failures/errors,16 skips. Installed in27280;
real dialog persistence subsequently passed415 on27281. Source additionally covers actual recorder-only8K recording-start
callbacks for settings/preselected modes, with owned-input and live-view checks,
no stacked dialogs and view-destruction dismissal. Targeted390 passes the
quick-controls, recording-ownership and shutter-acceptance suites. Device checks
were exercised405/415, with preservation416 complete. Wider strict loss-based
mode filtering remains unfinished.
Do not promote newly tested modes on average-rate success alone under this
revised policy. Keep diagnostic trials, original outputs and unknowns separate.

**Active assignment (2026-11-14): finish all remaining8K-related work.**
Use the active8K register in `CAMERA_BACKLOG.md`: reconcile existing passes
first, finish8K50/60 HDR trials, integrate/qualify newly proven modes through
Fn, then address8K bitrate/endurance/recovery and distinct quality/precision/
sync gaps. Keep3x8K60 SDR8 and shared-preview HDR failures explicit.
No additional cinematic sweep, front work, firmware/security change or vendor
reverse engineering is authorized. The eight8K50 recorder-only HLG/PQ
trials385 completed and preservation389 verified1074 records. Actual393
finished eight sustained8K60 captures and restored settings/Home idle.
Preservation395/416/421 completed. Actual418's six sustained non-main8K50
HLG/PQ trials finished/restored. Actual427 now owns the handset for four
sustained normal-Fn ultra/9.8x HDR50 cells on installed27282;
no concurrent device operation.

**Latest user decision (2026-11-14): prioritize extremes.** Finish the active
batch with normal restoration and independent preservation; prioritize extreme
rear modes over additional exhaustive lower-mode sweeps afterward. Lower
combinations may be assumed compatible provisionally for progress, but must
remain explicitly untested/deferred for manual or later qualification, never
counted as verified passes. Retain all actual failures and existing evidence.
No blanket mode enablement, altered high-speed gates or firmware/vendor changes
are authorized by this testing-priority decision.

**Subsequent user decision (2026-11-14): drop remaining4K50 testing.**
Prefer4K30/60; do not start the twelve remaining4K50 normal-Fn cases. Keep
them deferred/untested for manual or later checks, retaining their successful
Lab evidence and existing mode availability. The twelve4K25 Fn recordings
already passed383 (2710 decoded frames,24.720-24.995fps, audio, zero encoded
gaps); preservation384 is running against1054 prior records and must finish
safely. No further cinematic25/50 sweep is requested.4K60 HDR failures remain
distinct despite other passing4K30/60 recordings.
Preservation384 completed:1066 records, every1054 preceding path/media and
twelve fresh4K25 hashes verified; normal settings/Home idle restored.
Reconciliation384 closes the revised60-cell Fn scope with18910 decoded frames
and35 encoded gaps, retaining twelve user-deferred4K50 Fn cells as untested.
The next extremes-first task explicitly covers eight8K50 and eight8K60 HLG/PQ
recorder-only cells, distinct from previously qualified8K30 HDR and higher-rate
SDR10. The eight8K50 trials385 finished in canonical27278. Main HLG/PQ fail exact
50fps at47.381/47.822fps; six non-main cells pass short format/rate checks.
3x HLG/PQ show one/four estimated missing intervals in about9seconds, while
ultra/9.8x short clips show zero. No cell has sustained loss qualification.
Preservation389 completed:1074 records, every1066 preceding path/media and
all eight capture hashes independently verified, normal settings/Home idle.
Actual393 requested60second8K60 clips on installed27278, baseline389.
All eight captures finalized, but the child stopped before decoding because
the startup recorder-only configuration line had been evicted from the phone
log ring during the sustained interval. Original child results remain
INCOMPLETE and are not eight proven hardware failures or normal-UI passes.
Preservation395 is retaining all eight outputs against1074 prior records.
Local-only reconciliation398 is fully decoding the existing media; it cannot
restore missing recorder-only graph proof and leaves normalUiQualified=false.
The actual main HLG/PQ callbacks contain11/10 reliably numbered recorder-buffer
losses over66.039/66.024seconds, exceeding two/minute independently of encoded
timestamp estimates. Non-main owned callback rates vary; await full decode.
The maintained operator now supports explicit `--sustained-8k` on existing8K
routes only:60second requests, unchanged lenses/rates/colors/bitrate and no
automatic no-drop claim. All52 operator regressions pass391.
Full392 passes120 classes/1121 cases, zero failures/errors,16 skips; both-ABI
assembly produced27279 (71036782 bytes, SHA256
`bb9427c46dfcdb737508f82842163f9d99456c758997f61c092e912df4c16651`).
The obsolete undeployed27279 binary was retired before the next assembly.
Initial exact-firmware/direct HEVC50M Fn exclusions now remove3x8K60 SDR8
and main recorder-only8K50/60 HLG/PQ. This conservatively hides demonstrated
rate/loss failures without claiming other bitrates/graphs are qualified.
Both measured and advertised admission paths honor the rejection; other
untested combinations are not no-drop passes. Targeted400 passes; full401
passes120 classes/1122 cases, zero failures/errors,16 skips and assembles27280
(SHA256 `3b127ef2e766b4bf5e787dc070f07fb8ddefdb501ec5808544a6286ad484bb72`).
Preservation395 completed1082 records, every1074 preceding path/media and
all eight fresh hashes. Guarded delivery402 completed, installing27280 with
original signer/UID/grants,15 native equalities and1082 independently checked
records before/after. Baseline404 references installation402/preservation395,
with Home confirmed using actual resumed-activity fields. The consumed host
APK was removed after exact hash/no-reader checks. Actual405 checked main
8K30 HLG through Fn: the real warning, the complete failed-rate option row and
a sustained recording. No persistent-checkbox qualification
is claimed yet. The warning-aware operator also supports an explicit
single8K cell to avoid replaying other cells; all56 operator regressions pass.
Canonical decoder now reports a rationally normalized two-intervals/minute,
minimum60second timing budget. Short clips and FPS probes cannot qualify;
it is not exact sensor-drop or repeated-content proof. Host394 passes69
cases, including the real sustained encoded missing-frame regression.
The maintained recorder now checkpoints startup logs before its sustained
wait, retaining their hash separately from fresh terminal retirement evidence.
The matrix checks startup plus final logs for graph proof, without using an
old terminal report to fake current retirement. It can acknowledge the exact
preview-warning dialog without toggling suppression. Host399 passes71
record/decode tests and52 session operator tests;396/397 fixture failures are
retained. Existing393 recordings are not relabeled graph-proven.
The Fn operator now also retains each actual warning UI dump and acknowledges
only its owned OK button once without changing suppression. Reappearing
dialogs fail explicitly; all53 operator regressions pass403.
No parallel handset work or unqualified Fn promotion is allowed.

Actual405 has finalized its recording and observed the complete main Fn rate
row:24/25/30/90/100/120/240fps, with50/60 absent. Decode and parent restoration completed:2039 frames at29.932fps, zero
estimated missing intervals and zero reliable owned buffer losses over68seconds.
Preservation411 independently checked1083 records, every preceding path/media
and the new capture hash. Guarded delivery412 and preservation416 completed.
The first retained393 main HLG clip fully decoded398:3880 frames,58.693fps,
67 estimated missing intervals and11 reliable owned recorder-buffer losses.
It fails requested60fps and the sustained timing budget; missing startup graph
proof remains unavailable, and the original393 receipt is unchanged.
Local398 also decoded ultra HLG at58.922fps with three estimated missing
intervals (2.724/minute) and zero reliable owned-buffer losses, and3x HLG at
55.621fps with289 estimated intervals and zero reliable owned-buffer losses.
Ultra fails the conservative timing budget;3x fails requested rate as well.
These counts are not equivalent to exact sensor drops. Ultra's downscaled
imagery has3893 near-repeat pairs despite zero exact native decoded repeats;
without a moving reference this cannot distinguish a static scene from a freeze
or establish native detail, effective precision or physical synchronization.
Local398 is now complete: all eight retained clips fully decoded,30126 frames.
Every clip exceeds the conservative two-intervals/minute timing screen; five
also fail requested60fps. Final HLG/PQ rates by lens are main58.693/59.025,
ultra58.922/59.815,3x55.621/55.856 and9.8x54.056/53.873fps.
Main's11/10 owned buffer losses independently exceed the actual-loss budget.
Other lenses have zero reported reliable owned-buffer losses, which does not
override encoded cadence failures. Original393 startup graph proof remains
unavailable, original receipts remain unchanged and no normal-UI pass is claimed.
Source now exposes the existing global suppression in Video settings through
the standard managed switch, enabling reset without clearing data. Targeted407
passes62 cases; full408 passes120 classes/1123 cases, zero failures/errors,
16 skips and assembles27281 (71037726 bytes, SHA256
`0b039337930ef66a6b764862b723d1bdccb402fa143e9d13ed1ececd82f8ce74`).
Guarded delivery412 completed against preservation411 with original signer,
UID/grants,15 native equalities and1083 records checked before/after; the
consumed27281 APK was removed.
The maintained operator has a single-main8K30 HLG UI-only trial, journaled
suppression restoration and no capture/decode success claim. It checks the
checkbox over Home/resume, a confirmed new PID after background-only `am kill`, and the reset;
it refuses to force-stop an unretired process and retains original suppression.
Actual415 passed those checks: new PID22008->28417, suppression persisted,
settings reset restored an unchecked warning, main HLG/PQ50/60 were absent,
and3x SDR860 was absent while50 remained. No capture occurred; original false
suppression, normal settings and Home camera/audio idle were restored.
Actual414's HDR-to-SDR transition was legitimately blocked while HDR-only mode
remained selected; original incomplete receipts are retained. The corrected
operator resets through the existing normal preset before inspecting SDR.
All64 operator regressions pass415;409's old restoration-fixture failure is
retained. No other HDR50/60 route has been promoted.
Preservation416 independently checked all1083 records after UI QA, all preceding
paths/media unchanged, no new captures and Home camera/audio idle.
Actual418 runs six non-main8K50 HLG/PQ60second trials against that fresh baseline,
without replaying the two known main50 failures. No new positive admission is
claimed before sustained decode/loss evidence and independent preservation.
Future cold probes signal only the validated idle app PID.
The first four418 cells pass rate/decode, but3x HLG has10 reliable owned-buffer
losses over67.988seconds and exceeds the timing screen (27.334 estimated
intervals/minute). Ultra HLG/PQ and9.8x HLG have zero owned-buffer losses and
pass the sustained timing screen so far; full-batch preservation is still pending.
Source419 hides exact direct HEVC50M3x recorder-only8K50 HLG; the integrated
Fn regression passes. This new exclusion is not yet installed.
Full420 passed120 classes/1124 cases for that earlier source.
Actual418 subsequently completed all six clips (20314 decoded frames), restored
normal settings and Home camera/audio idle.3x PQ has three estimated missing
intervals over68.004seconds (2.647/minute) despite zero owned-buffer losses;
both3x HDR50 choices now have exact50M exclusions.
Ultra/9.8x HLG/PQ have zero owned-buffer losses and pass the sustained timing
screen. Independent421 checked1089 records, all1083 preceding paths/media and
six fresh hashes. Source423 admits only those four exact direct50M recorder-only
HDR50 routes; target-bitrate admission is checked before changing preferences.
The first422 regression caught use of the old saved bitrate; corrected423 passes
58 Fn and66 operator cases. Full424 passes120 classes/1125 cases, zero
failures/errors,16 skips and assembles27282 (71037726bytes, SHA256
`ebdf2a8fafad4f9751ed28cffed89b704c8253dae944388228d6b01c08aea4e8`).
Delivery426 completed against421 with original signer/UID/grants,15 native
equalities and1089 independently checked records before/after. Baseline426
references those receipts and hashes the integrated sources; the consumed27282
APK was removed after exact hash/no-reader checks. Actual427 now runs the four
sustained normal-Fn HDR50 trials. Do not start another handset writer until
normal restoration and independent preservation finish.
Afterward, the maintained3x8K30 HDR observer can check the new50fps exclusions
while filling missing sustained30fps evidence; no need to replay known failed50.

Continue in the canonical in-place checkout at `/mnt/code/sources/PhotonCamera`,
on `dev`. Read the repository instructions and current README first. Do not
create another app copy to continue completed feature work.

The user explicitly excluded the front camera on2026-11-13. Continue rear-camera
work only; do not investigate, test or repair the front camera, or count its
historical failures as a completion blocker. Rear HFR work remains in scope.
The user explicitly prioritizes rear slow motion: qualify actual high-frame-rate
capture and slowed playback, not just nominal FPS labels or lower-rate output.
Explicitly include experimental240fps and higher-rate requests, including
exact560fps even if unadvertised, within existing bounded application-side
routes and safety/data guards. No firmware/security modification is authorized.

**Latest priority change:** defer further color/UI qualification until the
conditional AVC slow-motion sequence is resolved:720p240 first,1080p240
only after720p works, and exact480/520 at both sizes only after both240fps
gates work. Do not substitute560/500 for520.
The earlier24 regular-session240/560 failures remain reconciled278.
The color driver279-290 was safely deferred: its current sixth1080p25
capture finished, then the parent restored all rear normal1080p30 settings
and Home camera/audio idle before the outer scheduler stopped. Original
batch283 remains INCOMPLETE (five parent-accounted passes plus the independently
completed sixth matrix); reconciliation291 preserves all six actual passes
and their outputs. Total color coverage is30/72, not a completed72-cell run.
Installed27272 adds explicit default-off720p/1080p240 AVC CHS presets with
silent30fps playback, exact fixed240 session parameters and video-only
recorder metrics. Ordinary HEVC Lab remains regular/equal-rate. Full build294
passes120 classes/1104 tests, zero failures/errors,16 skips;31 current session
operator regressions pass. In-place delivery retained the original signer,
UID10194, grants,15 native equalities and939 independently verified data records.
Actual four-rear720p240 trials298 reached CHS configuration and recorder start
but did not qualify. Main/3x fail with camera error4; ultra-wide/9.8x fully
decode160 H264 frames each at only1.875180/1.890955fps slowed playback, with156
encoded gaps each. Their reconstructed callback counts are not physical frames;
reported sensor frame durations are about66ms, not a240fps source proof.
Reconciliation300 retains all original outcomes and partial outputs.
Normal settings/Home idle were restored. Preservation299 independently verified
943 records. Four EIS/OIS-off controls301 also fail; exact original EIS/OIS-on
values and normal settings/Home idle were restored. Preservation302 independently
verified947 records, all prior media and four new output hashes; previous
preferences are byte-identical. Retained vendor logs show mainHFR choosing
16320x12256/10fps QUADCFA mode0 and failing IFE allocation despite the requested
240fps public CHS route. No firmware/configuration or guessed mode tag changed.
Source correction27273 now explicitly carries the slow-motion EIS/OIS choices
in configuration-time parameters as well as repeating requests; ordinary
high-speed policy is unchanged. Focused303/full304 pass120 classes/1106 cases,
zero failures/errors,16 skips;31 session operator cases pass.
Finite delivery305 completed successfully: actual27273 installed with the
original signer, UID10194, grants and15 native equalities; all947 records were
independently verified before/after. Successor307 passed that installer gate
and completed four actual CHS trials307, all failing genuine-rate qualification.
Actual initialization logs show mainEIS/OIS0/0 but the other threeEIS/OIS1/0:
per-lens snapshots re-enabled EIS after the initial readback. Therefore307
does not prove four unstabilized controls. All951 records were independently
verified309; previous preferences are unchanged and normal settings/Home idle
restored. The maintained operator now journals/disables/restores EIS after
selecting each lens and requires actual configuration-time EIS/OIS-off logs.
Corrected310 reached actual EIS/OIS0/0 capture on main and ultra-wide; both
still fail genuine-rate qualification. It stopped before3x/9.8x because the
new selected-lens restore tried to access camera controls while Home after
host decoding. Its original incomplete batch and all outputs remain retained.
The maintained restore now relaunches the canonical app first;37 operator
regressions pass, including Home recovery and an exact remaining-lens roster.
Recovery311 restored both journaled lens values and original main EIS.
Preservation313 independently verified953 records, every951 prior path/media
and both new output hashes; previous preferences are unchanged, normal settings
and Home idle verified. Original310 remains incomplete;312 was not started.
The two remaining3x/9.8x controls314 completed with actual EIS/OIS0/0:
3x fails camera error4/IFE allocation;9.8x fully decodes160 H264 frames but
only1.890955fps slowed playback and156 encoded gaps. Exact settings restored.
Independent316 verifies955 records, all953 preceding paths/media, both new
hashes, unchanged previous preferences and Home camera/audio idle.
Together310+314 prove all four actual unstabilized controls fail genuine240.
There are16 actual AVC720p240 attempts across298/301/307/310/314; older
controls without per-lens initialization proof are not relabeled unstabilized.
Vendor HFR selects full-resolution main200MP10fps, ultra50MP15fps,
3x200MP7fps and9.8x50MP15.13fps modes; main/3x fail IFE resource allocation.
This is an evidenced current Camera2/vendor-mode-selection failure, not proof
that the physical hardware or every alternate integration cannot do240fps.
The new alternate-entry task is active ahead of color/UI work. Earlier4K60/8K
forcing used regular Camera2 sessions despite relaxed advertised admission.
CameraX's high-speed path uses camera-camera2; an NDK wrapper alone is not a
provider/HAL bypass. Actual package inspection found Aperture as VIDEO_CAPTURE
and no com.oplus.camera/com.oppo.camera application; no OEM app was launched.
Standalone public Camera1 probe317 failed before enumeration/open because
ActivityThread had no Application context (actual exit137, not a hardware result).
Shared public probe code now runs through an explicitly admitted canonical-target
instrumentation test, without changing existing DUMP/manualPhoto guards or the
installed27273 APK. Actual318 opens/releases rear Camera1 ID0 under UID10194;
returned FPS tops out at60, all three high-speed CamcorderProfiles are absent,
and no HFR controls were returned. No preview, recording, front open or saved
setting mutation occurred.319 independently verified all955 records unchanged
from316. Actual320 rejects public fixed240fps720p preview parameters and restores
the originals;321 independently verifies all955 hashes again.
Actual322 additionally accepts/readbacks an ordinary720p30 control, then rejects
range-only240, scalar-only240 and combined240 requests. Every original parameter
is restored and Camera1 released. No preview or recording was started. Full
post322 data verification323 independently verified all955 records unchanged.
Cleanup324 confirmed the temporary instrumentation package had no user data,
retired that exact package and consumed binaries, and reclaimed78,665,163 bytes.
These are real public-API configuration
outcomes, not a qualified alternate recording/UI backend or physical hardware limit.
Official Android16 NDK reference ACameraDevice.cpp lines807–808 explicitly submit
endConfigure with isConstrainedHighSpeed=false; a plain native wrapper does not
add a public CHS route or bypass the camera provider. This source reference does
not authenticate the installed vendor library/driver.
The next bounded alternative is canonical encoder-only AVC240 CHS, retaining
the exact owned recorder output but omitting live preview. Generic recorder-only
routing is separate from HDR-only input semantics; saved keys and preset indices
remain unchanged. Full335 passes120 classes/1110 cases,
zero failures/errors and16 skips;44 maintained operator and65 video-tool cases pass.
Further tracing found its SDR preview-pause notice still inside the old HDR
guard. The corrected Controller session path passes focused334 and full335.
Both-ABI336 candidate27276 is installed337 with original signer/UID/grants,
15 native equalities and955 independently verified data records before/after.
Actual four-rear720p240 encoder-only trials341 completed with one owned output
and configuration-time EIS/OIS0/0 on every lens. Main/3x report camera error4;
ultra-wide/9.8x decode160 frames at1.875180/1.890955fps slowed playback, with156
gaps each. There are now20 actual AVC720p240 attempts, none genuinely qualified.
Independent342 verifies959 records, every preceding path/media and all four
new hashes; settings and Home camera/audio idle are restored. Reconciliation343
retains the original outcomes.
The next default-off alternative is regular-session encoder-only AVC240,
still Camera2 in the same canonical backend. Existing CHS presets/indices remain
unchanged. Full345 passes120 classes/1114 cases with zero failures/errors and16
skips;47 maintained operator regressions pass346 and65 recording/decoder cases
pass349. Both-ABI347 assembles27277; guarded delivery348 independently verified
all959 records before/after installation with original signer/UID/grants and15
native equalities. Actual rear720p240 regular-session trials352 completed with
REGULAR one-owned-encoder markers and EIS/OIS0/0 on every lens. All four report
camera error4,11 real owned capture callbacks and about16.66ms sensor frame
durations, not240fps. Each partial fully decodes11 frames at6.819-6.832fps slowed
playback. Normal settings/global and per-lens stabilization/Home idle are restored.
Whole-data preservation354 independently verifies963 records, all959 preceding
paths/media and the four new hashes; Home camera/audio idle is verified.
Reconciliation358 combines the real sensor ledgers, full partial decodes and
preservation without replacing any original failure. Total AVC720p240 attempts are24:
20 CHS plus four regular, separate from the older24 HEVC240/560 probes.
Original child receipts retain an incorrect CHS scope caption; actual REGULAR
markers and regular callback-domain evidence establish their route. Only future
receipt generation is corrected;48 operator regressions pass357. No outcome was
reclassified as successful.
Cleanup353 retired the exact consumed APK after confirming no reader and
observed71,036,928 host bytes freed; source and user data were untouched.
The official Android16 Camera1 recorder reference forwards playback frame rate
to CameraSource; capture rate supplies a timing interval, not a new sensor-mode
selector. CameraSource rejects rates absent from its supported list before setting
parameters. These public reference paths explain why merely wrapping Camera1
MediaRecorder does not establish an escape from the actual318/322 configuration
limits; they do not authenticate this handset's vendor implementation.
References: [StagefrightRecorder](https://android.googlesource.com/platform/frameworks/av/+/android-16.0.0_r1/media/libmediaplayerservice/StagefrightRecorder.cpp#1933)
and [CameraSource](https://android.googlesource.com/platform/frameworks/av/+/android-16.0.0_r1/media/libstagefright/CameraSource.cpp#300).
The current high-speed alternate-entry task is blocked on a working vendor
HFR mode-selection interface/authenticated implementation, not an assertion
that every possible integration or the physical hardware is incapable.
The wider backlog continues. All six remaining1080p25 HLG/PQ cells pass360
through canonical27277, with normal settings/Home idle restored. This makes
36/72 total actual color passes; all30 earlier passes and incomplete283 remain
unchanged. Independent preservation361 verifies970 records, every preceding
path/media and the six new hashes, with Home camera/audio idle. Reconciliation361
checks36 unique cells/10774 decoded frames against the preserved hashes.
All twelve rear1080p50 SDR10/HLG/PQ cells pass362 with5341 fully decoded frames,
49.088-49.962fps and continuous audio;19 encoded gaps remain. Exact roster,
all-rear normal settings and Home camera/audio idle are verified. Color coverage
is48/72, not complete. Independent preservation363 verifies982 records, every
preceding path/media and all twelve new hashes, with Home camera/audio idle.
Reconciliation363 checks48 unique cells/16115 decoded frames against preserved
hashes. All twelve rear4K25 SDR10/HLG/PQ cells pass364:2714 fully decoded
frames at24.720-24.986fps, with audio and zero encoded timing gaps in these
short clips. Independent preservation365 verifies994 records, every982 preceding
path/media and twelve new hashes, with Home camera/audio idle. Reconciliation365
verifies60 unique cells/18829 decoded frames against preserved hashes.
All twelve4K50 cells pass366:5335 decoded frames at49.088-49.962fps,
with audio and18 encoded timing gaps. Independent preservation367 verifies1006
records, all994 preceding paths/media and twelve fresh hashes, with Home idle.
Reconciliation367 verifies72 unique cells/24164 decoded frames against preserved
hashes;41 encoded gaps remain across the complete Lab grid.
The maintained parent now accepts explicit normal-Fn25/50 color/resolution
qualification, keeping the72-cell rear roster and50Mbit/s requests without
selecting a forced Lab preset. All50 operator regressions pass368.
Candidate27278 integrates only those exact firmware/direct-rear/size/rate/color
routes through existing Fn. Normal measured-mode entry clears inactive slow/
regular flags. Targeted370 and full371 pass; full counts are120 classes/1116
cases, zero failures/errors,16 skips. Both-ABI assembly passes; source/APK
bookends are372. The first rendering-heavy fixture369 exhausted its heap;
the bounded production-Fn/model regression passes without changing test limits.
These are Robolectric regressions, not device acceptance.
Guarded delivery373 installed27278 in place with original signer/UID10194/grants,
15 native equalities and all1006 records independently verified before/after.
Fresh374 verifies installed/source equality and Home camera/audio idle.
Cleanup374 retires only the consumed host APK with no reader, reclaiming
71,036,928 observed host bytes; no source/user data or binary backup changed.
All twelve normal-Fn720p25 SDR10/HLG/PQ cases pass375:2740 fully decoded frames
at24.720-24.986fps, audio and zero encoded timing gaps in these short clips.
Normal settings/Home idle are restored; independent preservation376 verifies1018
records, all1006 preceding paths/media and twelve new hashes. Reconciliation376
checks all twelve Fn hashes against preserved data. All twelve720p50 normal-Fn
cases pass377:5393 decoded frames at49.200-49.962fps, with audio and19 encoded
gaps. Settings/Home idle are restored; independent preservation378 verifies1030
records, all1018 preceding paths/media and twelve new hashes. Reconciliation378
verifies24 normal-Fn cells/8133 frames against preserved hashes.
All twelve1080p25 normal-Fn cases pass379:2716 decoded frames at24.720-24.986fps,
audio and zero encoded timing gaps in these short clips. Normal settings/Home
idle are restored; independent preservation380 verifies1042 records.
All twelve1080p50 normal-Fn cells pass381:5351 decoded frames at49.089-49.959fps,
audio and16 encoded gaps. Preservation382 verifies1054 records, all1042 preceding
paths/media and twelve new hashes, with normal settings/Home idle restored.
Reconciliation382 verifies48 normal-Fn cells/16200 frames against preserved
hashes;35 encoded gaps remain. Twelve4K25 Fn cases are running383;4K50 is pending.
Cleanup379 removes only consumed `app/build/intermediates` and `app/build/tmp`
after no-reader checks, reclaiming481,689,600 observed host bytes. Source,
installed app, user data, reports and receipts remain; future builds regenerate
those outputs rather than restoring binaries.
No parallel handset work, blanket normal-Fn
acceptance or whole-backlog completion is implied.
Normal Fn promotion/acceptance
is a separate implementation/integration gate, not inferred from Lab passes.
Do not treat intermediate delivery, one proposed output or source tests as
genuine240fps acceptance. Track91 technical tasks and30 feature groups.
The four additional stages explicitly separate full color-grid reconciliation,
normal-Fn source/integrated tests, guarded delivery and actual normal-Fn recording.
Do not start1080p240 or480/520 unless the genuine preceding gates pass.
Record292 is the939-record preinstall snapshot/readback chain. Retain the
historical missing-trash254 exception rather than claiming universal equality.
Verified cleanup completed231 exact duplicate replacements with26.892GiB
observed free-space gain. Verification295 proves every old media receipt path
resolves to its unchanged verified surviving object. Original media, unique
data, source and current capture directories were not deleted.

## Camera basics: device coverage (2026-11-11)

The user explicitly authorized necessary implementation, bounded builds,
in-place delivery and real-device basics testing without repeated allocation
requests. This is new task authority, not reuse of any historical spent
inspection/build grant. Preserve those originals and all existing user data.
The basics task is **unfinished**; descriptor support and successful host
tests are not substitutes for actual delivered modes.

At the27252 post-controls checkpoint, all rear selections
were restored through the real UI to1080p30 HEVC/SDR8. Original EIS/OIS-on,
auto-lens-off, zoom-unlocked and direct-camera settings are restored; native
main1x is selected. Home retirement has no active camera clients or audio
inputs. All591 current user-data/media records are preserved and device
readback verified in the post-controls manifest below. The temporary
instrumentation package was removed only
after a fresh inventory proved zero files/only empty cache directories and
no process, instrumentation or capture writer; the canonical app remains
installed with its original signer/UID/grants.

The canonical implementation now shares stable FPS indices across Fn, badges,
camera admission and recorder/session configuration: Auto/24/30/60 retain
indices0-3;50/90/120/240/25/100 extend them. Regular fixed-rate admission requires
the exact size, an advertised fixed AE range and sufficient frame duration.
Otherwise SDR requires an exact advertised constrained-high-speed size/range
and a direct camera route. On this stack25/50/90, normal4K60 and normal8K
are not advertised. The user explicitly requires independently working modes
to be promoted rather than permanently disabled by those descriptors.
The current source adds firmware/direct-lens-scoped measured4K60 exceptions
to Fn for all four rear HEVC SDR8/SDR10/HLG/PQ routes. Selecting one atomically
enters the tested regular-session Lab route with the exact selected FPS,
resolution, bitrate and color; ordinary FPS indices remain unchanged.
Current27258 rechecks additionally pass main8K30/50 and3x8K50 using actual
regular-session Lab requests at50Mbit/s:270/500/449 decoded frames at
29.960/50.034/50.028fps, all with stereo audio and no encoded gaps.
The source admits those exact lens/rate SDR8 routes, not other8K colors,
other lenses or9K output. A further3x8K30 check also passes:270 frames at
29.898fps with complete audio/video decode. Both main and3x can therefore
enter8K from normal30fps controls and subsequently select the tested50fps.
These are output/rate exceptions, not bitrate-conformance, native-input,
drop-free or every-mode endurance claims. Other firmware, front/logical routes,
AVC and unqualified100/120fps remain outside these exceptions. Strict normal
and CHS admission is unchanged. **The UI correction is installed on27261.**
Actual normal-Fn main4K60 SDR and main/3x8K50 recordings fully decode536/451/449
frames at59.733/50.034/50.028fps with stereo audio and no encoded gaps.
The same Fn path records genuine4K Main10 BT.2020 PQ, but its latest60fps
request delivers392 frames at44.067fps,88 encoded gaps and71 active recorder
buffer losses. Its100Mbit/s request produces243.498Mbit/s. This remains a
failed rate/bitrate qualification, not a new60fps pass or throughput repair.
All outputs and the initial pre-capture operator failure are retained in
`camera-basics-27261-verified-fn-coverage.json`.
Historical8K evidence remains retained separately from these fresh checks.

The first current native MCRAW trial is **not qualified**: the intended3-second
operator interval overran while accessibility could not reach idle during RAW.
Normal Home lifecycle retired the writer. Independent decoder51 now fully
decodes all1060 frames and verifies every index/footer; metadata auditor52
establishes4080x2292 RAW16 at30.010fps,283 PCM chunks/35.3seconds and14209 gyro
samples. **1059/1060 frame metadata timestamps match exactly**; only the last
retirement frame has the explicitly unmatched fallback. The final warning was
not evidence of an all-frame metadata regression. This is pixel/container
integrity and bounded cadence evidence, not the intended3-second operator
interval, one-minute endurance or complete final-frame metadata accuracy.
The maintained recorder now persists failed receipts and uses owned-process
writer progress during RAW instead of waiting for accessibility idle.
Actual27261 normal Stop now fully pixel-decodes98 frames over3.240649seconds
at29.932278fps, with98/98 exact metadata matches,28 PCM chunks/648960bytes,
1385 gyro samples and valid indexes/footer. All frame deltas are33408750ns;
there are no internal timestamp gaps in this short control. The source
geometry is4080x2292 RAW16/stride8160, not the HUD's4080x3064 input.
All46 host-tool tests pass, including stalled/ended writers, busy UI and
foreign foreground ownership; the original failed receipt-writing regression
is retained separately from its correction. No new APK was needed.
This is bounded normal Stop/control acceptance, not one-minute RAW endurance,
physical AV sync or a fix for the old Home-retirement fallback.
Full preservation and independent readback now verify690 records in
`/home/blin/PhotonCamera-user-data/device-data-20261112-basics-27258-raw-retired/manifest.json`,
also exposed through the exact preserved-root alias
`device-data-20261112-basics-27258-raw-retired-root`.
All686 prior paths remain. Four new shared files include the failed trial and
three additional captures outside the retained operator receipt; the latter
are not qualification evidence.
Current saved settings differ from the historical normal686-record checkpoint.

High-speed request ownership now bridges Camera2's internal callback session
back to the owned public session only after exact device/request/stable-session
checks. Android dispatches CHS callbacks from its internal session, so comparing
them directly with the public wrapper previously lost all cadence evidence.
Current/previous generated request batches remain bounded. Cadence logs now
identify ordinary capture results versus `CAMERA2_HIGH_SPEED_BATCH_RECONSTRUCTED`;
CHS callback counts and repeated frame numbers are not physical sensor counts.
High-speed initialization also supplies its exact fixed AE range before the
HAL chooses a sensor mode, without importing regular-session tunable lists.
This conforms to the public session-parameter contract but did not cure the
observed vendor HFR failure.

**Earlier measured4K60/8K promotion build:**27261/0.97,
SHA256`25d74cabb764d6f855620b9fbd74c34bddcff6b9bff14d2dd64c32b7d93a7a5a`.
It contains measured-mode Fn admission. Full regression/package49 passes
120 classes/1089 cases,0 failures/errors and16 skips; all42 video host-tool
tests pass. Package CRC, signer, notices and all15 packaged/stripped native
equalities were inspected. In-place delivery retained UID10194, signer,
all permission states and all694 current data records, independently readback
verified against `device-data-20261112-basics-27261-preinstall/manifest.json`.
The normal-Fn results above are separate runtime evidence, not inferred from
installation. Final post-QA preservation and independent device readback verify
all698 records in
`/home/blin/PhotonCamera-user-data/device-data-20261112-basics-27261-postqa/manifest.json`;
the exact preserved-root alias is
`device-data-20261112-basics-27261-postqa-root`.
All694 preinstall paths remain, all previous media bytes are unchanged, and
the four new MP4 hashes match the normal-Fn coverage receipts. Three preference
files, the profile marker and the application log changed; both versions remain
preserved. All rear lenses are restored to1080p30 HEVC/SDR8 with main1x
selected. Normal Home retirement has no active camera clients or audio inputs.
Fresh installed/local APK equality was verified before removing the consumed
host APK. The installed27261 app and all data remain. Final acceptance:
`camera-basics-27261-final-acceptance.json`.

The subsequent RAW-control checkpoint independently preserves/readback-verifies
699 records in
`/home/blin/PhotonCamera-user-data/device-data-20261112-basics-27261-raw-control-postqa/manifest.json`.
Its exact preserved-root alias ends`raw-control-postqa-root`. All698 prior
paths and media remain; the single new RAW matches its capture SHA256.
Only the profile marker, per-lens preferences and application log changed.
All rear normal1080p30 HEVC/SDR8/main1x settings are restored and Home has
no camera/audio writers. This supersedes698 as the current data census.

The subsequent sustained main RAW/HEVC baseline is now qualified through
normal application Stop. Native decoding verifies all1804 RAW frames over
60.235976seconds at29.932278fps,4080x2292 RAW16/stride8160, with1804/1804
exact metadata matches and uniform33408750ns deltas. All484 PCM chunks,
11592960 PCM bytes,24324 gyro samples, item boundaries, indexes and footer pass.
The matching normal-Fn main4K30 SDR8 HEVC control fully decodes1977 frames
over66.015456seconds at29.932385fps,100.564217Mbit/s against100Mbit/s requested,
plus3098 continuous48000Hz stereo AAC frames with no gaps/overlaps.
Encoded video has no timing gaps; one sensor-ledger gap is not erased by
that result. Container throughputs are164.475/12.587MB/s using the actual
different geometries/durations, not equivalent quality or sensor precision.
The old Home-retirement fallback, physical AV sync and remaining mode/lens
comparisons remain open. No new Android APK was needed.

All701 records are now independently preserved/readback-verified in
`/home/blin/PhotonCamera-user-data/device-data-20261112-basics-27261-sustained-comparison/manifest.json`,
with exact preserved-root alias`device-data-20261112-basics-27261-sustained-comparison-root`.
All699 previous paths/media remain; the two new capture hashes match their
receipts. Only the profile marker, per-lens preferences and application log
changed. All rear normal1080p30 HEVC/SDR8/main1x settings and Home camera/audio
idle were verified before preservation. This supersedes699 as the current
completed census. Acceptance:`camera-basics-27261-sustained-comparison-acceptance.json`.

The complete36-cell rear720p/1080p/4K25/50/90 Lab sweep on27261 fully
decodes13898 video frames and all audio. All12 exact25fps cells pass at
25.009929–25.051482fps with no encoded gaps; all12 exact50fps cells pass at
49.580993–50.105766fps with19 encoded gaps. All12 exact90fps cells instead
deliver30.062429–60.040027fps and fail unchanged rate checks;9.8x delivers
about30fps, not60fps.50Mbit/s was the exact requested rate, not guaranteed
output. Original failures and measured bitrate variability remain retained.
Coverage:`camera-basics-27261-unadvertised-coverage.json`.
Normal all-rear1080p30 HEVC/SDR8/main1x settings and Home camera/audio idle
were restored before full preservation. Independent readback now verifies
738 records in`device-data-20261113-rates-27261-preinstall`, with the exact
preserved-root alias ending`rates-27261-preinstall-root`. All701 previous
paths/media remain;36 new MP4 hashes match their receipts and the remaining
new path is the new-day application log. Only expected preferences/profile
marker changed. This supersedes701 as the completed preinstall census.

**Earlier rear25/50 promotion build:**27264/0.97,
SHA256`bc2a68163f37d60cb8de78cc172773806ff3f546ae85465dcdfcf12c2d831402`.
Canonical`VerifiedVideoModes` now admits all24 measured direct-rear HEVC
SDR8 tuples at720p/1080p/4K25/50, scoped to the unchanged firmware.
Untested HDR/8K25 and failed90fps remain excluded. Full regression/package103
passes120 classes/1091 cases,0 failures/errors and16 skips; all46 video
host-tool cases pass. Both earlier resource-exhausted attempts98/100 remain
retained. Replacing the single test's24 rendered menu trees with three
representative integrated boundaries allows the complete bounded suite to
pass; it does not replace the required24 real normal-Fn checks.
Package CRC, signer, notices and all15 packaged/stripped native equalities
pass. In-place delivery105 retained UID10194, signer, permissions and all738
records, independently verified after installation.

**Normal-Fn qualification111 passes all24 actual recording/decode cells.**
The25fps cells decode2733 frames at25.009689–25.051544fps with no encoded
gaps;50fps decodes5436 frames at49.478224–50.105779fps with19 gaps.
All8169 video frames and audio fully decode.50Mbit/s requests produce
16.718207–62.783449Mbit/s across the set; no bitrate/no-drop guarantee is made.
The first attempt107 stopped before capture because25fps was horizontally offscreen.
The maintained operator now scrolls only the observed FPS row, boundedly;
five focused host cases cover successful selection and unsafe/absent/disabled
targets. Original107 evidence and successful restoration remain retained.
The111 wrapper initially asserted Home retirement before the asynchronous
preview release completed; its original failure is retained, not rewritten
as success. Fresh observations independently verify no camera/audio clients.
All rear normal1080p30 HEVC/SDR8/main1x settings are restored. Final116
preservation and independent device readback verify762 records in
`device-data-20261113-rates-27264-postqa`, with exact preserved-root alias
ending`rates-27264-postqa-root`. All738 previous paths/media remain; all24
new MP4 hashes match their receipts. Only the application log and profile
marker changed. This supersedes738 as the completed data census.
Acceptance:`camera-basics-27264-verified-rates-coverage.json`.
The consumed exact host APK was removed only after installed/local equality;
the installed app and all data remain.

**Earlier all-rear8K promotion build:**27265/0.97,
SHA256`a647b43d63dc60d2fe2888cdff3ee524da80a12aedc5b1e38f6011aae5ed25ba`.
Eight further8K HEVC SDR8 regular-session Lab recordings pass unchanged
output/average-rate checks and complete video/audio decode: main/3x25fps and
ultra-wide/9.8x25/30/50fps. All2343 video frames decode; two encoded gaps
remain. Combined with earlier main/3x30/50, all direct rear IDs2–5 now have
measured8K25/30/50 SDR8 coverage. The exact firmware/record-only guard,
ordinary FPS indices and unqualified HDR/front/AVC/high-rate exclusions stay
unchanged. This is encoded8K output, not native sensor-input or optical proof.
The new source admits these exact combinations through normal Fn.
Full regression/package126 passes120 classes/1092 cases,0 failures/errors
and16 skips. In-place delivery129 retains original signer/UID/grants,
all15 native equalities and all770 preserved records, independently readback
verified against`device-data-20261113-eightk-27264-preinstall`.
That snapshot retains all762 preceding paths/media and exact hashes for
the eight new clips; only the application log/profile marker changed.
Its exact preserved-root alias ends`eightk-27264-preinstall-root`.
The eight newly admitted ordinary-Fn checks132 now all pass real recording,
unchanged output/rate checks and full video/audio decode:2349 video frames,
25.009929–25.051452/29.564161–29.950414/49.973474–50.105159fps and no encoded
timing gaps.50Mbit/s requests deliver49.228010–51.081459Mbit/s; this is not
universal bitrate or drop-free acceptance. All rear normal1080p30 HEVC/SDR8/
main1x settings and bounded asynchronous Home camera/audio retirement pass.
Full137 preservation and independent readback verify778 records in
`device-data-20261113-eightk-27265-postqa`, with its exact preserved-root alias
ending`eightk-27265-postqa-root`. All770 preceding paths/media remain; the
eight new MP4 hashes match, and only the application log/profile marker changed.
Fresh installed/local equality precedes removal of the exact consumed host APK.
Acceptance:`camera-basics-27265-verified-eightk-coverage.json`.
Historical Lab coverage
`camera-basics-27264-eightk-coverage.json` retains its pre-promotion state.

The canonical host APV recorder now validates explicit RGB10/P210 ingress,
owned writer progress, the complete four-file group, clock/PCM metadata and
the separate asynchronous GCSV writer's unique nonempty completion, errors
and recording-folder identity. Lost final gyro evidence revokes success before
transfer. Exact storage-alias validation rejects unrelated/nested/other-user
roots even when the recording suffix matches. All63 host cases pass.
This does not establish new APV runtime,
sustained30fps, precision, physical AV sync/sample-zero or combined128MiB
acceptance; those application gates remain open.

The first fresh27265 RGB10 APV control142 retires67 encoded frames, FLAC and
gyro with zero failed drops but30 queue-full drops. The real output is named
`GYROFLOW.gcsv.csv`, whereas the owned writer reports`GYROFLOW.gcsv`; the
canonical operator correctly rejects the four-file contract and leaves its
original receipt incomplete. All four device originals remain untouched.
Source tracing finds SAF receives`text/csv` for the unregistered`.gcsv`
suffix, causing the provider to append`.csv`. Existing output-boundary red144
reproduces that exact mismatch; the tiny MIME correction is in full
regression/package147, not yet installed or runtime-accepted.
The internal APV configuration helper preserves/verifies a fresh settings
copy, checks idle camera/audio/no open media fds, stops only the idle app and
atomically changes only container/P210 keys with compare-and-swap/readback.
Six host cases cover preservation and restoration without losing newer
unrelated settings.143 restores the two keys and all normal rear settings;
Home camera/audio idle is verified before full failed-output preservation.

**Earlier installed build:**27266/0.97,
SHA256`10015729a654c19f9ebb9b5b06fdae25f00e6cc1b9c769bcc9fce2176671fcf8`.
Full147 regression/package passes120 classes/1093 cases,0 failures/errors,
16 skips. Delivery149 installs in place from27265, independently verifying
all782 records, original signer/UID/grants and all15 native equalities.
The782-record snapshot is`device-data-20261113-apv-rgb10-27265-preinstall`,
with the exact preserved-root alias ending`apv-rgb10-27265-preinstall-root`.
All778 previous paths/media remain; the four original failed-control files,
including the wrongly suffixed gyro, are retained unchanged.
Independent150 decode verifies all67 original APV frames at20.578fps,
continuous FLAC159360 samples/channel and1365 gyro samples; the original
filename/rate failures are not rewritten as passes.

The delivered MIME fix now passes actual RGB10/P210 normal Stop controls152/
153 with exact four-file names and independent unrotated10-bit4:2:2 SDR
video/FLAC/gyro/clock audits157/158. RGB10 fully decodes70 frames at21.740500fps,
26 encoded gaps and27 queue-full drops: it still fails the unchanged30fps
qualification. P210 fully decodes102 frames at29.931937fps with no encoded
gaps or queue-full drops. Both have zero failed drops.
Sustained P210159/163 now fully decodes1800 frames over60.302656seconds at
29.832849fps with six encoded gaps/six queue-full drops and zero failed drops.
All484 FLAC blocks/2901120 samples per channel are continuous and nonzero;
24349 gyro samples are finite/strictly increasing, and clock video/PCM counts
match. Container packets and decoded-frame PTS agree exactly at1/90000.
This closes bounded one-minute P210 format/average-rate and sidecar integrity,
not universal APV or drop-free acceptance.

The initial source-to-container one-tick auditor assertion fails even in
short controls: maximum absolute differences are31/113.222microseconds for
RGB10/P210. Those originals remain retained; the completed audits report
the failed precision gate separately rather than weakening it into a pass.
The sustained final log retains only757 source records (frames1044–1800)
because the device log ring wrapped; retained timestamps differ by up to
292microseconds. It is not complete all-frame source timing evidence.
Physical AV sync/sample-zero, effective GPU/optical precision and combined
128MiB allocation remain unqualified. APV remains internal/default-off P210.
161 restores only APV test keys, then all rear normal1080p30 HEVC/SDR8/main1x;
Home camera/audio idle passes before the final12-output preservation164.
Full preservation and independent device readback now verify794 records in
`device-data-20261113-apv-27266-postqa`, with its exact preserved-root alias
ending`apv-27266-postqa-root`. All782 preceding paths/media remain unchanged
and all12 new APV object hashes match their receipts. Only the application
log/profile marker changed. Installed/local APK equality passes before removal
of the exact consumed27266 host APK. The canonical installed app and all data
remain. This supersedes782 as the current completed data census.

Host-only follow-up174 now passes64 cases. RAW/APV capture polls bounded owned
writer progress during the requested interval and separately retains unique
frame/timing lines in hashed`progress-logcat.txt`; this is derived host evidence,
not a fifth recording sidecar. Final retirement/gyro checks still consume only
fresh final logs, and lost-final-evidence regressions still fail closed.
Red172 reproduced loss for both native RAW/APV; actual sustained requalification
185/187 now passes with all1805 source frame records retained.
It does not retroactively restore the missing1043 source records in159.

Offline169 compares the70/102 actual short-control PTS sequences against the
public Android MPEG4Writer timestamp-coalescing algorithm. That reference model
matches every one of172 container timestamps exactly; plain90kHz rounding does
not. The reference intentionally coalesces duration differences below100us,
so changing only the track timescale is not an established fix. This strongly
localizes the discrepancy but is not authenticated source for the installed
OEM muxer, a precision repair, or physical synchronization acceptance.
The source-to-container one-tick gate remains failed.

Normal-Fn endpoint166 now completes all24 actual4K60 recordings: all four
rear lenses, Main10 SDR/HLG/PQ,50/200Mbit/s requests. All12285 video frames
and stereo audio fully decode; exact requested bitrate diagnostics match.
There are18 strict format/rate passes and six rate failures, with564 encoded
timing gaps. Main HLG/PQ delivers42.105–47.898fps and237.320–244.875Mbit/s
across the endpoints; changing requested bitrate does not establish a repair.
Ultra-wide SDR50M58.744917fps and3xPQ200M58.783141fps just fail the unchanged
2% rate tolerance. Both are failures, not rounded into passes.
All24 original captures/results are retained in coverage183; bitrate output
conformance, optical HDR and no-drop acceptance remain open.

All rear normal1080p30 HEVC/SDR8/main1x and bounded Home camera/audio idle are
restored. Full181 preservation/readback verifies818 records in
`device-data-20261113-color-bitrates-27266-postqa`, with exact preserved-root
alias ending`color-bitrates-27266-postqa-root`. All794 prior paths/media remain;
all24 new MP4 hashes match. Only per-lens preferences, profile marker and log
changed. This supersedes794 as the completed data census.
Fresh sustained P210185/187 now fully decodes1805 frames over60.302644seconds
at29.915769fps, with one encoded gap,484 continuous FLAC blocks/2901120 samples
per channel and24347 gyro samples; clock counts match. All1805 source frame
records are retained in hash-bound progress evidence. Final terminal and gyro
checks remain fresh-only. This qualifies the host telemetry correction, not a
causal throughput improvement or no-drop APV.
The source-to-container one-tick precision gate still fails:333.556microseconds
maximum. Independent193 now reproduces every one of1977 PTS values across
both short controls and the sustained capture using the public muxer model.
Exact OEM source authentication, precision repair and physical sync remain open.

Internal APV keys and all normal settings/Home camera/audio idle are restored.
Full186 preservation/readback verifies822 records in
`device-data-20261113-apv-telemetry-27266-postqa`, with its exact preserved-root
alias ending`apv-telemetry-27266-postqa-root`. All818 preceding paths/media and
the four new APV hashes pass. This supersedes818 as the completed census.
Red188 also exposes MP4 lacking RAW's transfer/preservation space reservation;
the shared pre-copy guard now covers all containers, with64 host cases passing
in189. Insufficient headroom preserves the device original/incomplete receipt.
Nine non-main4K60 SDR10/HLG/PQ one-minute50Mbit/s cases were explicitly
enumerated in190. Host `ENOSPC` interrupted the run after three SDR recordings;
the original batch and third analysis/matrix JSON were truncated. Original
media and transfer/retirement receipts survived. The UI operator was recovered
from its complete historical snapshot plus successful later patches, matching
453 lines of the latest authoritative snapshots before subsequent changes.
Recovery191 restored every rear lens to normal1080p30 HEVC/SDR8 and verified
Home camera/audio idle. Independent re-decode193 of the retained9.8x recording
passes; it was not re-recorded or inferred from a missing report.
Coverage195 reconciles all nine cells: three sustained SDR passes, six still
unattempted at the interruption. The three clips fully decode11786 frames and
continuous stereo audio at58.966973/59.457380/59.920107fps, with encoded spans
66.036967/66.097767/66.071311seconds and owned sensor spans exceeding66seconds.
Encoded gaps are0/7/0; actual50Mbit/s requests yield50.075878/62.476693/49.984046.
These are bounded format/average-rate/endurance passes, not bitrate-conformance,
native precision or no-drop acceptance. Original short endpoint failures remain.
Full192 preservation and independent live-device readback now verify825 records
in`device-data-20261113-endurance190-recovery-27266`, with exact preserved-root
alias ending`endurance190-recovery-27266-root`. All822 preceding paths/media
and all three new clip hashes pass. This supersedes822 as the completed census.
Only two exact old cached installer archives were removed; no media/user data
was deleted. Subsequent host free space recovered above the recording floor.
The source of the larger transient space change is not established.

Maintained video-tool JSON receipts now use a shared atomic writer: a complete,
flushed/fsynced sibling temporary file is replaced into place only after success.
Disk-full write/fsync/replace regressions preserve earlier receipts or leave no
new receipt, rather than publishing empty/truncated JSON. All65 host cases194
pass. The session operators share this writer and retain capture receipts before
expensive host decoding. A completed single-case sustained recording now retires
preview to Home, verifies camera/audio idle and only then performs host decoding;
it never retires an active writer to save decode-time preview power.
All six remaining non-main HLG/PQ50Mbit/s one-minute cases now pass196:
full audio/video decode, strict rate/format and encoded/owned-sensor spans
of at least60seconds. Preview retires with camera/audio idle before host decode.
Combined coverage199 reconciles all nine non-main SDR10/HLG/PQ endurance cells:
35333 frames at58.966973–59.920107fps, continuous stereo audio and21 encoded
gaps, all on3x. Actual50Mbit/s requests yield49.984046–62.743342Mbit/s.
These bounded passes do not erase main HDR endpoint failures or establish
bitrate conformance, effective/native precision or drop-free output.
Full198 preservation and independent live-device readback verify831 records in
`device-data-20261113-hdr-endurance-27266-postqa`, with exact preserved-root alias
ending`hdr-endurance-27266-postqa-root`. All825 previous paths/media remain,
all six new clip hashes match and Home camera/audio idle passes.
This supersedes825 as the completed census. Four explicit rear8K60 SDR8 Lab
trials200 now fully decode2141 frames and continuous stereo audio. Main,
ultra-wide and9.8x pass strict requested-rate checks at59.779372/58.967512/
59.903798fps with no encoded gaps.3x delivers58.632284fps with eight encoded
gaps and fails the unchanged2% tolerance. All four outputs remain retained.
Source admission now includes only those three passing8K60 SDR8/direct-lens
routes;3x, untested colors and higher rates are not promoted.
Full203 regression/package passes120 classes/1094 cases,0 failures/errors
and16 skips;65 maintained host cases206 pass. Full205 preservation/readback
verifies835 records, all831 previous paths/media and four exact new clip hashes.
**Previous8K60 delivery build:**27267/0.97,
SHA256`055012b46a3ddebaf19907ed1bd5f832829987feeada6c45e23352e971300b63`.
In-place delivery207 retains original signer/UID10194/grants and15 native
equalities; the835-record snapshot is independently reverified after delivery.
Actual ordinary-Fn recording/decode209/211 passes all three newly admitted
routes: main540 frames/59.779515fps, ultra-wide532/58.967531 and9.8x538/
59.903767, continuous stereo audio and no encoded gaps. Actual bitrates are
49.944058/49.886131/49.550238Mbit/s against50M requested.
Normal settings and Home camera/audio idle are restored.
Final210 preservation/readback independently verifies838 records in
`device-data-20261113-eightk60-27267-postqa`, with exact preserved-root alias
ending`eightk60-27267-postqa-root`. All835 previous paths/media remain and
three new clip hashes match. Fresh installed/local signer/SHA equality passes
before exact consumed-APK removal212; no binary backup is retained.
This closes only the scoped short8K60 SDR8 Fn promotion, not sustained,
native-input, optical/color accuracy or the failed3x rate gate.
All twelve explicit four-rear8K30 Main10 SDR/HLG/PQ Lab cells213 are attempted.
All four Main10 SDR clips fully decode1077 frames/audio at29.943638/29.564169/
29.885421/29.951565fps and pass strict format/average-rate checks.
All eight HLG/PQ attempts instead fail Camera2 stream configuration with
`Function not implemented (-38)`, zero active frames and empty retained MP4s.
These are real configuration failures, not recording/decode passes.
Full214 preservation/readback verifies850 records, every838 previous path/media
and all twelve new files. Independent216 reconciliation additionally matches
every failed/successful capture receipt hash, including the eight empty files;
the original failed matrix receipts did not embed those child receipts.
The maintained UI operator now embeds a child capture receipt before reporting
failure; five related/new switch tests and five existing viewport tests pass215.
The recorder-only alternative217 failed before any capture: its setting title
was visible only as a clipped bottom row, so its switch was offscreen.
Subsequent cases and normal-settings restoration then encountered Settings
instead of the camera. Home camera/audio retirement succeeded. These are host
operator failures, not actual recorder-only camera trials or hardware failures.
The original217 receipts remain unchanged. The operator now scrolls until the
exact owned switch is visible and verifies checked readback, with bounded Back
navigation only from owned settings. Actual all-rear normal-settings restoration
220 passes, with unchanged MP4 inventory and Home camera/audio idle. Fourteen
session UI regressions pass. Initial219 correctly refused the system UI while
the screen was dozing; subsequent bounded wake-up did not bypass a lock.

Fresh221/232 recorder-only8K30 HLG/PQ passes all eight rear cells. Complete
decode verifies2157 video frames, continuous stereo audio,29.564–30.000fps
and one encoded gap. Exact routed HDR input and
`record_only_hdr=true;preview_during_record=false` are retained in every log.
Encoded output is7680x4320 Main10 BT.2020 HLG/PQ; this is not native-input,
effective precision, optical color, sustained or drop-free qualification.
The50Mbit/s requests produce49.725–56.967Mbit/s. Original shared-preview
ENOSYS failures remain unchanged. Full224 preservation/readback verifies858
records, all850 preceding paths/media and eight exact new clip hashes.
Normal settings and Home camera/audio idle were restored before delivery.

**Previous delivered build:**27268/0.97,
SHA256`d957e234bc20b6ef99d20e8ab27b6676c1f59a449893580c01cfad020e4fbfd5`.
Scoped Fn admission adds all-rear8K30 Main10 SDR plus HLG/PQ only after explicit
recorder-only opt-in. The opt-in is preserved and its preview-freeze warning is
displayed, not silently enabled. Red222/225 and green223/226 are retained;
the full227 suite passes120 classes/1096 cases,0 failures/errors and16 skips.
All65 maintained host cases and14 session UI cases pass. Inspection228 verifies
ZIP CRC, original signer,15 native equalities and notices. In-place delivery230
retains UID10194/grants and independently reverifies all858 records before/after.
Baseline231 explicitly derives from224 plus230; it is not a new capture snapshot.
Actual ordinary-Fn HDR233/235 now passes all eight routes:2156 fully decoded
video frames/continuous stereo audio at29.564–29.944fps, zero encoded gaps,
and exact recorder-only HDR request proof. Output bitrates are49.146–54.946
Mbit/s against50M requested; this is not blanket bitrate conformance.
Full234 preservation/readback verifies866 records, all858 prior paths/media
and eight exact new hashes. Normal settings/Home idle are restored.
Fresh installed signer/SHA equality precedes exact consumed-APK removal236.
No binary backup is retained. The bounded237–242 continuation has finished
all12 captures, normal-settings restoration and Home camera/audio retirement.
Four SDR10 normal-Fn checks237/245 pass1077 frames at29.564–29.952fps, with
continuous audio and zero encoded gaps;238 independently preserves870 records.
All four8K50 Main10 SDR trials239 now pass1839 frames at49.200–49.962fps,
with continuous audio and zero encoded gaps. Original ultra-wide/9.8x reports
expired during host FFmpeg decoding at150seconds; fresh host-only247-50
reanalysis recovered their original, hash-matched recordings using600seconds
per tool and the unchanged strict2% FPS tolerance. These were not camera
failures, and originals remain untouched. All four60fps originals also pass
247-60 reanalysis:2140 frames,58.854–59.904fps, seven encoded gaps and continuous
audio. These are bounded rate/format passes, not drop-free/endurance evidence.
Full240/242 preservation/readback verifies874/878 records respectively,
every preceding path/media and all new capture hashes. The session operators
now reserve larger bounded8K decode deadlines and retain them in case receipts.
**Earlier promotion build:**27269/0.97,
SHA256`c5eaf5e5b39ce7ab7de1bdbcc238e2e342e4cf063251547e0e3624f6ca9087ae`.
It admits all-rear8K50/60 Main10 SDR and packages the scoped off-state HDR
guide. Red249 reproduces disabled measured50fps; full250 passes120 classes/
1097 Java cases,0 failures/errors and16 skips. All65 maintained host and20
session UI/roster cases pass251. Package inspection verifies original signer,
15 unchanged packaged/stripped native equalities, notices and CRC.
Delivery253 independently verified all878 original records before installing
in place; signer/SHA/UID/grants checks passed. Its post-install data check then
found one previously trashed JPEG absent, with every other record unchanged.
Do not call that original878-record equality or attribute the removal to an
unproven actor.254 independently verifies its original3271335-byte content
in the historical preservation, and all877 current records in
`device-data-20261113-main10-27269-install-reconciled`, with the exact`-root`
preserved alias. No gallery restoration/deletion or data reset occurred.
The failed check and original manifest remain unchanged.
Ordinary-Fn50/60 validation255–259 is complete: all eight actual rear8K50/60
Main10 SDR recordings pass full video/audio decode and strict rate checks,
with3932 frames and three encoded gaps. Full256/258 preservation verifies
881/885 records, every preceding path/media and exact new clip hashes.
Independent259 reconciles those hashes and installed equality before removing
the consumed27269 APK. This is scoped normal-control acceptance, not
drop-free/endurance or native-input qualification.

**Current installed build:**27271/0.97,
SHA256`cc7c660814c6d6371aacd91a731558884cf96b634261056fb2ea330443a6c423`.
The three-line Fn detail had clipped the guide appended after generic text;
27271 prepends the concise HDR enablement guide and active preview-freeze
warning. Actual263 screenshots were visually inspected: both are readable
first, not just present in accessibility. Full261 packaging passes120 classes/
1097 Java cases,0 failures/errors and16 skips; the original260 test-worker
OOM is retained. Bounded sequential worker recycling fixes that host resource
failure without reducing heap limits or assertions. All65 maintained host
cases and21 session UI/roster cases pass.
Installation retains the original signer, UID10194, all grants,15 native
equalities and all885 current records independently verified before/after.
Final264 preservation/readback verifies885 records in
`device-data-20261113-hdr-caption-27271-postqa`, with its exact`-root` alias,
every preceding path/media, no new capture objects and normal all-rear1080p30
HEVC/SDR8/main1x settings/Home camera/audio idle. Fresh installed equality
precedes consumed27271 APK removal. Keep the explicit historical missing-trash
exception254; this is not retroactive878-record equality.

All24 explicit rear SDR8 trials266–277 are now attempted:720p/1080p/4K times
240/exact560fps times four lenses. None qualifies; all record capture failure.
Transient ordinary owned sensor results are far below the requested rates
before failure; all four4K560 attempts have no owned active result at all.
Both requests used the actual editable Lab field with exact readback, not
a500fps substitution or ordinary-Fn promotion. Six stages independently
preserve/readback-verify every preceding path/media, ending at909 current
records in`device-data-20261113-forced-3840x2160-560-sdr8-27271-postqa` and its
exact`-root` alias. Normal settings and Home camera/audio idle are restored.
Final aggregate reporting originally failed parsing`requested_fps=UNOBSERVED`;
that host failure remains retained. Corrected278 reuses the actual audit logic
and reconciles all24 outcomes without recapture or changing original reports.
Missing owned callbacks stay explicitly unavailable, never a successful rate.

The bounded279–290 chain now owns the handset for the72 remaining rear25/50fps
Main10 SDR/HLG/PQ cells at720p/1080p/4K, starting from277 and preserving between
twelve-cell stages. Broader matrix/endurance, shared-preview HDR failures,
genuine high-rate capture/slowed playback and APV acceptance remain unfinished;
front-camera work stays excluded.

Retained media metrics independently identify the failed mainPQ trial's
actual`c2.qti.hevc.encoder`:100Mbit/s VBR,60fps operating rate, Main10/profile2.
Its392 encoded packets and270573690 payload bytes match the saved HEVC
packet inventory exactly. Correct requested bitrate therefore reached the
codec, not merely the recorder setter; this does not establish a rate-control
root cause or fix. The historical scoped codec log is empty, the generic
`media.codec` service is absent, and the exposed hardware C2 store rejects its
dump with`FAILED_TRANSACTION`. No system logging properties or vendor settings
were changed. Evidence:`camera-basics-27261-hdr-metrics69.txt`.

Previous27258/0.97 has
SHA256`620cdadd06e1a27cb3bcd1c69d70548a25a9a67fd4c3dea1a05e05b10b761188`.
Complete ZIP CRC,15 packaged/stripped native equalities, notices and signer
were checked. In-place installation retained UID10194, the original signer,
all runtime and install-time permission states and all681 pre/post-install
preserved data records. Full regression38 passes120 classes/1083 Java cases,
0 failures/errors and16 skips; canonical build39 packages the bitrate correction.
The fresh delivery receipt is `camera-basics-install-27258.json`.
Earlier build31 selected467 Java cases:0 failures/errors,
16 skipped, and packaged the combined correction. Build29 previously selected461
cases and delivered27256; build28 selected457
cases and delivered27255; build25 selected425 cases and delivered27254.
Earlier build20 passed65
ownership/admission cases; regression21 selected413 cases. The maintained
video host-tool suite freshly passed all33 cases on the27256 source.
This is selected regression coverage, not a fresh full-suite claim.
Subsequent full regression32 actually passes120 classes/1078 Java cases,
0 failures/errors and16 skips in114.769 seconds under the same4GiB/2-CPU
bound. It does not rebuild or redeploy another APK.

Build27255 removed recovery-counter resets from `onOpened` and
`onPreviewConfigured`: an opening/configuration without a usable frame must
not replenish a failing HAL's recovery budget. Only a positive timestamp from
the current resumed preview session/request/device/open token resets it, with
CAS preserving concurrent increments. Red26 reproduced three actual boundary
assertions; green27 and builds28/29 cover opened/configured/no-frame, current
positive-frame and stale/foreign/background ownership. Pause/resume resets
are unchanged. This does not claim front recovery or an injected phone fault.
Actual27255 ordinary controls fully decode543 main1080p30 frames at30.010003fps
with no encoded gaps and1070 3x1080p60 frames at59.286126fps with five encoded
gaps; both have continuous stereo48kHz audio.

The user explicitly requires keeping usable modes despite frame loss.
Build27255 adds a post-successful-stop advisory when reliable ordinary Camera2
results over at least one second show a cadence deficit of10% or more.
It never changes admission, stops an ongoing recording, deletes output or
claims exact encoded-drop counts; reconstructed CHS callbacks are excluded.
Host tests cover the inclusive threshold, small losses, unreliable evidence,
owned finalization and output scan/retention. A real positive warning toast
has not been independently observed.

Actual main4K60 HLG testing exposed a second warning boundary: capture results
can arrive for frames whose recorder buffers are lost. Red30 reproduces the
missing notification through the actual owned buffer-loss callback and normal
successful finalization. Build27257 uses the union's frame-number span for a
conservative recorder-loss fraction, without subtracting lost buffers from
completed results or treating them as decoded-frame counts. Exact recorder
target/session/request/epoch and active-phase ownership are retained;
invalid, repeated or out-of-order buffer-loss frame numbers cannot invent this
additional warning. Five boundary cases and the integrated callback/stop/output
case pass in build31. Reconstructed CHS evidence remains excluded.
The actual27257 ordinary main1080p30 control fully decodes363 frames at
29.932143fps with no encoded gaps and continuous audio.

Build27256 appends100fps at stable index9 and adds named regular-session
Lab trials for4K60/100/120 SDR8 at100Mbit/s. Exact recorder/capture-rate,
dimensions, bitrate and owned AE values are covered; unadvertised ordinary
routes remain disabled rather than being silently promoted.
The first actual main4K60 regular-session trial fully decodes722 frames at
60.040027fps, no encoded timing gaps, one sensor-ledger gap and continuous
stereo48kHz audio. Its measured126.361721Mbit/s is above the100Mbit/s request;
bitrate conformance is not established. Distinct main4K100 and4K120 regular
trials retain724/725 fully decoded frames respectively, both60.040027fps and
continuous audio. Both strict requested-rate checks remain failed, not
100/120fps acceptance; these are distinct from the earlier failed4K120 CHS
startup route. All outputs are retained and no mode was disabled.
Evidence is in `camera-basics-27256-4k60-trial-02`,
`camera-basics-27256-4k100-trial-01` and
`camera-basics-27256-4k120-trial-01` under the session artifacts directory.
The first4K60 operator attempt failed before capture on a Settings-screen
precondition; it is not a camera-mode failure and its original is retained.
All12 rear SDR8 high-rate targets and all12 rear4K60 Main10 SDR/HLG/PQ
targets have now been recorded and fully decoded. The following measured
rates are short-trial results on27256, not exact/no-drop/endurance or optical
HDR acceptance. All eight60fps SDR8/Main10 SDR cells and all six non-main
HLG/PQ cells pass the unchanged2% average-rate tolerance.

| Lens | 4K60 SDR8 | 4K60 Main10 SDR | 4K60 HLG | 4K60 PQ | 4K100 SDR8 | 4K120 SDR8 |
|---|---:|---:|---:|---:|---:|---:|
|0.6x|58.967|58.967|58.967|58.967|60.005|60.005|
|1x|60.040|60.042|44.307|43.886|60.040|60.040|
|3x|59.230|59.355|59.354|59.355|59.946|59.613|
|9.8x|59.920|59.905|59.905|59.906|30.063|30.063|

The3x60fps SDR8 clip has four encoded timing gaps; its Main10 SDR/HLG/PQ
clips each have two. Other non-main60fps color clips have none. Main HLG/PQ
have133/154 encoded gaps, recorder-buffer losses and strict average-rate
failures, despite genuine Main10/BT2020 HLG/PQ signalling and continuous audio.
All100/120 requests retain their original strict failures. Hundreds of gaps
against those requested periods primarily describe lower delivery, not exact
counts of physically lost sensor frames. No mode or output was disabled.
Fresh hash/binding audits are retained in
`camera-basics-27256-4k-high-rate-coverage.json` and
`camera-basics-27256-4k60-color-bitrate-coverage.json`.
The original main Main10 SDR matrix remains incomplete after a subsequent
pre-capture dialog lookup failure; the distinct three-lens continuation
completes those cells without promoting the failed operator.

Main SDR8 requested50/200Mbit/s actually delivers50.461928/184.520985Mbit/s
at59.777255/59.777232fps with no encoded gaps; fresh media/hash bindings are
retained in `camera-basics-27256-4k60-sdr-bitrate-coverage.json`.
By contrast, main HLG requested
50/100/200Mbit/s delivers231.939592/232.958216/237.081417Mbit/s at
44.431288/44.306730/41.190315fps. Reducing the request did not cure that
27256 deficit. A distinct cooler post-install27257 HLG50M control delivers
697 frames/57.581997fps/16 encoded gaps at177.088877Mbit/s, with ten active
recorder-buffer losses and valid loss-frame identities. Its strict rate check
still fails; conditions differ and the warning-only source change is not a
performance repair. No positive warning toast was observed in its after-stop
UI, nor expected from these below10% callback losses. Optical HDR, input
precision, bitrate conformance and all-lens/color sustained4K60 remain unqualified.

**Bitrate boundary follow-up:** fresh SHA-bound packet-byte sums divided by
actual presentation spans independently confirm the four main HLG/PQ and two
SDR8 results above, rather than relying solely on `bit_rate` metadata.
For example, the50Mbit/s HLG request contains344850041 video payload bytes
over11.894478 seconds:231.939592Mbit/s,4.639 times the request.
The50Mbit/s SDR8 control measures50.461929Mbit/s by the same calculation.
Evidence is in `camera-basics-bitrate-packet-audit.json`; original media,
analyses and strict rate failures remain unchanged.
Two added actual-recorder-boundary regressions cover all twelve combinations
of4K60 SDR8/SDR10/HLG/PQ and50/100/200Mbit/s, plus explicit bitrate rejection
without retrying another bitrate/color. Regression35 passes39 cases across
the recorder/Lab/encoder-admission suites,0 failures/errors/skips; original XML
and summary are retained in `camera-basics-bitrate-regression-35-results`.
This verifies exact app-side requests, not a throughput repair or proof of
how the proprietary encoder consumes them. No production encoder change,
new APK delivery or new device recording resulted.
The maintained matrix operator's ordinary bitrate branch also used the wrong
Fn label, `Bitrate` instead of the canonical `Bit rate`. It now matches the
resource and retained real Fn tile. Offline execution of its actual chooser
covers enabled, disabled and already-selected options; dialog options remain
synthetic, so this is not live bitrate-UI or recording acceptance. Evidence is
`camera-basics-normal-bitrate-operator-proof.json`. No admission or capture
safety gate was relaxed.

**Post-charge endurance and ordinary bitrate correction (2026-11-12):**
the user restored charging and accepted the USB debugging prompt. Fresh
exact-serial checks established71%/charging and the unchanged installed27257;
no phone root, debugging key, charging or security policy was changed.
A single host-only ADB restart followed a verified empty/idle transport census
and a historical native USB listener failure. The former battery/authorization
blocks below are historical, not current prerequisites.

All rear4K60 SDR8 routes now pass full video/audio decode and the unchanged2%
average-rate tolerance with at least60-second encoded and owned sensor spans.
Main HLG/PQ also pass distinct sustained recordings. These are27257 results,
not reruns on27258, exact60fps, no-drop, optical HDR or physical-freshness proof.

| Lens/color | Seconds | Frames | Measured fps | Encoded gaps | Sensor gaps | Buffer losses | Actual Mbit/s |
|---|---:|---:|---:|---:|---:|---:|---:|
|0.6x SDR8|66.054|3895|58.967270|0|1|0|100.051288|
|1x SDR8|67.115|3999|59.584133|10|11|0|100.003291|
|3x SDR8|66.027|3920|59.369732|10|11|0|125.011810|
|9.8x SDR8|66.105|3960|59.904895|0|1|0|100.521291|
|1x HLG10|66.155|3954|59.767934|11|6|10|141.873244|
|1x HDR10/PQ|66.121|3939|59.571302|24|18|11|142.049806|

All request100Mbit/s, retain continuous stereo48kHz audio and have no active
capture failures. Hash/ownership/color/decode audits are
`camera-basics-27257-allrear4k60-sustained-coverage.json` and
`camera-basics-27257-main4k60-{hlg,pq}-sustained-coverage.json`.
Earlier main44fps and57.582fps HDR failures remain unchanged; conditions differ
and no throughput fix or causality is claimed. Genuine100/120fps delivery,
remaining lens/color endurance and bitrate conformance remain open.

Actual ordinary Fn bitrate tests exposed an app-side defect independent of
encoder overshoot: non-exact24/30/60fps requests silently used a30–130Mbit/s
clamp, so the selected15Mbit/s HEVC control produced30.924975Mbit/s.
Build27258 removes those hidden clamps and profile fallback. Positive requests
use checked Mbps conversion; invalid/overflow values or an ordinary bitrate
outside the advertised encoder range now fail explicitly instead of changing
the selection. Lab/exact-mode policies, audio and session ownership are unchanged.
Red36 reproduced three actual-recorder failures. Green37's two existing
fixture failures used an invalid zero bitrate; the common fixture now supplies
the realistic30Mbit/s default. Original failures are retained. The complete
regression38 passes1083 cases; build39 and in-place delivery are verified above.

|27258 main1080p30 request|Frames|Measured fps|Actual Mbit/s|Encoded gaps|
|---|---:|---:|---:|---:|
|HEVC SDR8 /15M|274|30.010003|15.198363|0|
|HEVC SDR8 /30M|274|30.010003|30.965404|0|
|HEVC HLG /15M|273|30.010003|19.325845|0|
|AVC SDR8 /15M|274|30.010003|17.735129|0|

All four exact request diagnostics, original media SHA bindings, owned ordinary
cadence, expected codec/color and complete continuous audio/video decode pass
in `camera-basics-27258-normal-bitrate-correction-coverage.json`.
The original27257 fifteen-megabit result is not promoted or overwritten.
VBR output still differs from its request, especially HLG; this is a corrected
app request, not blanket encoder bitrate conformance. The ordinary200Mbit/s
choice remains visibly unavailable, with no recording or fallback.
A fresh27258 main4K60 SDR8/100M Lab recording also passes strict rate/decode;
541 frames at59.929195fps/127.625886Mbit/s, one encoded gap and two sensor
gaps. It is a short regression control, not another sustained qualification.

The preinstall complete snapshot contains681 records in
`/home/blin/PhotonCamera-user-data/device-data-20261112-basics-27257-prebitratefix/manifest.json`;
all match independent device readback before and after installation.
Its exact `prebitratefix-root` dedup alias is verified. The count stayed681
after a new15M MP4 because the app automatically rotated its old
`DCIM/PhotonCamera/PhotonLog/log-2026-11-02.txt`. That log's earlier preserved
object remains accessible; no original media or preserved objects were removed.

After all five27258 controls, actual UI restoration returned every rear lens
to normal1080p30 HEVC/SDR8 and native main1x. Home/camera/audio idle are
independently verified. The final complete snapshot/readback is
`/home/blin/PhotonCamera-user-data/device-data-20261112-basics-27258-postqa/manifest.json`:
686 records,679 reused,240410812 new bytes, with an exact verified
`device-data-20261112-basics-27258-postqa-root` dedup alias.
Comparison to preinstall shows exactly five new MP4 paths and no removed paths.
The earlier app-rotated log's preserved hash was also freshly verified.
Final restoration/audits are `camera-basics-27258-final-restore/matrix.json`,
`camera-basics-27258-final-idle-{camera,audio}.txt` and
`camera-basics-27258-data-reconciliation.json`.
Final installed/local SHA and original-signer equality were freshly rechecked,
then the exact consumed27258 APK output was removed without a binary backup.
The installed app remains27258. Final idle battery is70%/charging at33.1 degrees C.
The broader basics task remains unfinished: remaining color/bitrate and real
RAW endurance, front/genuine HFR and physical AF/face/PDAF qualification are open.

**Earlier sustained extension/retirement (2026-11-12):** main4K60 SDR8 had
now completed a67.115144-second real recording with3999 fully decoded frames
at59.584133fps,100.003291Mbit/s and continuous stereo48kHz audio. The unchanged
2% rate check passes; ten encoded gaps and eleven sensor-ledger gaps remain.
There are no active capture failures or recorder-buffer losses. The fresh
media/capture/analysis binding and at least60-second encoded/sensor spans are
audited in `camera-basics-27257-main4k60-sustained-coverage.json`.
No mode is disabled; this is one main SDR8 endurance case, not all-lens/color,
physical freshness or no-drop qualification.

The phone then fell to29%, status4/not charging despite USB power. No further
capture was attempted below30%. Settings-only restoration subsequently returned
all four rear lenses through actual UI to1080p30 HEVC/SDR8 and native main1x.
It exits before the capture path; the30% guard remains unchanged for actual
recordings. The exact MP4 inventory is unchanged before/after restoration.
Home retirement verifies no active camera clients or audio inputs.
Current complete data, including the restored settings, is independently
preserved/readback verified in
`/home/blin/PhotonCamera-user-data/device-data-20261112-basics-27257-final-restored/manifest.json`:
672 records,670 reused,231009 new bytes, with an exact verified
`device-data-20261112-basics-27257-final-restored-root` dedup alias.
Restoration evidence is in `camera-basics-27257-sustained-restore/matrix.json`
and `camera-basics-27257-final-restored-idle-{camera,audio}.txt`.
Charging requires a physical prerequisite; no charging/root-policy change was
attempted. A subsequent idle check reports28%/not charging even after putting
the phone to sleep/Dozing to reduce drain. The earlier sustained-selection
snapshot remains unchanged in
`/home/blin/PhotonCamera-user-data/device-data-20261112-basics-27257-sustained-main/manifest.json`:
672 records,667 reused,840280578 new bytes, with an exact verified
`device-data-20261112-basics-27257-sustained-main-root` dedup alias.

While capture was battery-gated, canonical native RAW roundtrip34 passed192
format/pixel roundtrips and264 Java-geometry replica cases, all nine packed
bit-width modes plus16-bit literals, and independent PCM/gyro/index/footer
checks. The host test now uses an anonymous fixture instead of clobbering a
shared fixed `/tmp` recording; it changes no shipped recorder logic. Initial
compile33 failed at the new string-to-C-string call and was corrected before
the successful run. Execution took82.903 seconds,1.1GiB peak. The exact
consumed246488-byte host executable was removed; no binary backup or new RAW
device-qualification claim is made.

Before that sustained extension, the post-QA data manifest was
`/home/blin/PhotonCamera-user-data/device-data-20261112-basics-27257-postqa/manifest.json`:
671 records,667 reused,341554673 new bytes, independently device-readback
verified. At that checkpoint all rear lenses were restored through actual UI to1080p30
HEVC/SDR8; native main1x is selected, recorder-only HDR remains off.
Home retirement verifies no active camera clients/audio inputs. The earlier
27256 post4K manifest preserves669 records with638 reused and5393884694 new
bytes; its first immediate Home check was too early and did not stop that
preservation command. Its own stable inventory bookends, subsequent fresh idle
check and independent complete readback passed; it is not a pre-idle-admission
claim. Both new manifests have exact verified `post4k-root`/`postqa-root`
aliases under the preservation root for deduplication. No data was removed.
The exact27257 deployed APK output was removed after a fresh installed/local
SHA and signer comparison; no binary backup was retained.
The first restore attempt could not leave the200Mbit/s Lab combination through
advertisement-gated Fn controls. The actual existing4K30/50M/SDR8 complete
preset then allowed normal restoration; no admission gate was weakened.

At the earlier checkpoint after the final39 color cells on27253, sustained controls and matched rear
diagnostic control on27254, all four
rear selections were again restored through the real UI to1080p30 HEVC/SDR8
and native main1x;
the recorder-only HDR switch remains off. Home retirement verified no active
camera clients or audio inputs. All638 then-current data/media records were
preserved and device-readback verified in
`/home/blin/PhotonCamera-user-data/device-data-20261111-basics-27254-drvcontrol/manifest.json`.
This manifest reuses633 verified prior records and adds61148101 bytes;
older manifests/objects remain unchanged. The new objects use root-filesystem
storage rather than consuming the limited code-volume headroom. Exact guarded
`device-data-20261111-basics-27253-postmatrix-root` and
the27254 `postqa-root`, `rearsustained-root` and `drvcontrol-root` aliases
under the existing preservation root make these stores discoverable by the unchanged helper's
`device-data-*/objects` search; no data was moved. The exact deployed27254
APK output was removed after fresh installed/local SHA equality; no binary
backup was retained.

The new camera-device failure path binds cleanup and notification to the exact
video attempt's device, open epoch and generation. Foreign/stale callbacks and
already-closing attempts cannot terminate or notify a newer recording.
Six new real-callback unit cases cover those boundaries. A real direct4K120
failure on27253 visibly displayed the failure toast, retained the partial MP4
and released audio; the idle shutter returned without a success claim.
The subsequent ordinary main1080p30 HEVC recording fully decoded484 frames
at30.01000fps with no encoded timing gaps and continuous stereo48kHz audio.
This validates failure reporting and ordinary behavior, not HFR recovery.

The delivered27254 additionally fixes optional `FLASH_STATE` null unboxing in
the actual preview callback by keeping both flash-state comparisons under the
null guard. Red23 reproduced the production NPE; earlier red22 failed in the
local Android-key test fixture and is not production evidence. Green24 exercises
120 missing-metadata callbacks, stale-state clearing, continued UI delivery and
all five present flash states. The phone control exercises integrated ordinary
recording, not a deliberately injected missing-metadata fault or front recovery.

The temporary27251 capture-rate-removal hypothesis was not a frame-gap fix.
Framework source review showed that equal capture/playback rates retain real
time while bypassing legacy profile clipping;27252 restores that original
policy for ordinary and experimental paths. Integrated recorder tests require
equal rates at24/30/60/120/240. New sustained HEVC recordings on27251
fully decode with continuous stereo48kHz audio: main1080p30 has1983 frames,
29.93238fps and no encoded timing gaps;3x720p60 has3926 frames,59.38179fps
and12 encoded doubled-period gaps/13 sensor-ledger gaps. AVC3x720p60 also
has8 encoded gaps/3928 frames/59.44230fps and9 sensor-ledger gaps: changing
codec did not cure it. The first new UI-runner attempt failed integer
argument parsing before invoking the recorder; its original report is retained,
separate from the completed second attempt.

| Actual route | Build/evidence | Result and limit |
|---|---|---|
| Main, ultra-wide,3x and9.8x ordinary PHOTO | 27246, four new JPEGs | Every image saved and fully decoded; not optical/focus/color qualification |
| Main1080p30 AVC; logical-main4K30 HEVC SDR | 27236/27238 | Full video/audio decode and requested-format/rate checks passed |
| Ultra-wide,3x and9.8x1080p30 HEVC SDR | 27242 | Full video/audio decode and requested-format/rate checks passed |
| Main1080p30 HEVC, original EIS/OIS on | 27246, one-minute request | 1983 decoded frames over66.1912s,29.94356fps; no encoded timing gaps; continuous decoded audio |
| Main1080p60 HEVC, original EIS/OIS on | 27247 | 721 decoded frames,59.77882fps; no encoded timing gaps; continuous decoded audio |
| Main720p24 HEVC, original EIS/OIS on | 27246 | 339 decoded frames,24.01281fps; no encoded timing gaps; continuous decoded audio |
| All four rear lenses, normal SDR HEVC | 27250, complete36-cell ordinary matrix | Every lens passed720p/1080p24/30/60 and4K24/30 full video/audio decode plus format/average-rate checks:32 captures/10235 decoded frames. Four4K60 cells correctly unavailable, not captured |
| Main1080p30 HEVC Main10 SDR, HLG10 and HDR10/PQ | 27245, explicit Lab routes | Each fully decoded with requested10-bit420/transfer/rate/audio checks; SDR10 camera input precision remains unknown |
| Main4K30 HEVC HLG10, EIS/OIS on | 27246, explicit Lab route | 480 decoded10-bit420 BT.2020/HLG frames,29.95094fps; no encoded timing gaps; continuous decoded audio |
| Main4K30 HEVC HDR10/PQ, EIS/OIS on | 27250, explicit Lab route | 541 decoded10-bit420 BT.2020/PQ frames over18.03s,30.00330fps; no encoded timing gaps; continuous decoded audio |
| All four rear lenses,1080p30/4K30 Main10 SDR, HLG10 and HDR10/PQ | 27250, complete24-cell color matrix | Every case passed full video/audio decode and requested dimensions/depth/chroma/transfer/average rate:6567 decoded frames,29.96535–30.02001fps, no encoded timing gaps; Lab routes, not optical HDR/input-precision acceptance |
| Main720p24/60,1080p24/60 and4K24, each Main10 SDR/HLG10/PQ | 27251,15 additional color boundaries | All requested format/average-rate/audio checks pass;5220 decoded frames,3 encoded gaps in1080p60 HLG/PQ |
| Ultra-wide,3x and9.8x720p60/1080p60, each Main10 SDR/HLG10/PQ | 27251,18 additional color boundaries | All requested format/average-rate/audio checks pass;9709 decoded frames,13 encoded gaps across all six3x cases; other lenses have no encoded gaps in these clips |
| Main720p30; other rear lenses720p24/30,1080p24 and4K24, each Main10 SDR/HLG10/PQ | 27253, final39 missing color cells | Every full video/audio decode and requested-format/average-rate check passes;9174 decoded frames/no encoded gaps/39 sensor-ledger gaps |
| Complete advertised rear24/30/60 Main10 SDR/HLG10/PQ set | 96 distinct cells across27250/27251/27253 | Exact expected set, every saved capture/report binding and media SHA rechecked;30670 decoded frames/16 encoded gaps across eight clips/112 sensor-ledger gaps. Not96 fresh runs on27253, not no-drop or optical HDR acceptance |
| Main4K24/30, ultra-wide1080p60 and9.8x720p24 ordinary HEVC | 27251, four boundary controls | Full video/audio decode and requested format/average-rate checks pass; no encoded timing gaps, but each sensor ledger has one doubled interval |
| Sustained3x1080p60 HLG, live preview | 27252, one-minute request | Full video/audio decode and requested format/average-rate checks pass;4218 frames/59.282305fps/20 encoded gaps; not no-drop |
| Sustained3x1080p60 HLG, experimental recorder-only | 27252, control03 with retained live initialization log | Full10-bit420 HLG video/audio decode, but57.476997fps/3798 frames/135 encoded gaps fails the unchanged60fps check; actual recorder-only route confirmed, not a cure or a proposed default |
| Sustained3x1080p60 HEVC SDR8, original ordinary route | 27254, one-minute request and owned live reader | 3931 decoded frames over66.14467s,59.415221fps,7 encoded timing gaps/8 sensor-ledger gaps; continuous stereo48kHz audio. Average-rate/format check passes, not exact60fps or no-drop |
| Sustained main4K30 HEVC SDR8 | 27254, one-minute request; distinct full saved-clip analysis02 | 1982 decoded frames,29.943765fps/no encoded gaps/one sensor-ledger gap; continuous stereo48kHz audio. Original matrix remains INCOMPLETE after its host wrapper timeout |
| Sustained ultra-wide1080p60 HEVC SDR8 | 27254, one-minute request | 3897 decoded frames,58.971024fps/no encoded gaps/one sensor-ledger gap; continuous stereo48kHz audio. Within unchanged2% average-rate tolerance, not exact60fps |
| Sustained9.8x1080p60 HEVC SDR8 | 27254, one-minute request | 3958 decoded frames,59.889816fps/two encoded gaps/three sensor-ledger gaps; continuous stereo48kHz audio, not no-drop |
| Four rear lenses: real pinch, rotated slider, native button and main zoom during1080p30 recording | 27250, actual Android instrumentation | Requested ratio/identity crop and current owned result verified;209 decoded frames,29.94347fps/no encoded timing gaps; not optical FOV qualification |
| Slow Photo pinch at native1x | 27250, actual Android instrumentation | Small real two-finger increments escape native detent, exact current request/result ratio verified; no saved-photo or optical claim |
| Main1080p240, direct/logical and stabilization isolation | 27238/27242/27245/27247 | Failed, partial output; latest exact240fps initialization still selects vendor16320x12256/10fps QUADCFA mode and reports capture failures |
| Logical-main4K120 | 27238 | Failed, partial output; not qualified |
| Direct main4K120, exact public CHS initialization | 27252 retained live HAL log;27253 failure-notification check | Exact120fps/session operationmode0x1 reaches CamX, but it selects16320x12256/10fps QUADCFA mode0 and fails IFE resource acquisition; camera error4/no active frames/retained partial, not qualified |
| Logical-main1080p240 after exact session-FPS initialization | 27250 | Camera error4/no sensor frames; automatic normal retirement retains54KB partial output, not qualified |
| Main720p120 AVC, lower-load public CHS route | 27250/27251 | No usable sensor frames/capture failure; latest attempt retains10959B partial output and camera error4; requested120 still selects16320x12256/10fps QUADCFA, not qualified |
| Ultra-wide1080p120 | 27242/27245/27247 | Output decodes but delivers15.00170fps, not120; latest strict analyzer exits2 with a rate mismatch |
| Front preview/record | 27242/27244/27245; existing-Aperture comparison after27246 | Black preview/no usable results; also reproduced in existing Aperture, with zero timestamps/incomplete requests and automatic camera-service/provider recovery |

The direct4K120 live observation removes the earlier ambiguity about testing
only the logical route. The app supplies the exact fixed120fps range and the
standard high-speed session; the failure occurs after HAL configuration.
Read-only OEM configuration contains120/240fps sensor modes, but that is not
proof that the current third-party public route can reach them. No vendor
property/configuration, package identity or guessed mode tag was changed.
Neither OPPO OEM camera package is installed on this image; Aperture is the
existing system camera, not a verified genuine OPPO-camera control. Its shared
front failure does not establish hardware damage. The retained November
Aperture APK's packaged path contains no usable Bokeh extension implementation;
that package inspection is not a verdict on Photon or the sensors.

The HLG4K file averaged156.81Mbit/s despite a verified50Mbit/s recorder request;
the new4K PQ file averaged199.56Mbit/s. Bitrate conformance is not claimed.
A request/recorder metric is not a measured
output rate. HLG/PQ signalling and decoded10-bit output do not establish optical
dynamic range or color accuracy.

The new32-capture ordinary matrix contains one decoded PTS gap above1.5
requested periods:3x720p60, after frame159,33.5667ms/2.014 nominal periods,
approximately one missing interval. That clip still decodes and meets the
average-rate tolerance; this is **not a no-drop pass**. Its owned sensor ledger
also has two approximately two-period intervals, so an encoder-only cause is
not established. The other31 clips have no such encoded gaps. All32 ordinary
camera ledgers contain at least one approximately two-period sensor interval.
No exact decoded duplicate frame pairs were found in10235 frames, but static
near-repeat imagery does not establish physical freshness.
Therefore **physical no-drop is unqualified**.
A distinct sustained3x720p60 check reproduced the issue:3925 decoded frames
over66.11s,59.35167fps,14 encoded two-period gaps and15 sensor-ledger gaps.
The same configuration with only EIS explicitly disabled still has3929
frames,59.42717fps,9 encoded gaps and10 sensor-ledger gaps. Both audio streams
are continuous and both clips fully decode; disabling EIS is not a cure.
OIS was not changed and original EIS was restored afterward.
The additional33 color cases contain14929 decoded frames and16 encoded gaps;
passing their average-rate checks is not no-drop acceptance. The18-case batch
is explicitly **not a cooled-control experiment**: its preparation helper
timed out before35 degrees C and a shell sequencing error continued the batch.
The actual per-case40 degrees C hard guard remained enforced. No thermal
causality or retrospectively successful cooling preparation is inferred.

Removing the HLG preview did not improve the sustained3x route. The confirmed
recorder-only control has136 sensor-ledger gaps as well as135 encoded gaps;
it is not evidence that preview rendering causes the losses. This was not a
thermally matched causal experiment. The actual Settings switch was returned
from checked=true to checked=false before restoring normal rear settings.
Control02 retired normally but its post-hoc log ring lost the initialization
marker; its original configuration-evidence failure is retained, not promoted
using control03's log. Its separate full decode also fails the60fps check
at57.371504fps; it is not a successful control. The first host decoder
invocation used a nonexistent filename and failed before decoding; its original
failure is retained separately from the actual-file decode. Control03 used a bounded, app-PID-specific live log
reader, stopped after retirement; the shared ADB server was untouched.

The27254 sustained extension adds9837 fully decoded frames across main4K30,
ultra-wide1080p60 and9.8x1080p60, with two encoded gaps/five sensor-ledger gaps.
The first matrix captured and retired main4K30, then its aggregate180-second
host decoder wrapper expired; that original remains INCOMPLETE. A distinct
host-only analysis of the same saved bytes completed in181.611s with unchanged
150-second per-tool limits, full video/audio decode and unchanged requested
format/rate checks. No replacement phone capture or original-report rewrite
was used. The maintained matrix helper now allows600 seconds for the aggregate
multi-stage decode and durably records an explicit aggregate timeout; this
does not relax decoder checks or extend the expired original attempt.
The remaining two real recordings passed in their separate bounded unit.
The matched DRV control adds272 frames independently of that sustained set.
All owned live readers were stopped and normal rear settings/Home restored.

The one-minute ordinary clip is not hours-long endurance; a mostly static scene
does not qualify fresh motion, physical AVsync, focus tracking or stabilization.
The advertised rear24/30/60 color set now has complete bounded coverage;
front/HFR/nonadvertised modes, optical zoom/FOV qualification and sustained
HDR remain open. The front
comparison implicates a shared camera-stack problem, not proof of a defective
sensor. Neither front single-preview routing nor OIS-off fixed it; the
unsuccessful front-specific source workaround was removed.
The retained27244 system trace also identifies front sensor mode1,
4096x3072/30.04fps, repeated zero last-applied sensor requests and MCTFE
unsignaled request1 fences followed by CHI recovery. Missing-QNN search-path
messages alone are not a root cause: the same log later opens that library
successfully. No speculative firmware/library replacement was performed.

ROM-source review narrows that front trace further: CSID2 reports
`Failed to update drv config, init config not done` on request1 before front
PHY4/sensor stream-start and the later MCTFE recovery. The open-source guard
requires an INIT-config DRV blob and per-CSID initialization; its caller logs
the failure and continues. This is a credible initialization/bookkeeping lead,
not established causality or authority to force `drv_init_done`/disable DRV;
the new working control below makes it unsuitable as a front-specific diagnosis.
The front route and dedicated PHY register table exist. A matched installed
module identity and causal INIT packet/per-CSID sequence remain missing.

**New matched control supersedes the earlier missing-control assumption.**
The27254 main1080p30 recording has the identical CSID2 guard at22:10:56.899,
then main sensor start at22:10:56.902 and269 owned active sensor frames before
normal retirement. Its272 decoded frames average30.010003fps with no encoded
gaps and continuous stereo48kHz audio. The error also appears during every
rear-lens restoration. It is therefore not front-specific; its presence alone
cannot establish the front blackout's cause or justify a DRV guard patch.
This does not prove it harmless in every context. The control's kernel/app/
capture/decode evidence is retained under `camera-basics-27254-rear-drv-control-01`.

The actual saved `CameraHWConfiguration.config` exactly matches the local
extracted file (SHA256`6f0e0c8c7e3b9a5e4134b8c7b49f61bf494c93552615e4786a061a7a031bdffc`).
Its3840/120/operationmode0x1 row belongs to `CamPerflist` performance-action
selection, **not a sensor-mode dispatch implementation**. The OEM/CHI/CamX
mode picker is proprietary; these matching configuration bytes do not establish
matching kernel/HAL source. The reported firmware fingerprint is hard-coded in
the ROM device configuration. Read-only runtime checks identify kernel
`6.12.58-android16-6-g7704a1ae279b-ab15213644-4k`, but shell cannot read the
camera-module files/build-id notes and no module srcversion/version is exposed.
Do not treat directory permission failures as absent modules or a matched build.

The final bounded local-provenance check found a closer candidate, not an
installed-module match. The existing Lighthouse kernel prebuilt has the exact
running kernel release/build-time banner; its SHA256 is
`ddecb86ddcd2f9ab3e27f9f5f051083af19bf89c7575779161ca6aa942a5129a`.
That authenticates correspondence of identifiers, not running kernel bytes.
The prebuilt repository labels its payload as CPH2841_16.0.9.403, but provides
no exact camera-module source/build manifest. Its existing candidate ELF files
have these identities; they were read on the host, not loaded or executed:

| Candidate under `android/device/oppo/lighthouse-kernel/modules/vendor_dlkm/` in the ROM checkout | SHA256 | GNU build ID |
|---|---|---|
| `camera.ko` | `cec36a98a816b1ddab2398a6e15f2dc1853a6690934859ffd80413a23049a239` | `8fffef48817dcf5a7eeb71c7690863a9f93f96bb` |
| `camera_extension.ko` | `dacf14a641305eaa763902a647ba3b6ad1da9f2a72c21ef16f14514f98470422` | `398a9652bf17bc7ff0c68a420d35459fb58975f5` |

Both candidates use vendor/DDK vermagic
`6.12.58-android16-6-o-g5479d000b04b-4k`, distinct from the GKI banner.
This alone is not incompatibility: vendor modules can have a separate
KMI-compatible build lineage. `/proc/modules` allocated sizes are not file
sizes or a binary-identity check. The extracted403 vendor incremental
`1783328492470` differs from the installed `1786634662`; equal hard-coded
fingerprints cannot resolve that discrepancy. Neither the GKI nor module
commit identifier resolves in the three currently held kernel repositories.

A qualified DRV repair is therefore blocked on three concrete inputs: loaded
module hashes/build IDs (or verified installed vendor_dlkm image identity);
the exact camera-module source revision and DDK/Kleaf/toolchain/KMI dependency
recipe; and actual request1 INIT/per-CSID evidence establishing causality.
Matching the GKI banner or editing the older16.0.6.103 source cannot replace
those inputs. No download, build, firmware delivery or module execution was
performed by this provenance investigation.

The subsequent bounded official-upstream metadata lookup also found no new
403 source/recipe mapping in the three configured OEM repositories. Their
Find X9 Ultra heads still name16.0.6.103:
[kernel7f0bd69a](https://github.com/oppo-source/android_kernel_oppo_sm8850/commit/7f0bd69a5395b5015ce65e4b09be51508ccfef63),
[common250ce37c](https://github.com/oppo-source/android_kernel_common_oppo_sm8850/commit/250ce37cf76c9e1739664548bd2b90b293d49ab0)
and[modules/DTdb64638e](https://github.com/oppo-source/android_kernel_modules_and_devicetree_oppo_sm8850/commit/db64638e91408deb09e9bd10d0341b5ebf7f064e).
Neither exact revision prefix resolves through the commit endpoint in these
three repositories; their inspected branches/tags/releases supply no403
mapping. This is a scoped negative, not proof the source is unpublished
everywhere, that indexed search is exhaustive, or that the GKI commit is absent
from Google's upstream. No fetch, clone, download or local Git change occurred.

The phone has an existing Magisk31.1 client, running daemon and manager, but
the bounded read-only Shell root request was denied. No grant/policy, adbd,
SELinux or firmware setting was changed. Thus loaded module hashes/build IDs
remain unreadable; another privilege path must not be used to bypass that
denial. An owner-approved Shell root grant would unblock the identity read,
not supply the missing source recipe or promise a camera repair.

All seven retained camera descriptor sections advertise AE_TARGET_FPS_RANGE as
a session key; missing advertisement is ruled out for that snapshot. However,
the framework filters and forwards configuration session parameters without an
existing tag-value dump. TagMonitor/watch only observes later REQUEST/RESULT
changes, not the configure-time FPS payload. No watcher was started; start/stop
would overwrite/clear global monitoring. Camera-service dumps also enter the
vendor HAL and are not a proven bounded substitute. A matched framework/HAL
observation is still needed before claiming FPS loss or correct HAL consumption;
another Photon per-frame log cannot close that gap. No framework/vendor/kernel
replacement, forced property, package spoofing or guessed vendor tag was used.

Centered physical zoom now uses the advertised `CONTROL_ZOOM_RATIO` with an
identity crop, not both a sensor crop and ratio. The intermediate27248
crop-only request was measured applying excessive zoom on this HAL, so its
UI-only success is not final crop acceptance. Noncentered/unsupported ratio
requests retain the sensor-crop route with ratio1; logical requests remain
ratio plus identity crop. Digital limits now honor the advertised10x rather
than imposing an artificial20x floor. The9.8095x native tele therefore reaches
98.095x effective zoom, not196.19x. Per-gesture unsnapped Photo pinch intent
escapes native detents and clamps before accumulating beyond endpoints.

The opt-in canonical `ZoomBasicsDeviceTest` exercises genuine Android touch
input, all four rear transitions and recording, binding observations to the
actual device/session/current input request rather than stale static results.
Its separate slow-Photo test also passed through actual virtual mode controls.
Test-harness failures from insufficient gesture span, virtual-node discovery
and stale ownership observations remain retained, not counted as production
failures or successes. Optical correctness still needs a non-occluded scene.

Evidence is retained in `camera-basics-build-17.log`,
`camera-basics-install-27250.json`, `camera-basics-27250-zoom-device-01`,
`camera-basics-27250-photo-pinch-04.stdout`,
`camera-basics-27250-sdr-matrix-01/matrix.json`,
`camera-basics-27250-sdr-matrix-summary.json`,
`camera-basics-27250-color-matrix-01/matrix.json`,
`camera-basics-27250-color-matrix-summary.json`,
the two `camera-basics-27250-3x720p60-*-analysis/report.json` controls,
the `camera-basics-*-analysis/report.json`
records, `camera-basics-27246-rear-photos-01/report.json`, the stock-front
bookends/screenshot and the corrected-HFR vendor log in the session artifacts.
Newer evidence includes `camera-basics-build-19.log`,
`camera-basics-install-27252.json`, the27251 color-boundary/rear-color60
summaries and cooling-correction record, and the27252 HLG preview/control03
analysis reports and retained `camera-basics-27252-hlg60-only03-live.log`.
Latest evidence includes `camera-basics-metadata-red-22.log`,
`camera-basics-metadata-red-23.log`, `camera-basics-metadata-green-24.log`,
`camera-basics-build-25.log`, `camera-basics-27254-inspection.json`,
`camera-basics-install-27254.json`,
`camera-basics-27254-3x1080p60-01/matrix.json` and its full analysis report,
`camera-basics-27254-3x60-live-01.log`,
`camera-basics-27254-restore-01/matrix.json`,
`camera-basics-27254-postqa-preservation.log` and the three read-only kernel
provenance records. The owned live reader was stopped after retirement;
the shared ADB server was untouched.
Post-controls data preservation uses
`/mnt/code/copilot-preserved/PhotonCamera/device-data-20261111-basics-27252-postcontrols/manifest.json`;
this is user-data preservation, not a disposable binary backup.
No historical receipt was rewritten or promoted. All four rear video
selections were left on ordinary1080p30 HEVC/SDR8, Lab off; original EIS/OIS on
and logical-camera off were restored. Main1x was selected, then Home; camera
clients and audio inputs were observed empty after asynchronous retirement.

`tools/video-lab/record.py` operates the current canonical UI only, requires an
authorized exact-serial observer and exact expected HUD, never changes settings,
and retains partial outputs/failures. It refreshes the shutter before Stop so
an early failure cannot accidentally start another recording. Its retired
capture result still requires `analyze.py` full video/audio decoding with
explicit expected dimensions, rate, depth and transfer. A decodable file with
an unmet requested rate is a failure, not a successful FPS probe. Do not use
`--fps-probe` to qualify a fixed requested rate.

The maintained operator also supports explicitly selected APV input via
`--container apv --apv-input rgb10` or`--apv-input p210`. It does not configure
that internal app mode. Both native RAW variants observe owned-process writer
progress instead of waiting for idle accessibility; APV additionally verifies
the requested ingress in timing logs. An APV attempt must retire one recording
directory containing`RAW_APV.mp4`,`RAW_MIC.flac`,`RAW_AV_SYNC.json` and
`GYROFLOW.gcsv`; incomplete or colliding groups cannot be flattened or accepted.
Transfers reserve the full group's storage and retain source identities on
failure. The clock sidecar must match the retired frame count and successful
nonempty PCM capture; its sample-zero/physical-sync flags are not promoted.
The58 host cases cover these integrated controls, not new real APV endurance.
APV video, separate FLAC, gyro, source cadence and clock evidence still need
their independent runtime/decode acceptance. No APV UI mode is newly enabled.

## Latest autonomous execution status

**User priority/consent update (2026-11-11):** enumerate and continue the entire
agreed backlog autonomously, with separate implementation/integration/real-app
testing/deployment evidence and intermediate deliveries. Preserve all existing
data and safety boundaries; no wipe or reset is needed or planned. The user
has explicitly deferred O-Log2/log shooting to "maybe later" and prioritizes
current RAW format, MKV/DNxHR feasibility and genuine HLG without frame drops.
The original24 groups remain tracked, with format exploration added at25;
see the current backlog table and RAW/HLG comparison. Existing runtime anchors
remain spent; fresh compatible resource admission and exact reviewed scope
are still required. No HLG capture/deployment is inferred from this update.

**HLG cadence implementation, not yet qualified (2026-11-11):** the canonical
Lab recorder now has a constant-space `VideoCaptureCadence` ledger wired to
actual owned recording-session/recorder-target callbacks. It separates
pre-start, active and draining results, records sensor timestamp/frame-number/
frame-duration anomalies and active capture failures/buffer loss/repeating
aborts, and emits one `VIDEO_LAB_CADENCE` summary after session drain and the
recorder stop attempt. It explicitly leaves encoded delivery and physical
no-drop unverified. Ordinary recording avoids the new callback lock path;
startup timing remains before cadence collection. Nine ledger and fourteen new
controller-boundary regressions compiled under250 and subsequently passed
within255's combined171-test scope below.
This is integrated source with Java boundary-test and packaging evidence, not a
deployed feature or HLG/no-drop acceptance; inspection and real-device gates remain open.

The distinct compile68/artifact248 attempt failed during admission, before
unit/Gradle/JVM launch: its consumed nested initial-native map still contained
four historical pre-package metadata pins, although the standalone native
baseline was current. No compilation or new class output occurred. The exact
failed evidence is preserved; independent full failure handback `7423ddda`
completed in124.918274seconds of the original240second budget and was accepted
for retirement/preservation only. All34 existing classes and all150 native
files were unchanged; both proposed new classes remained absent. The hold and
host lane were released, not a compilation retry or follow-on allocation.
Source-only preparation must bind the consumed nested admission map, embedded
frozen model, standalone and final native maps to the accepted post-package
baseline before a distinct newly reviewed workload can run.

Compile69/artifact249 passed the corrected native/source admission and reached
the real Java compiler, which rejected the introduced non-public
`CaptureRequest.getTargets()` call. No test compilation/execution was reached.
The failed attempt remains FAILED/SPENT: original driver/caller/owner exits1,
no original finalization tuple and no strict CLI acceptance. Independent review
accepted full preservation/retirement handbacks `4d0084cf`/`523544e7`, including
actual owner return and post-return audit at143.822666seconds of the original240.
All34 existing classes and all150 native files remained unchanged and both
new classes absent; exact source/tools/output holds and host lane were released.
The source correction now records exact Lab request identities only after
canonical recorder-target addition succeeds, alongside the existing
surface/session/device/epoch guards. A fixed eight-request history plus the
actual submitted repeating request keeps storage bounded and preserves
autofocus's independent request tags. Preview, AF one-shot and AE precapture
builds share the same source-owned proof; target removal disables future
admission without rewriting already-built drain requests. Evicted/unknown
callbacks are explicit `callbacks_without_recorder_target_proof`, never
silently treated as complete recorder cadence. Ordinary paths avoid this
tracking. Corresponding mocks no longer use the hidden API; eight additional
controller-boundary tests cover shared/recorder-only setup, failed addition,
removal/drain, surface replacement, autofocus tags, bounded-history eviction
and repeating-proof retention. These fourteen new controller tests plus nine
ledger tests subsequently compiled under250 and executed under255 below.
No retry, new compile, package, deployment or device acceptance follows.

The distinct compile70/artifact250 then genuinely compiled app and test Java
through all59 exact tasks. Actual caller/full driver/owner returned0, strict
CLI returned0 with TRUE, and the original finalization tuple was preserved.
All36 required classes passed size/SHA/header/symbol checks;20 of22 permitted
existing compiler inputs changed, all four required changes and both new
classes were present, and the12 immutable classes/full150-file native baseline
were unchanged. Independent review accepted complete compile-only handbacks
`50dcf2e1`/`9be2fafc`, including actual owner exit and full post-return audit at
59.416469seconds of the original240; allocation is spent and holds released.
That compile-only acceptance is not regression execution or HLG/device
acceptance.

Distinct boundary75/artifact255 subsequently executed all82 retained
RAW/ownership regressions plus89 current Lab/HLG/cadence regressions:
14 canonical classes, sole terminal `OK (171 tests)`, actual JUnit24.436seconds.
Caller/full driver/owner/strict verifier all exited0 with strictTRUE and the
unchanged original emitted tuple. Complete owner `d900cf60` and same-original
post-return audit `97f8c839` passed, with actual audit exit0 at57.880707seconds
of the original240. All36 genuine250 class outputs, source/Git/classpath
bookends and150 native files remained unchanged; exact unit/cgroup/process/
reader retirement was independently verified. Independent review accepted
the complete JVM regression handback and released holds;255 is SPENT.
Original raw PENDING_FINALIZATION/FALSE and pending-disposition fields remain
unchanged, with actual exits and independent disposition supplying acceptance.
This is Java component-boundary evidence only, not HLG/cadence/no-drop, GPU,
performance or physical-device acceptance. That JVM-only interval did not
package or query the handset. Subsequent packaging is separately recorded below.

Distinct package77/artifact257 subsequently passed the exact76-task packaging
profile (`BUILD SUCCESSFUL in 35s`, Java compile tasks UP-TO-DATE). Actual
caller/full driver/owner/strict CLI/post audit all exited0 with strictTRUE and
the unchanged original tuple. Complete owner `51d6b309` and same-original
post-return audit `7f6e49fb` were independently accepted: actual owner return
63.836296seconds and actual audit exit67.502988seconds of the original240.
Canonical27235/0.97 APK:
`03d962d58297ba870c7e6ea72530082dc14ea1627438fa7ee712a9ff0d23b654`,
71395393bytes. All36 genuine250 classes and source/Git/classpath bookends
remained unchanged. The native file set is still150/stable146; only the four
reviewed configure-fingerprint/timing metadata files advanced. **Future
preparation must consume FINAL150/119844012bytes from preserved
`native-build-77.json.finalRetiredOutputBaseline`, corroborated by strict/
owner/post records, not the historical119843798byte admission map.**
Exact unit/cgroup/PID/owned-reader retirement and unchanged foreign ADB
PROC-only identity were independently verified.257 is ACCEPTED/SPENT; holds
and host lane are released. Original raw PENDING_FINALIZATION/FALSE and
pending-disposition fields remain unchanged.256 remains BLOCKED SOURCE-ONLY/
UNEXECUTED, not spent; earlier251/253 remain blocked and252/254 withdrawn.
No signer/ZIPCRC/full inspection, deployment or device acceptance follows.
Inspection, current census, delivery and real HLG recording still need distinct
review, explicit allocation and fresh admission; both lanes are null.

**Current installed candidate is p21003:** exact APK4ac23c8d.../71177147bytes
passed compile241,82 actual boundary tests242, package243, complete inspection244
and a separately authorized phone interval. All four actual cases passed:
repeated invalid rejection, RGB10 Stop52frames, P210 Stop50frames and P210 Home9.
Full handback709d336c... took998.133792seconds and was independently accepted;
all454 current data records and430/442 historical versions are preserved.
Distinct decoder65/artifact245 independently decoded all59 new P210 frames
and18nonzero contiguous FLAC blocks/98880samples per channel, with exact
timestamps and eight matching input bookends. Separately allocated
decoder66/artifact246 independently decoded the52 new RGB10 control frames,
with exact timestamps, four matching bookends and20nonzero contiguous FLAC
blocks/114240samples per channel, equal to the preserved clock count. Both
complete handbacks are independently accepted; all111 new p21003 frames now
have actual decode evidence. Both execution lanes are unallocated; further
work is source-only without a new explicit runtime allocation. No GPU-overlap, fixed30fps,
causal-speedup, optical, physical AVsync/file-zero,128MiB or source acceptance.

**Source-only sustained follow-up (2026-11-11):** accepted P210 Stop/Home logs
contain only1.639622/0.267693seconds of source span, with every gap33461666 or
33461667ns and no queue-full/failed drops. RGB10 has16 doubled cadence gaps
and17 queue-full drops in2.241932seconds. This identifies the next measurement,
not a universal sensor limit, GPU timing or causal optimization result.
The maintained observer's new explicit `sustained` mode requires a60second
encoded source span, a proposed75second capture-observation limit/current454manifest,
explicit p21003 input mode and the existing180second total retirement deadline.
All ownership/preferences/live-fd guards remain, with final thermal0 required.
Sustained logs now use incremental raw-byte acquisition, not a post-buffering
size assertion: combined stdout/stderr retention is at most8MiB plus a single
non-retained overflow-probe byte. Overflow, timeout and nonzero exit fail
explicitly; only the owned host log client is terminated/reaped and its pipes
closed. No phone writer/server is signalled by that helper; ambiguous writer
retirement still prevents force-stop/preference restoration. Legacy modes retain
their original log path. Bounded host fixtures cover the actual log dispatch
and cap/error/client-retirement boundaries, not real-device qualification.
Pure source fixtures passed; no new capture/build/decoder ran. Prepare/review
the exact outer phone interval, fresh preservation/storage/resource admission
and separate output decoding before execution. No old runtime grant is reused.
Independent review accepted the earlier acquisition bound and exact reversible
byte parity only. The subsequently identified loop-to-reader defect is now
corrected in source: each in-loop read is clamped to both original observation
and observer budgets, and results returning after read/decode/parse deadlines
are rejected. Sleeps cannot overrun either budget and exhaustion fails explicitly.
Thirteen actual AST-extracted maintained loop/nested-reader boundary fixtures
and the22 retained acquisition/parser/legacy regressions passed, including the
original74.9+30second counterexample. No observer main or SDK/phone was run.
Independent source review accepted the corrected observer at `afa275f6`,
fixture report `a47dd81c` and exact in-memory reversal `6209f795`, including all
35 source fixtures and the ten owned fixture clients' retirement. Broader
census changes and the former whole-source snapshot were not accepted by that
review. A refreshed complete caller is still required; this is not sustained
device qualification. Storage reserves must include pre-Stop meminfo, Stop/UI/log,
finalization, preservation and readback time;75seconds is not a hard recording
duration or output-size bound. This unexecuted APV follow-up remains tracked
behind the user's RAW/HLG priority.

**Current direct P210 source, default off and unqualified:** the canonical
`RawApvEncoder` now has an explicitly selected ByteBuffer/MRT path, snapshot
once per recording through internal `pref_rawvideo_apv_p210_input_key=false`.
No new visible setting/container or parallel app is introduced. Existing RGB10
surface ingress remains the default, with the same shared RAW calibration/
demosaic/crop/color/OETF calculations. The alternative renders two calibrated
pixels per invocation into luma/chroma attachments, packs each10-bit value into
the high bits of a little-endian16-bit component, and reads those byte containers
directly into the codec buffer. RGBA8 attachments store four packed bytes, not
8-bit RGB precision. Chroma is horizontally paired but full-height4:2:2.
Readback uses sensor-top row order, separately from the retained surface Y flip.
Only the actually observed format60/1280x720/stride2560/slice720/full crop/
BT709-limited/3686400byte direct writable layout is admitted; missing metadata,
padding, unsupported allocation or GPU errors fail explicitly, without fallback
or a4:2:0 substitute. Input/EOS remain on the sole writer thread, with bounded
dequeue/drain and explicit framebuffer/texture/codec retirement.
Actual compile51/artifact225 completed the exact59-task Java/resource command,
caller/client0 and all raw final guards. Raw receipt SHA256:
`4bd5b681c8bb53874494506e8b14a985d66821e7d1479462bf1245e074a7985b`.
The original strict handback remains false, SHA256
`3c194f71613a3856b970894142b7f93cf26892afae83e2495fe78b18b8c016d9`;
the original independent handback also remains false, SHA256
`98a7981552c4a9bbf0a65b37905083102b9080dc060eb57ad771d948b16324b2`.
The caller incorrectly filtered `FINALIZATION_` instead of the actual
`PHOTON_CONFIGURE_FINALIZATION=` prefix, so the ordinary verifier received an
empty line list. Full exact unit/CG/PID/monitor/reader/source-native handback
completed in57.729seconds. Within the same original90.112seconds, the existing
frozen verifier returned true with the single actual original emitted line and
unchanged receipt/completion. Separate factual reconciliation SHA256:
`c5dac9f49db3a691ce21f20a020446d072da4a7e2796165c4db563deab3ea8d1`.
All131 bindings/58 bookends/native150files119843237bytes matched, with no runtime
rerun or false-record rewrite. A subsequent explicit factual policy accepted
the raw successful compile/actual emitted tuple and same-window reconciliation
as future compile-input evidence only. Both original false handbacks and the
reconciliation's `overallQualificationNotPromoted=true` remain unchanged.

Distinct package52/artifact226 then passed caller/client/strict verifier0 and
strict qualified=true, with exactly one actual original finalization line
forwarded unchanged and matched against the controller/receipt/completion.
Full exact unit/CG/PID/monitor/reader/source-native independent handback took
38.889seconds. Strict receipt SHA256:
`acafcd2d199f3ba8821c285f4bdfe011f7de80368a8bdeb2fac6580733f3bafe`.
Independent handback SHA256:
`a4b95162926310fc70d39ebaf52bf9c76463ea9b5daf2884c7a0d99b59f5306c`.
Actual generated candidate APK is71012438bytes, SHA256
`f7b9034845a926582f66fea6b17443ffcc05a5450ed2f35fb2abacda98bf08b0`.
All139 bindings/58 source bookends matched. Final actual native tree equals
the strict final generated baseline150files119843424bytes, advancing187bytes
through exactly two configure fingerprints and two timing files; all other146
files and all objects/libraries are unchanged. No metadata restoration or
historical false-record promotion occurred.

Inspector56/artifact227 subsequently passed only the three actual signer/aapt
forms and complete exact runtime/retirement handback in10.774seconds. Original
signer, canonical27235 and both ABIs were observed. Its original strict true
receipt870a276d... and independent true receiptd50c97a6... remain unchanged as
those narrow milestones. The outer driver omitted the separate ZIPCRC/all15
source-AAR/merged/stripped/packaged/notices comparison; complete APK inspection
remains incomplete. No late comparison was added to227 and no downstream
acceptance was inferred. The explicit preparation disposition permits a new
distinct complete inspection request with its full driver and comparison frozen
before a new original anchor; it does not allocate another runtime window.
Distinct inspector57/artifact228 subsequently executed the corrected complete
driver, which was frozen and prepared before its own original anchor. Actual
signer/manifest/two-ABI checks, ZIP CRC, exact15 native-entry set, all13 current
CXX plus two declared-AAR source-to-merged comparisons, stripped-to-packaged
comparisons and notices equality passed. Caller/client/strict0, strict
qualified=true and completeInspectionQualified=true were independently checked.
Full exact unit/CG/PID/monitor/reader/source-native handback took13.052seconds,
all187 bindings/58 source bookends matched and native150files119843424bytes
remained unchanged. Strict handback SHA256:
`8f1bbbadddfd3806791301b94592e8c85c3025149cd4511a457e9658112cdbfe`.
Complete independent handback SHA256:
`6af97ab3d05dca7829af0ce1065744bd9e2def152d6beb0f1e92f14a986f00dc`.
Full APK inspection SHA256:
`6e3852d97bd4423bb8c5267a3b104aea366f1deae8ecb6270449a88cd114020b`.
All archive/native readers closed;227's narrow original receipts and omission
disposition,225's original false handbacks and214 false records remain unchanged.

Maintained installer/observer source now selects `p21001`, pins the accepted225
tuple and actual226/228 evidence, requires full418 preservation, enables the
internal P210 preference only for explicit cases, and supports an explicit
RGB10 control. Per-frame actual input modes, live descriptor closure before
force-stop and exact restoration of all seven preferences are required.
Parsing the actual retained fd01 normal51-frame log still produces its original
timings/readers/22.302196fps; this is parser compatibility, not a new capture.
The exact candidate was subsequently installed and exercised as described
below; inspection alone did not establish runtime acceptance. Each real host
stage still needs a new compatible release and handset execution needs fresh
independent gates.

**Latest actual p21001 delivery/runtime:** exact APKf7b90348.../71012438bytes
is installed in place as canonical27235, with original signer, UID10194 and
six grants unchanged; all418 hashes matched before and after installation.
The first read-only admission wrapper stopped on Python tuple-versus-JSON-list
grant representation. Its failure record remains unchanged; independently
equal serialized identities and fresh full admission gates preceded installation.
Real repeated P210 rejected starts passed. RGB10 control normal Stop encoded
50frames at22.528649fps; explicit P210 normal Stop encoded51frames at18.447496fps,
and P210 Home encoded11frames at17.579378fps. Every valid frame's actual input
mode matched, both readers reported3slots, clock sidecars and actual hardware
anchors persisted, and no failed-frame drop or runtime exception was observed.
P210 normal had32queue-full drops,21.667ms mean color/submission wall time and
27.766ms mean codec drain: direct ingress works but is slower than RGB10,
not a30fps qualification.

Actual live app descriptor directories had135/138/138/138entries AFTER proven
retirement and BEFORE force-stop, without recording descriptors. All seven
original preference bytes were restored after each case, so P210 remains
default off and RGB10 remains default. All430 current records are preserved
and device-readback verified: none of418 removed,416 unchanged, exact162882byte
log append, changed24byte profile marker, and12new media/gyro/clock records.
Old/new versions remain preserved. New manifest:
`/mnt/code/copilot-preserved/PhotonCamera/device-data-27235-p21001-handback/manifest.json`,
SHA256 `84f37163221c681f4e3bc0609dd3a3ac329570a749ac56408b87587559a4ef89`.
Fresh exact phone/boot/install/signer/UID/grants/seven preferences/idle calls/
camera/audio/no writer/Dozing/thermal0/unchanged foreign ADB/no owned reader
checks established complete handback. Original phone interval monotonic
1225830.192355775 through1226562.323655023 took732.131299seconds, separate
from the bounded host windows. Full handback SHA256:
`0d054960667d020d6c68d44d6b15a4d65101c0c1007f4395b54d08619ae10985`.
Distinct decoder58/artifact229 subsequently independently decoded ONLY the62
new P210 normal51/Home11 frames and their audio; RGB10 control50frames and all
earlier inputs were excluded. Actual coded/decoded1280x720/yuv422p10le/all-intra
frames retained exact1/90000 container/packet/decoded timestamps without
autorotation, with51+11 distinct coded-domain hashes. FLAC29nonzero blocks and
169920samples per channel had contiguous timestamps/sample durations.
All eight media/gyro/clock bookends and all210 bindings/58 source bookends/
native150files119843424bytes matched. Caller0, strictCLI0, strict qualified=true
and completeDecodeQualified=true were independently required; one actual
original finalization tuple was matched and forwarded unchanged.
Full exact unit/CG/PID/monitor/reader/source-native handback took13.393726seconds
from its own original anchor1226880.653501636. The exact unit was not-found/
inactive/PID0/emptyCG twice, with absent cgroup and no remaining owned reader.
Strict handback SHA256:
`14d783c08bcf778781688596ad10f37bebd2a65ff119b05b01b4750031c40ce0`.
Complete independent handback SHA256:
`70c0b1f232b7a6f356c216e7633e5de7f764b65d50c25d031db1928d37243a51`.
Independent decoded report SHA256:
`bdff6903a9d1900fcffa3d153b1d3e0e898fa63be1dfe3bdd7674970ddfd3cc1`.
The concrete reviewed artifact hash was supplied in actual driver argv; its
stored placeholder template was not rewritten.229 is spent, not a follow-on
allocation. All430 data/caches/installedp21001/foreign ADB remained untouched.
Separately allocated decoder59/artifact230 then independently decoded ONLY
RGB10 control50frames/four media/gyro/clock inputs, excluding all P210/earlier
recordings. All50 unrotated1280x720/yuv422p10le intra frames had exact1/90000
container/packet/decoded timestamps and unique coded hashes;19nonzero FLAC
blocks/112320samples per channel were contiguous. Caller0/strictCLI0/strict
true/complete decode true and all204bindings/58bookends/native150files119843424
matched, with complete exact host retirement/handback in12.539797seconds.
Independent handback SHA256:
`c4b2de7ec66d34ca4b156f842c115c14e9c312738410cf80511549aafd046128`.
All112 newest P210/RGB10 frames therefore have independent decode evidence
through separate scope-limited allocations. Both lanes are released; no phone
action, cache/data cleanup or follow-on allocation was inferred.
No optical/color-precision,
30fps, physical AVsync/file-sample-zero or combined128MiB acceptance follows
from recording or software decoding.

**Subsequent P210 readback change, now delivered for bounded capture:** canonical
`RawApvEncoder` now allocates one fixed3686400byte GL pixel-pack buffer for
the default-off P210 path. Both MRT planes are read into explicit bounded
offsets, then mapped once and copied byte-for-byte into the admitted codec
input, rather than issuing two synchronous reads directly into codec-owned
memory. Exact allocation/map/type/direct-buffer/bounds/unmap checks and existing
owner-thread GL retirement cover the new resource. No frame queue, timestamp,
shader/color/layout or RGB10 behavior changes. Additional GL storage is
3686400bytes, not a combined128MiB qualification. Real performance remains
unqualified. At the source/host-qualification stage, installed p21001 and all430
data were unchanged; the separate p21002 phone result is recorded below.

**Failed native53/artifact231, spent:** the real caller exited1 and emitted
only `PHOTON_CONFIGURE_FAILURE`; no finalization tuple, strict pass or compiled
output qualification exists. Frozen observation19 rejected child4129459,
`Exec process`, with exact reviewed JDK/java/wrapper argv and gate parent4129284.
The original fork validator accepts only daemon copies, not this wrapper
pre-exec copy. This is not a terminal-thaw race. No Java compilation/tasks ran;
the actual log records only launcher options and forced retirement. Source,
resource and final native guards passed, while exactTasks/frozenOwnedSnapshots
failed. Full independent exact retirement/handback took19.143168seconds.
Original raw/completion/stdout/stderr/independent failure evidence is unchanged;
no retroactive acceptance or retry. The separately reviewed exact wrapper-fork
role requires the bound gate PID/starttime,
full child/parent argv, environment, UID, cgroup and stable identity rereads;
the daemon-fork implementation and fail-closed unknown handling stay unchanged.
The distinct native54/artifact232 compile subsequently passed caller/strictCLI0,
strict boolean true and actual complete compiled-output qualification.
Real Javac ran; changed `RawApvEncoder.class` is31438bytes, SHA256
`52ee5c30362e80868b2152809a0832d0d89215146cefdf3715d83e4754d2e7ce`,
with actual PBO symbols. All152 source bindings/58 dirty bookends and the
150file/119843424byte native tree matched. Full independent exact retirement
and handback completed in33.305081seconds, receipt SHA256
`20b3ee89836f662f8192a5c825e4d06099c5de0e0b4eefffd1cdeb36f5fe5556`.
All467 frozen cycles completed; only wrapper/daemon process roles were sampled,
not the transient wrapper-fork role. Thus compilation is qualified, but not
exhaustive fork tracing, GPU operation, speedup, memory or runtime acceptance.
232 is spent; no package/inspection/device allocation is implied.

**Subsequent package-only native55/artifact234 passed:** the canonical
`:app:packageDebug`/76-task command produced actual APK
`323ff5c4f18537df980978baad3a15386e8e26562804c4ed6ce7d334539dd40d`,
71176449bytes, version27235/0.97. Caller/strictCLI0, strict true and actual
complete-package output qualification passed. All nine compiled232 class
hashes remained unchanged, as did170 source bindings/58 dirty bookends.
Actual final native150files119843611bytes equals strict/raw final baselines;
exactly the four reviewed configuration-fingerprint/timing records advanced
by187bytes total, with all other146 byte-identical. No restore-to-initial
workaround or object/library/source exception. Full independent exact
retirement/handback took28.905686seconds, receipt SHA256
`7f2be2692401c2b6991eca3159315f0c53c631496095b96b1d1670df41e8c6c0`.
Earlier233 was source-only, superseded before allocation; its original pins
are preserved, not executed or promoted.234 is spent, inspection remains
explicitly false, and installed p21001/all430 data/caches are unchanged.

**Complete inspector60/artifact236 passed:** a distinct allocation ran all
three qualified signer/manifest/ABI forms and the existing bounded readonly
ZIPCRC/exact15 source-AAR to merged/stripped to packaged native/notices
comparison against actual APK323ff5c4/71176449bytes. Caller and strictCLI
exited0; strict boolean true and actual complete-inspection qualification
passed. All289 merged source/dirty/archive/AAR bindings and the complete
150file/119843611byte native tree matched. Full independent exact
unit/cgroup/PID/monitor/reader retirement and handback took12.538832seconds,
receipt SHA256
`49176182847a5b11fa97c5fa5607baed12af3e1bd5897c5468302b871a0eb63e`.
Actual inspection report SHA256:
`80f5b5b1a1462cd50d8711f6a76941f79bb9af599cbe00df63af74a4bfcec08d`.
Its current provenance is p21002/package native55/compile native54. Earlier235
was source-only and superseded before allocation to correct stale provenance;
its original pins and the historical228 report remain unchanged.236 is spent;
no phone query/install/runtime consent or follow-on allocation was inferred.
At that inspection stage, installed prior p21001, all430 data/caches, foreign
ADB and default-off P210/RGB10 default remained unchanged.

**Separate actual p21002 phone interval, fully handed back:** under separately
recorded standing user consent, not permission inferred from236 or a collision
snapshot, the interval started at2026-11-10T17:05:59.475889-08:00/original
monotonic1228928.387652322. Before any SDKADB command, the existing foreign
server1654954/exact SDK executable/start26816064/listener/raw protocol41 was
re-attested. Fresh actual identity/boot/installed p21001 signer/UID10194/
six grants/idle calls-camera-audio-writers/Dozing/thermal0 and all430 preserved
records passed. The exact236-inspected323ff5c4 APK was installed once with
`adb install -r`; installed readback, signer, UID/grants and all430 pre/post
data hashes matched. No uninstall, cache/data clearing or foreign-server restart.

Real repeated-invalid `pbufinvalid02` passed without frames. RGB10 normal Stop
`rgbcontrol02` captured52frames at22.413707fps; P210 normal Stop `pbufnormal02`
captured52 at20.321761fps; P210 Home `pbufhome02` captured9 at21.734504fps.
Actual per-frame input modes, three-slot readers, timing/clock/retirement records
passed. Each case retained a live app FD listing after proven writer retirement
and before force-stop; no recording descriptors remained. The exact seven
original preference files were restored after every case, preserving default-off
P210/RGB10 default. Initial caller argv ordering failed the revision assertion
before any observer SDKADB call/case/mutation; its raw evidence is unchanged.
The corrected maintained CLI used the same original phone interval and unchanged
observer source, without overwriting a case. A separate disposition also records
that the inherited admission query-count zero belonged only to the pre-SDK
snapshot; actual fresh admission queries were performed.

All442 current records and all original/current versions were preserved and
device-readback verified; no430 original paths removed,428 current files
byte-identical, only the log append and24byte profile marker changed, and12
new media/gyro/clock records were added. Manifest SHA256:
`ca4dac385e36d057a4fd1ce0efb2bee13a05d71c465d8e5d8f8e9cad00bb01db`.
Own independent full handback completed at17:18:26.185862PST/746.709998seconds,
receipt SHA256:
`eac586c9a18d64687e0a9e1dd9addd5080db0de780df74e3c33d0561176c168b`.
Fresh final identity/installed signer/UID/grants/idle/Dozing/thermal0 matched,
the collector and all owned clients/readers were absent, foreign ADB unchanged.
All150 native files/119843611bytes matched236. All288 merged frozen plan
bindings were rehashed; the only explicit post236 deltas were three status docs
and the two maintained phone tools, separately pinned before admission.

**Distinct decoder61/artifact237 passed:** only the new P210 Stop52/Home9
frames were independently decoded, all61 unrotated1280x720/yuv422p10le,
all-intra/unique coded-domain hashes, exact1/90000 packet/container/frame PTS,
with26nonzero contiguous FLAC blocks/145920samples per channel. All eight
media/gyro/clock input bookends matched. Actual caller/strictCLI0, strict true,
completeDecodeQualified true and full exact unit/cgroup/PID/monitor/reader/
source-native independent handback passed in14.251271seconds. All314 combined
bindings and native150files119843611bytes matched admission/strict/raw finals.
Independent receipt SHA256:
`49d64ded98e18d66392aafca2874fffb42b76c8d5679707c1a47822a483af315`;
actual report SHA256:
`eefb7c0e38f8f1ddc1f426affc2fa2b775e64b496b96f803c102f954076e9e5d`.
Coordinator independently verified the original tuple, all linked evidence,
source/native bookends and exact retirement;237 is spent and held bookends
released.

**Distinct decoder62/artifact238 passed:** only the new RGB10 control52 frames
were independently decoded, all unrotated1280x720/yuv422p10le/all-intra/unique
coded-domain hashes with exact1/90000 packet/container/frame PTS, plus20nonzero
contiguous FLAC blocks/115200samples per channel. Four input bookends, all312
combined bindings and native150files119843611bytes matched admission/strict/raw
finals. Actual caller/strictCLI0, strict true, completeDecodeQualified true and
full exact unit/cgroup/PID/monitor/reader/source-native independent handback
passed in13.580941seconds. Independent receipt SHA256:
`e1967d3d821faf95627e6acea4fedb2ea572c4c49567ef0b694012945d773046`;
actual report SHA256:
`f9e03d0942eff6fc822369bc64d19c92775d2c7f03cfff753b938de5e757172e`.
Coordinator independently verified all linked receipts, the one original tuple,
report, source/native bookends and exact retirement.238 is spent, held bookends
released;237+238 independently decoded all113 new p21002 frames.

**P210 overlap implementation (compile milestone):** the same writer/GL owner and one existing
3686400byte PBO issue and flush the next two-plane readback before draining the
one previous software-codec frame, then acquire/map/copy/queue the next input.
Only one scalar-timing/completion callback is retained, not an Image,
RawVideoColorTransform, extra pixel buffer, thread or RAW queue. The callback
captures primitive source/queue/metadata timing, reports only actual output and
is cleared before invocation. Last-submitted PTS independently guards collisions
and EOS; retirement drains the final completion before EOS/clock serialization.
Gyro origin is established once even while the first output is pending.
Previous completion time is excluded from current color/submit wall timing.
RGB10 remains synchronous/default; shaders/layout and the two-image admission
cap are unchanged. Existing processor-boundary regressions now cover deferred
first output with a closed RAW image, two-frame/final-tail completion, one-frame
retirement, fixed gyro origin and unmatched-tail cancellation. This source is
initially compiled but untested/undelivered, with installed p21002 and its receipts
unchanged at that milestone. Later separately allocated stages are recorded
below; boundary mocks cannot establish GPU/runtime acceptance.

**240 stopped before its original anchor, no runtime attempt:** full command
inspection found that the inherited59 tasks include unit-test Java compilation
and configuration/resources; its claim that the changed regression source would
not compile was wrong. The old RawVideoApvTest.class was also still an immutable
input despite that source change. No anchor, preflight, caller, Gradle or systemd
launch occurred;240 remains intact, with no runtime PASS/SPENT claimed. Corrected
source preparation keeps that exact command and truthfully scopes app **and
unit-test** compilation, never test execution. Only the exact encoder, processor
and RawVideoApvTest class inputs move to bounded before-hash/size admission and
changed-output proof; the six other original class pins remain immutable.
Existing shared audio fixtures now implement start(String,boolean) and retired,
explicitly unqualified clock metadata. The encoder boundary exposes its first
submitted source for the real processor clock writer. New boundary checks cover
actual callback byte publication, primitive/processor-only pending captures and
actual RAW_AV_SYNC.json frame count/first source after final-tail retirement.
These fixture changes are compiled but unexecuted, not hardware/audio/
GPU evidence.239/240 and all prior accepted/failed records remain unchanged;
no former allocation transfers to the corrected source.

**Distinct compile56/artifact241 passed, no test execution:** the actual59-task
app and unit-test Java/resources/configuration command passed caller/strictCLI0,
strict boolean true and completeCompileQualified=true. Exactly three admitted
old classes genuinely changed, all12 current class outputs and fixture symbols
passed, all315 merged/305 unique inputs matched, and native150files119843611bytes
equaled admission, raw final and strict final. Full original-window handback took
44.313810seconds; exact unit/CG/PIDs/monitor/readers retired. Independent handback:
`12013ffd882eb51be0e79fca49e1410ba25ed57a3a33e0092618606d0478d750`.
Compiled-output report:
`88bebdaf83c0db9b8d13ee0aa8fe8c7ee6634d3c88ed7e98d937e8e468492cfb`.
Coordinator independently verified these receipts, all inputs/classes/native
bytes and retirement, then released held bookends.241 is spent. Separate
source preparation uses its actual Gradle launch model, current classes and
resources for seven boundary classes/82 expected tests, including eight inherited
capture tests. It does not execute JUnit or transfer the compile allocation.

**Distinct boundary63/artifact242 passed and was independently accepted:** the
actual seven-class JUnitCore run completed all82 tests, including eight inherited
capture tests, in22.819seconds. Exact terminal `OK (82 tests)` was required,
alongside caller/strictCLI0, strict boolean true and completeBoundaryTestsQualified.
All12 qualified241 class outputs stayed unchanged. Full independent exact
unit/CG/PID/monitor/reader and987 merged/977 unique source/native handback completed
within47.624951seconds of its sole original anchor; native150files119843611bytes
remained unchanged. Independent handback:
`d23467ceed881cfe933d4b00466c166e09b606bb67ffd2e085e263029e7a314b`.
Boundary result:
`3f2a17e46266fb9fa2717e6580a2b8ce9f0d797a740cde8d3be10355575c80f2`.
JUnit output:
`6751c5649ae40c172498c6cff0bd5b674fef424022f14250454882fd19875d49`.
Held source/tool/classpath bookends were independently released.242 is spent,
not a package grant. New package source preparation consumes the qualified241
classes and actual242 evidence, with the original exact four-path metadata-final
native policy and an explicit before-only admission for the APK being replaced.
No packaging, inspection, installation or new GPU/runtime acceptance is inferred.

**Distinct package57/artifact243 passed and was independently accepted:** the
sole packageDebug/exact76-task closure passed caller/strictCLI0, strict boolean
true, completePackageQualified and exact native-delta qualification. Actual APK:
`4ac23c8d90dcaa5b9b2d148e3a0f2c3faed536ed4d616e3249d1208a7617da4c`,
71177147bytes. All12 qualified241 classes and337 merged/327 unique source inputs
matched. Native150files119843798bytes equaled raw/strict final; exactly two
fingerprints and two timing files advanced187bytes, all other146 identical.
All four admission/final size-SHA bookends and the actual delta are recorded,
without restoration or initial-final equality. Full independent exact process/
reader handback took39.691553seconds. Independent receipt:
`b2ed7a4ed9e8b2b4c9cc8fdd9dfb119555c4ca51051f81a2366375205d4d06a8`.
Package output report:
`0e08688a2133bfb9f87b4ba1b78f7c7d996f592509fe127cffbd29810da6ce0d`.
Coordinator verified all evidence, actual APK/classes/source/native and exact
retirement, then released held bookends.243 is spent, inspectionQualified=false.
Distinct complete inspection source preparation uses internal revision p21003
and exact package57/compile56/boundary63 provenance. This is not an inspection
allocation, installation, runtime or performance acceptance; installed p21002
and all442 current/430 historical data versions remain unchanged.

**Distinct complete inspection64/artifact244 passed and was independently
accepted:** actual original signer/v2, canonical27235, both ABIs, bounded ZIP
CRC, all15 native source/AAR-to-merged and stripped-to-packaged comparisons,
and notices equality passed for exact APK4ac23c8d.../71177147bytes. Actual
report provenance is p21003/package57/compile56/boundary63, not the earlier
p21002 package. Caller/strictCLI0, strict boolean true and actual complete
inspection qualification were required. All346 merged/336 unique bindings,
12 current classes and native150files119843798bytes matched admission,
actual243 final, raw and strict final. Full exact unit/CG/PID/monitor/reader
handback took14.290823seconds; all archive/native/notice readers closed.
Independent receipt:
`5e58b92954b747a4f6f9ad62e11a8b0d07eab2a7147bff592bd15f4690be1564`.
Complete inspection report:
`fae5cc0c6fe7806ef9b1654d0baa83ed6d2dd5042fc0659c9018db02f8beda4a`.
Coordinator independently rechecked the actual ZIP/AAR/native/notices,
all constituent inputs and retirement, accepted244 as spent and released
bookends. Comprehensive native license closure remains separate.
Maintained installer/runtime observer source selected p21003 using
accepted241/242/243/244 evidence and the442-record p21002 preservation manifest.
That was SOURCE-ONLY preparation: no phone query/install/capture followed from
the host inspection. Independently recorded user scope, fresh raw-server
attestation BEFORE SDK ADB, exact identity/signer/UID/grants, idle calls/
writers/camera/audio/Dozing/thermal and full preservation gates remain required.
Per-frame input mode, live post-retirement/pre-force-stop descriptor closure,
exact seven-preference restoration and full process/reader handback remain
mandatory. At that point installed p21002 and all442 records/430 historical
versions/caches/foreign ADB/defaultOFF P210/RGB10 default remained untouched. No real GPU/
codec/audio overlap, throughput, speedup, optical, physical AVsync/file-zero,
combined128MiB or source acceptance is inferred.

**Separately authorized p21003 delivery and full handback accepted:** one actual
in-place install-r delivered exact4ac23c8d.../71177147bytes, with original signer,
UID10194, all six grants and all442 device/object hashes verified before and
after installation. Each exact case ran once: overlapinvalid03 rejected two
fixed30-unbinned starts in the same process, rgbcontrol03 recorded52 RGB10
frames, overlapnormal03 recorded50 P210 frames, and overlaphome03 recorded9
P210 frames. Actual input modes,3/3 reader capacities, encoded-camera clock
origins and final-tail retirement passed. Every case proved writer retirement
and actual live descriptor closure BEFORE force-stop, then restored all seven
original preference bytes. Final identity/signer/UID/grants/boot, family/codec/
camera/audio/call idle, Dozing3, thermal0, phone memory, foreign ADB identity,
356 constituent/346 lexical/336 resolved inputs,12 class outputs and full
native150files119843798bytes matched. Collectors and owned readers retired.
Full handback:
`709d336cbc458c8d2f0a5e777c9f04ad5ecd0022cbc9a397336f4f0ae112c98e`.
It completed in998.133791759seconds from the sole original1500second anchor,
not an elapsed-time release. Independent verification accepted it and released
held bookends. Two initial read-only admission failures and the original FALSE/
exit1 host-only lexical-versus-resolved count collector remain unchanged;
the corrected final collector did not reinstall or repeat any capture case.
Current454 records are preserved/readback verified, with all430/442 old versions
retained: no442 originals removed,440 byte-identical, exact daily-log prefix
append, changed24byte profile marker and12 new media/gyro/clock records.
New manifest:
`4a9209dcb6c61e2ed691e025d6e95f1f104bc6d538b57d5c8cf0262ba8f92253`.
No operator cache clearing, cleanup, foreign-server interruption or extra app.
Source-timeline RGB10 Stop22.748240fps/P210 Stop29.884943fps/Home29.884943fps
are bounded observations, not fixed30fps, causal-speedup or GPU-overlap evidence.
Distinct decoder65/artifact245 subsequently ran under its own reviewed one-shot
host allocation and was independently accepted COMPLETE PASS/SPENT. Actual
caller0/strictCLI0 AND strict boolean true AND actual completeDecodeQualified
were required, with one original matched finalization tuple forwarded unchanged.
All59 P210 Stop50/Home9 frames decoded unrotated1280x720/yuv422p10le, all-intra,
with50+9 unique coded hashes and exact1/90000 container/packet/decoded PTS and
durations. FLAC18 non-all-zero contiguous blocks/98880samples per channel
(84480+14400) matched the preserved clock PCM counts, not physical AVsync or
file-sample-zero mapping. Eight input bookends, all381 constituent/371 lexical/
361 resolved inputs and full150native119843798bytes matched. Full frozen-driver
handback took15.147775862seconds; additional current retirement/source/native
verification completed112.341978971seconds from the same original240second
anchor1237157.65610258. All36 observation cycles completed, peak140533760bytes;
exact unit/CG/PIDs/monitor/readers retired. Raw qualified=false/
PENDING_FINALIZATION remains unpromoted on its own.
Independent handback:
`638f35323126d401ae5e7a7583e0dcf0bdea71fab460af720929974cb5f08fe1`.
Decoded report:
`09d6b460971ed2e01fbd2c806537fef3f29e06ae2d503bb8f059090327903f6e`.
Independent acceptance released held bookends and both lanes are unallocated.
The52 new RGB10 control frames were excluded from245; prior238 could not
qualify them. Distinct decoder66/artifact246 subsequently ran under its own
reviewed one-shot host allocation, consuming ONLY those four media/gyro/clock
inputs and accepted245 provenance. It independently passed COMPLETE PASS/SPENT:
caller0/strictCLI0 AND strict true AND actual completeDecodeQualified/report
equality, one original matched tuple forwarded unchanged and four bookends.
All52 unique frames decoded unrotated1280x720/yuv422p10le/all-intra with exact
1/90000 container/packet/decoded PTS and durations. FLAC20 non-all-zero
contiguous stereo16-bit blocks/114240samples per channel/456960bytes at48000Hz
matched the preserved clock count, without file-zero or physical AVsync inference.
Full frozen-driver handback took15.324585071seconds; additional current
retirement/source/native verification completed57.707743504seconds from its
sole original240second anchor1238533.475556525. All27 freezer cycles completed,
peak117182464bytes; exact unit/CG/seven observed PIDs/driver/outer caller/
monitor/readers retired. All404 constituent/394 lexical/384 resolved inputs,
12 class sizes/hashes and full150native119843798bytes matched. Independent
verification also rehashed391 preserved object paths/1326 manifest records
across430/442/454 versions. Foreign ADB identity remained unchanged, proc-only;
unreadable-executable admission limits remain limits, not global clearance.
Independent handback:
`1483a403ed63e499ed76fd180150f41c69756cccba61b4263c65a49fbe277c88`.
Decoded report:
`14a9af56184c0ec1f70ccf07781716a91ec088eca4b6a361443d641a955e84db`.
Explicit decoded-PCM/preserved-clock comparison:
`f6dab1dd24468f74b3a9d4cdcf85ffa7b48e620724626d43bcce55de3cc17f28`.
Optional metrics-reader1202 remains exit1/FAILED; separate corrected read-only
inspection matched the saved schema/metrics, without changing any source,
artifact or receipt, replacing the earlier full handback or replaying decoding.
The source-only collector failure also remains preserved, and raw FALSE/
PENDING is not promoted alone. Independent acceptance released held bookends;
all111 new p21003 frames now decode across disjoint245P21059/246RGB1052.
Both lanes are unallocated; no new preflight/runtime/phone/build/test/native/
decoder/cleanup or follow-on is allocated.

The earlier p21002 bounded P210 capture path ran and its61 frames decode, but it is below30fps
and slower than same-interval RGB10;
different historical samples do not establish a causal PBO speedup. Full content,
GPU semantics, optical precision, physical AVsync/file-zero and combined128MiB
acceptance remain open. Both lanes are unallocated; any further host execution
requires exact source review and a distinct allocation, not reuse of spent windows.

**Actual P210 diagnostic, layout unqualified:** the maintained
`tools/diagnostics/CodecCapabilitiesProbe.java` adds `--describe-p210-buffer`.
It configures the exact software APV encoder for1280x720/P210/42210/30fps/
98Mbps/BT709 limited, starts it, dequeues one real input buffer, then checks
the actual image format, three planes, full-height chroma, strides and capacity.
No frame is queued, no media file is created, and success is emitted only after
codec release. A10second own-process watchdog bounds native stalls; unsupported
allocation/layout errors remain explicit. Distinct compile55/artifact224 passed
actual qualified Javac/D8 forms, caller/client/strict verifier0 and full exact
unit/CG/PID/monitor/reader/source-native independent handback in12.286seconds.
All165 bindings/57 bookends/native150files119843237bytes matched. Strict receipt:
`4321cdb76002bcd1dd0d7ecc6cf11b4cc17759a3fa4658e1876384f718a97fec`.
Independent handback:
`0b889a9c01cc151e69eede7e033aab42d7b98b9362a0a5e5c2768cb018deb9b1`.
Actual22136byte DEX SHA256:
`d99aaa24704dad651c6dee1711e1af1b3f9f8c039af9a446d1d91da3232049aa`.
224 is passed/spent, not runtime acceptance.

The separately user-authorized one handset diagnosis subsequently passed fresh
raw-server, exact phone/install/signer/UID/grants, idle-call-writer, Dozing/
thermal0 and full418-preservation gates. A real P210 ByteBuffer was allocated:
3686400bytes, color-format60,1280x720,stride2560,slice-height720,BT709 limited.
Android's `MediaCodec.getInputImage` then threw
`UnsupportedOperationException: unexpected subsampling: 2x1 on plane 1`.
Actual exit137 in0.704seconds; no frame was queued and no media created.
The plane layout remains unqualified. This isolates an observed Java image-
wrapping failure; it does not prove that direct ByteBuffer ingress is impossible
or establish its plane offsets, encoded correctness or throughput.

Exact ownedPID21775/start40831036 retired. The resource manager records removal
of its UID2000 client and an empty historical PID block, not an active client.
An initial overly strict handback parser rejected that historical PID alone;
the original dump remains unchanged and that parser failure is retained, not
silently treated as success. `dumpsys media.codec` was unavailable; actual
`media.resource_manager` evidence was used instead. No diagnostic retry.
Only the exact owned scratch DEX was removed after hash/retirement checks.
Full418 hashes, installed012323 APK/signer/UID/grants/identity/idle/Dozing/
thermal0/foreign ADB matched afterward, with no phone probe or host reader.
Actual full phone handback took271.661seconds, separate from the12.286second
host compile window; receipt SHA256:
`2c2e2ce6be4988a3d29447829b9efa36583b52fb40c13bd96abcad3c14c1c9c2`.
No app launch/install/settings/data/camera-cache mutation or old ImageWriter/
synthetic-frame trial occurred. The installed fd01 application/working RGB10
ingress remain unchanged;30fps and physical/allocation gates remain open.

**Latest actual fd01 delivery/live descriptor closure:** inspector53/artifact222
passed signature, canonical27235/two ABIs, ZIP CRC, all15 native source/AAR-to-
merged and stripped-to-packaged comparisons, and notices. Full independent host
handback took12.375seconds, receipt SHA256
`e2e3196b942eefd7b2d61c1c831a0b310f78e7b43b584e9cc07dc8552d16dd86`.
Exact APK0123232789d9af7ae036f3a86d197c8a36559e543b2b62eb480acf63afb91e0a
is installed in place as canonical27235 `fd01`; all410 pre/post-install hashes,
original signer, UID10194 and six grants matched. Actual repeated rejection,
normal Stop51 and Home7 passed with3/3 readers and all seven preferences restored.
The live app fd directories had135/138/138 entries AFTER proven writer retirement
and BEFORE force-stop, with no recording descriptors. This genuinely closes
the Java SAF audio descriptor leak; process absence was not used as proof.
Both clock sidecars and actual hardware anchors persisted. Home cancellation
was0 in this run; clock02's earlier actual1 cancellation remains separate.
All418 records are preserved and device-readback verified: none of410 removed,
408 unchanged, exact99550byte log append, changed24byte profile marker and eight
new media/gyro/clock records; old/new versions retained. Latest manifest:
`/mnt/code/copilot-preserved/PhotonCamera/device-data-27235-fd01-handback/manifest.json`,
SHA256 `a146170b01926f43b9b2d582fa1c53425de152debb19ebd7e336c5773d98d0e8`.
Fresh final identity/install/signer/UID/grants/seven preference hashes/idle camera,
audio and calls/no app writer/Dozing/thermal0/unchanged foreign ADB/no owned reader
established complete actual handset handback, receipt SHA256
`d9f33a5dbacec0368f0289bbd56e1873399c5d75261320b7548d05e55aa4bc03`.
No interval remains occupied. Distinct decoder54/artifact223 subsequently
independently decoded all58 new1280x720/yuv422p10le intra frames, all coded-domain
hashes distinct, no autorotation and exact1/90000 container/packet/decoded
timestamps. FLAC has23 nonzero contiguous blocks/126720 samples per channel.
All eight media/gyro/clock bookends,161 source bindings/57 dirty bookends and
native150files/119843237bytes matched. Full independent exact unit/CG/PID/
monitor/reader retirement, handback and output verification took12.096seconds.
Independent receipt SHA256:
`24360bb44988d26323b308371d845573a7dc34fd4f5b3e60d39e1685d903f8d2`.
Decoded report SHA256:
`86339a24332c05e0c963ed05d587896db9219e728d0b0b9e72b0a39385021588`.
No earlier capture scope or spent grant was reused. The consumed71011982byte
generated APK was removed only after exact installed readback and real combined
runtime/live-fd verification; no binary backup, user-data or camera-cache removal.
Pinned actual222 inspection/install/full phone handback explicitly replaced
that disposed binary input for223 only, not a source/tool exemption.
22.302/22.414fps and39.447/39.527ms codec drain do not qualify30fps. File-zero
mapping, physical AV sync, optical precision and combined128MiB remain open.

**Subsequent read-only throughput investigation:** exact installed fd01 identity,
signer, UID/grants, full418-data verification and fresh idle/Dozing/thermal0/
foreign-server gates passed before inspecting the existing idle software-codec
service. PID2707/UID1046 was in foreground CPU/cpuset groups, with its inspected
main thread allowed on CPUs0-7; the foreground quota was unlimited. These are
idle observations, not active encoding worker placement or proof that no other
scheduling limit exists. The installed base codec XML advertises APV VBR only.
APV library paths were visible; broad find returned access-denied errors for
unrelated protected paths and the performance XML was absent. Those errors
remain explicit; there was no privilege bypass or shared-service modification.
Full read-only phone/reader handback completed in69.177seconds, receipt SHA256
`370b72b98034fa241cfd2d6bd9fdfafc9f84a2dd6aa910ab1490add6167c813a`.
No app launch, capture, install, settings mutation or data/cache removal occurred.

Primary Android16 source confirms RGB10-to-P210 conversion inside the software
encoder and a separate P210 row-copy path. Public API36 exposes genuine10-bit
4:2:2 P210, but byte-buffer ingress still requires proving the framework's
graphic mapping, layout, strides and retirement on this handset. Do not equate
that API constant with working input allocation, repeat the historical
ImageWriter UNKNOWN-format failure, or substitute4:2:0. Public source is not an
attestation of the installed codec binary, and no throughput gain or30fps
acceptance was established. Source/evidence audit:
`camera-apv-p210-buffer-source-investigation01.json`, SHA256
`a4823cdf79602f4934a4af8132c3d66ba069bf000db0f5bf8748330389df5250`.
The working canonical application remains unchanged; no lower-quality setting,
invented thread key, affinity/quota mutation or parallel app was introduced.

**Latest actual clock02 correction delivery and acceptance:** independent
inspector51/artifact218 passed the original signer, canonical27235/two ABIs,
bounded ZIP CRC, all15 native source/AAR-to-merged and stripped-to-packaged
comparisons, and notices. All133 bindings/57 dirty bookends and native
150files/119843014bytes matched; complete exact host retirement/independent
handback finished within11.493seconds. Independent receipt SHA256:
`57f5b41b5e3ce21e482e492ff9f650e820915e84bec09c5da5aacf3dd452b50b`.
The original214 false supplemental/reconciliation reports remain unchanged.

Exact APK6460e088.../71056205bytes is now installed in place as canonical27235
`clock02`, with all402 records verified before/after, original signer,
UID10194 and six grants unchanged. Actual repeated rejection, normal Stop50
and Home10 passed with3/3 readers and all seven preferences restored.
Both sidecars now persist through exclusive SAF creation; actual hardware
CLOCK_BOOTTIME anchors and REALTIME camera origins are structurally verified.
Home exercised one genuine unencoded retirement cancellation. No finalization
failure occurred; the original clock01 EPERM regression is fixed in the
installed combined application.

All410 current records were preserved and fully device-readback verified:
no402 originals removed,400 unchanged, exact103832byte log append, changed24byte
profile marker and eight new media/gyro/clock files. Old/new versions remain.
Latest manifest:
`/mnt/code/copilot-preserved/PhotonCamera/device-data-27235-clock02-handback/manifest.json`,
SHA256 `bd11c924002b5c31aabe837854820d249f3fa89af743293313c5335826c2198e`.
Fresh exact identity/install/signer/UID/grants, no canonical process/writer/
owned host reader, idle camera/audio/calls, Dozing/thermal0 and unchanged foreign
ADB established actual complete handset handback. No interval remains active.
Normal21.856fps/Home22.414fps and mean codec drain39.468/40.880ms do not qualify
30fps. Hardware anchors are not file-sample-zero mapping or physical AV sync;
those, optical precision and combined128MiB remain unqualified. The new60 frames
were subsequently independently decoded by distinctly released decoder52/
artifact219: all50+10 coded1280x720/yuv422p10le frames, no autorotation,
exact1/90000 container/packet/decoded timestamps,23 nonzero FLAC blocks and
133440 samples per channel. All eight media/gyro/clock bookends and source/
native inputs matched; complete host retirement and independent verification
finished in12.345seconds. Independent receipt SHA256:
`be0ee7c2c3bfe930a4ec7d6377adde11727a0d4b718ca97549fc442f9d897fe8`.
Earlier profile50/failed-clock0150 were excluded. The consumed71056205byte APK
was deleted after exact installed readback and real combined-app verification;
no binary backup, user-data or camera-cache deletion occurred.

The previously observed retained FLAC descriptor has a concrete source cause:
`openFdForWrite()` detaches the Java descriptor, native duplicates it, and
`outputFos` remained null on that successful SAF path. Source now adopts it into
an auto-closing stream so existing post-native closure releases the original.
Compile49/artifact220 qualified this additional correction with the unchanged
59-task canonical command,125 source bindings/57 dirty bookends, native
150files/119843014bytes unchanged, and full independent handback in46.622seconds.
Independent receipt SHA256:
`fe25e2adcb0affc277cdf8efac9e1b8ea00f32d74db077a492e5bda2f734d520`.
Actual recorder bytecode now contains the owned-descriptor operations; it is
not yet delivered. Package50/artifact221 subsequently qualified artifact
generation and complete independent handback in35.669seconds. Independent
receipt SHA256:
`932b3474be85469d88a9fc0f2320763cf910dbf193bf2e46a7efae824003cd12`.
New APK SHA256
`0123232789d9af7ae036f3a86d197c8a36559e543b2b62eb480acf63afb91e0a`,
71011982bytes, was subsequently inspected and installed as fd01 above. Its strict final
native baseline is150files/119843237bytes: four normal metadata-only changes,
timing files+193/+30bytes, fingerprints same size; all other146/native objects/
libraries unchanged. No restoration or historical214 false-report promotion.
Clock02 runtime/decoding receipts remain
unchanged. Actual live descriptor retirement was subsequently verified by fd01
before force-stop, not inferred from later process absence.

### Historical clock01 failure and correction qualification

**Actual clock01 delivery/failure and safe handback:** APKb387... was
installed in place with original signer/UID10194/six grants and all399
pre/post-install hashes unchanged. Two actual rejected starts passed. Normal
Stop encoded50 frames (21.856fps/40.263ms mean codec drain), but direct
`Files.write(CREATE_NEW)` of `RAW_AV_SYNC.json` in DCIM failed EPERM. This is a
real runtime failure, not a passed finalization; Home was not attempted.
The observer refused unsafe restoration. A fresh diagnostic heap after actual
audio/writer/drain threads exited proved AudioRecord/nativeCtx/reader,
encoder/executors/pendingWrites zero; owner remained FAILED5/finish0. The
process then became absent without operator force-stop. Full402-record
preservation/readback preceded restoration of all seven original preferences.
Final402-record preservation/readback, unchanged install/identity/grants,
idle camera/audio/calls, no app writer, Dozing/thermal0 and unchanged foreign
ADB established actual handback. None of the original399 records was removed:
397 are unchanged, the daily log appended109874bytes with its exact old prefix,
the24byte profile marker changed, and three media/gyro files were added.
Both old/new versions remain preserved. Latest manifest:
`/mnt/code/copilot-preserved/PhotonCamera/device-data-27235-clock01-failednormal-handback/manifest.json`,
SHA256 `b0806c5b71745d2489e02af91010c4d53010b0bc63c9a502925cd846640b826d`.
Canonical source now writes metadata through existing exclusive SAF creation
with owned descriptor closure. Compile47/artifact216 qualified that correction,
the unchanged59-task compile command and full independent source/native/runtime
handback within42.231seconds. Combined handback SHA256:
`813a7357b98860ce04b3c7e7b1e7bf45961c92eff53389ebc472830211c22748`.
Native150files/119842827bytes remained unchanged. The correction is not yet
delivered. Package48/artifact217 subsequently qualified actual artifact
generation and complete independent handback within31.164seconds. Combined
handback SHA256:
`e922ef23448ae573b797daf57de700fa7962bdbbe79c9de7d1d9b08ce1fd245b`.
New APK SHA256
`6460e088d1a4afd4954d941eb7fe9d931944f4c49b5df4c97ae27cdf6032b7c8`,
71056205bytes, is not separately inspected or installed. Final native
150files/119843014bytes exactly matches the strict final baseline: the same
four normal fingerprint/timing files changed (+187bytes), all other146/native
objects/libraries unchanged. No older metadata was restored; package214's
original false reports remain unchanged. No follow-on allocation is inferred.
The installed clock01 remains a failed candidate, not runtime acceptance.
No handset interval remains; fresh host work requires distinct allocation.

**Latest inspector50/artifact215:** the distinctly released inspection passed
with actual caller/client and unchanged strict independent verifier0. Real
apksigner verified the original signer, aapt2 verified canonical27235 and both
ABIs, and bounded read-only ZIP CRC, all15 native source/AAR-to-merged and
stripped-to-packaged comparisons, ELF ABI checks and packaged/source notices
comparison passed. Exact unit/cgroup/PID/monitor/reader retirement and all
125 source bindings/57 dirty bookends completed within11.648seconds of the
original240second anchor; native150files/119842827bytes remained unchanged.
Combined independent handback SHA256:
`d08645712cdc7f41eb0848cb585c3d590c150761d0f431ee5414dc68f7adf8e0`.
APK inspection is recorded as internal revision `clock01`; it is **not installed
or runtime-qualified**. The installed `candidate01`, all399 data records and
camera caches were untouched. Package214's false supplemental/reconciliation
records remain unchanged, not promoted. This host allocation is spent; no
follow-on or handset allocation is inferred.

**Latest package46/artifact214 factual disposition:** actual caller/client and
the unchanged strict independent verifier returned0; full owned retirement and
source bookends completed within31.992seconds. Strict handback SHA256
`47ea8ce937472b2bc2a2bf11e599051436ca5aede14f2440ff84c039be2b9b78`.
Generated APK is71011982bytes, SHA256
`b387b55bd39a455776b6a48708740512f26a83bd298e3de9e94eb426c38cb135`;
it is now independently inspected as above, but not installed. The supplemental report remains
`qualified=false` because it compared final generated metadata to the initial
baseline. Neither it nor the factual reconciliation was rewritten/promoted.
Within114.890seconds of the original window, independent reconciliation proved
only both configure fingerprints and two timing logs changed (+187bytes total),
with all other146 files/native objects/libraries unchanged and all source
bookends matching. The normal-generated **150files/119842827bytes** baseline was
explicitly accepted prospectively for future admission, not as retroactive
overall qualification or functional acceptance. Do not restore older metadata.
No further inspection or handset allocation is inferred.

**Later decoder49/artifact212 and clock-metadata source update:** one distinctly
released real host decode passed with caller/client and both independent
verifiers0. Full exact unit/cgroup/PID/monitor/reader retirement, source/native
bookends and bounded output verification completed within11.142seconds of the
original240second anchor. Native baseline remains150files/119842640bytes.
Strict runtime handback SHA256:
`0e5e4185bcb8a1126cc709e7133dcdc67e2ab56cbcafbe9b371fe50718f48e72`;
combined independent handback SHA256:
`04b91de9a5d9f6a6d2cb58c3c289bad4739351e54f8d8e7f4b7de37b2cd69785`.
The original54+Home8 frames genuinely decoded1280x720/yuv422p10le without
autorotation, with exact1/90000 container/packet/decoded timestamps. Actual
FLAC output has23 nonzero PCM blocks/132480 samples per channel and contiguous
sample timestamps. Six preserved inputs matched before/after. Newer50 profile
frames were excluded and remain independently undecoded. Spent210/211 remain
failed; no follow-on host or handset allocation is inferred.

After that full handback, canonical source gained bounded first/last hardware
audio timestamp observations, explicit camera timestamp source and the actual
first encoded camera origin, persisted together as `RAW_AV_SYNC.json` after
audio/encoder retirement. Only APV requests CLOCK_BOOTTIME polling; existing
DNG/MediaCinemaRAW paths are unchanged. Invalid/discontinuous clocks propagate
recording errors, unavailable timestamps are logged and represented explicitly,
and file sample-zero mapping is not asserted from hardware positions alone.
Compile45/artifact213 subsequently qualified actual Java/resources compilation
with all59 expected tasks and full independent retirement/source/native
bookends within41.455seconds. Combined independent handback SHA256:
`65f78a9b7061a669366fc7bd4bdf9ae72bb195c718decd602f59bac71057e37a`.
Actual compiled recorder/processor/encoder classes contain the new metadata
symbols. Packaging and independent APK inspection dispositions are above; this
source is **not yet installed or runtime-qualified**.
It does not establish AV sync,30fps, optical precision or combined128MiB
allocation. Any fresh compile/package/inspection needs new exact bindings and
distinct compatible allocations.

The intervening read-only handset memory capability interval also fully handed
back: exact identity/install/signer/UID/grants and seven preference hashes
matched, camera/audio/calls were idle, no app writer or owned reader remained,
and foreign ADB was unchanged. No launch/capture/data mutation occurred; this
interval did not rehash all399 records. GPU per-PID counters and codec/provider/
cameraserver PSS were readable, but KGSL/per-buffer DMA-BUF reads were denied
and debugfs interfaces absent. Readability is not128MiB compliance.

**2026-11-10 follow-up superseding the41 snapshot below:** actual compile43,
artifact200, qualified with caller/client/service0, matching source/native
bookends and independent full unit/cgroup/PID retirement within25.956seconds.
Its repaired terminal transition was actually exercised for0.384507seconds.
Failed41 remains unqualified and unchanged. Suite202 was withdrawn unexecuted:
its exact117-class invocation includes Robolectric service/permission shadows
and Mockito camera dependencies. Historical JUnit counts are unit-level
evidence, not real Android/camera functional acceptance.

The replacement path is explicitly candidate-only: package44 from qualified43,
then separate inspector46, then original-signer in-place `candidate01` delivery
with all390 records preserved and fresh identity/idle/collision gates.
Only subsequent real canonical application recovery, Stop/Home, actual3/3
ImageReader capacities and independent real-output decoding may establish their
bounded runtime acceptance. Packaging and installation do not establish it.
Candidate44/artifact207 has now qualified as artifact generation only:
caller/client0, unchanged source bookends and complete independent retirement
within34.256seconds of the original anchor. Handback SHA256
`61d75f5cb14c5eb5399480a6d813995bc06c7ec2a89c0831fb0fa66f4f328f83`.
Actual candidate APK SHA256
`b3ad62616ce801cdf4723117d822a02b954950a3624bf773ac157f2f50959a5b`,
71226680bytes. Normal packaging advanced the generated native baseline to
150files/119842640bytes; never restore the older baseline.
Independent inspector46/artifact208 subsequently qualified actual original
signature, canonical manifest/both ABIs, ZIP CRC, all15 native-entry hashes and
limited-scope notice bytes, with full handback in9.773seconds. Its handback SHA256
is `230bbb24663e741ceb426b308578eb230797a9bdbc3a4255b3f826c714c8e769`.
**Current canonical installation is27235 `candidate01`**, exact APK above.
In-place delivery preserved the original signer, UID10194, six grants and all390
records unchanged before/after installation. No uninstall, data reset, parallel
app, reboot or OS/radio setting change occurred.

Actual repeated-invalid-start recovery passed twice in the same process, with
the shutter returning to Record video. Real normal Stop produced54 frames and
Home exit8, with actual3/3 reader capacities and complete per-frame diagnostics.
Home exercised one unencoded retirement cancellation; these are not the older
zero-cancellation observations. Every case restored all seven preference bytes,
released writers/camera/audio and ended thermal0. Fresh final handback verified
the same boot/install identity, UID/grants, no canonical process, idle calls and
Dozing. Foreign ADB1654954 identity/start time remained unchanged and untouched.

The new396-record preservation manifest is
`/mnt/code/copilot-preserved/PhotonCamera/device-data-27235-postcandidate01/manifest.json`,
SHA256 `ca6cbe70f282b32334310b8e9e5d8c9dd6462272b7c6d53368693f7e0778a010`.
Full device readback passed. Of390 originals,388 remain byte-identical; only the
generated24-byte profile marker and daily log changed. The previous log is an
exact prefix with104055 bytes appended, and both marker/log versions remain
preserved. Six genuine media/gyro files were added, no original file removed,
and all11 inactive imports remain unchanged. Do not claim all390 stayed
byte-identical after running the app.

Independent decoding of the new54+8 frames is still pending. Normal source
cadence22.955fps,16 queue-full drops and mean drain38.139ms do not qualify30fps.
The encoder currently waits for each submitted output synchronously; those
wall timings do not isolate GPU time or prove pipelining would achieve30fps.
Optical precision, common-origin AV sync and additional128MiB allocation remain
open. Candidate-only host receipts do not establish whole-feature acceptance.
The consumed71226680-byte APK has been removed after exact installed readback;
all user data and the150file/119842640byte native baseline remain.
Each host stage still requires a distinct explicit compatible allocation; all
resource, source/tool identity and complete-retirement guards remain unchanged.
Do not execute withdrawn202 or stale decoder201. The old lifecycle02/990-count
chain remains historical and must not be silently promoted or fabricated.

### Later real profile and denied decoder47

A further unchanged-candidate capture produced50 genuine frames at22.187fps,
with17 queue-full drops and39.129ms mean drain. A fully retired real OS-counter
reader recorded4.55 aggregate software-codec CPU-seconds and sampled peak2.019
core-equivalents. This is not isolated encode time, per-worker scheduling proof,
GPU duration, CPU saturation or a demonstrated optimization. App PSS snapshots
increased37.865MiB; non-simultaneous app snapshots do not qualify combined
codec/provider/GPU-driver additional128MiB peak allocation.

Latest399-record manifest:
`/mnt/code/copilot-preserved/PhotonCamera/device-data-27235-postprofile01/manifest.json`,
SHA256 `4bcbbba2e46ab52a7b68ed804794b23eba822165773d8ee3584457f1ff37d469`.
Full readback passed:395 preceding records byte-identical, only the daily log
appended52490bytes with exact old prefix, three new media/gyro files, no removal.
All seven preference bytes and the profile marker were unchanged. Fresh final
handback verified exact install/boot/signer/UID/grants, no camera/audio/app writer,
idle calls, thermal0, Dozing and untouched foreign ADB. No handset lease remains.

The one released real decoder47/artifact210 invocation returned1 at
`stale-or-future-admission-window`:50.984seconds from original anchor
1215078.372516116 exceeded the unchanged entry freshness limit of30seconds.
No runtime pending/receipt/completion/log or decoded output was created.
The ordinary verifier failed on the missing receipt; it did not qualify anything.
Independent denial handback at144.255508seconds confirmed twice exact unit
not-found/inactive/MainPID0/empty cgroup, absent exact cgroup and no matching
same-UID invocation/monitor/reader. Receipt
`camera-decoder210-preflight-denial-handback.json` has `qualified=false`.
Never invent a runtime receipt, reuse210, reset that anchor or relax the guard.

A fresh decoder48 is prepared from qualified44, not failed47. Prepare the whole
single-call outer invocation before its original anchor; only then independently
verify exact artifacts and invoke, with all work/retirement/result verification
inside the original240seconds. A distinct compatible release is still required.
It preserves the396-record input snapshot and exact original54+8 recordings,
no autorotation and1/90000 framehash time base. The new50-frame profile is NOT
silently added. All112 new frames remain independently undecoded.
Source-only48 preparation also found changed host `uname`/`sha256sum` bytes.
Both match the installed `coreutils 9.12-3` package mtree, whose package check
reported444 files and zero alterations. Fresh48 pins those exact reviewed
bytes; it does not skip tool identity or alter the spent210 artifact.
Historical camera Gradle caches are excluded from cleanup by user direction,
regardless of this session's own no-reservation classification.

Decoder48/artifact211 subsequently ran its controller once, caller1 at19.977
seconds. It passed entry freshness but failed `aliasBindings` before launch:
retained Python3/basename/dirname/uname stat proofs still described older host
package identities. Its failed receipt has no admission field; the ordinary
verifier correctly did not produce qualification. No observed PIDs, gate release,
pending receipt or decoder output existed. Independent failed-admission handback
in66.417seconds proved twice exact unit/cgroup/helper absence and unchanged
source/native baseline. Evidence `camera-decoder211-failed-admission-handback.json`
is `qualified=false`; never rewrite/promote the failed receipt or rerun211.

Fresh49 fixes the incomplete source-preparation closure, not the guard:
all alias-map and retained shell/Python/helper identity surfaces are now checked
before publication. Explicit new bindings cover the installed package-mtree-
verified Python3.14.10-1 interpreter and coreutils9.12-3 helpers; package checks
reported3199/444 files and zero alterations. Both hashes and relevant stat proofs
are pinned, with every other controller guard unchanged. A new compatible release
is mandatory. Its decode scope remains original54+8 only.

## Historical lifecycle01 and failed41 snapshot

**Previously installed: canonical27235, internal revision `lifecycle01`**, exact APK
`52e337a3d73dd833164edb0ceef0a21d1d0d26edad5256a08f6ff9c1d58854e6`.
Qualified Java compile35, full117-class test40 (`OK (988 tests)`), package36
and independent inspector41 each have actual caller/client/service0, mandatory
final guards, matching emitted finalization and full independent retirement.
All15 packaged native entries still match native31/source/merged/stripped
proofs, ZIP CRC and notices. Two optional C++ strip forms remain absent; the
AAR's merged x86/x86_64 archive libraries are not packaged. Neither is silently
counted as a packaged native entry. Current normal-generated native baseline:
**150files/119842453bytes**. Package36 normally refreshed both configure
fingerprints and timing records; no manual invalidation/restoration occurred.

On2026-11-10 at10:10 the user explicitly authorized all required work on this
test phone, including the five temporary-package removals. Fresh scoped collision
responses, exact device/boot/UID/signer checks and idle camera/audio/call/process
checks preceded data operations. All six current package data sets were preserved
and readback-verified: canonical379 records/23839096098bytes and legacy
16/22/0/54/0 noncache private records. All18 package-specific external-storage
roots contained no files. The fresh comparison found11 unique legacy files,
43472bytes, including six original preference XMLs with34 conflicting entries.
They were created exclusively under inactive `files/PreservedImports` paths,
never applied over active canonical settings, and read back exactly.

All five test packages were then uninstalled for user0, with absence verified.
The canonical package, exact APK/signer, UID10194 and all six permission entries
remained unchanged. Full post-removal verification matched all390 canonical
records, including all379 originals and the11 additions. Launcher resolution
returns only the canonical camera plus separate gallery. No camera/audio writer
was active, no new APK was installed and no OS/radio setting was changed.
Latest preservation:
`/mnt/code/copilot-preserved/PhotonCamera/device-data-20261110-retire01-postimport/manifest.json`.
Evidence: `camera-test-retirement-final-verification.json` and
`camera-test-retirement-launcher-resolution.json`. Gate22 is complete for this
exact user0 retirement; the backlog is11 bounded complete/12 gated/1 active.
The factual documentation refresh makes unspent compile190/decoder191 source-stale.
The host owner was told not to release190; prepare and qualify distinct
source-current bindings before requesting a compatible host window. No spent
receipt, generated output, resource floor or process predicate may be rewritten
or weakened. Phone consent does not release the separately held host build lane.

The later compile41/artifact194 received one distinct<=240second host window
and ran exactly once. Raw Gradle completed the app/regression Java compilation
successfully in44seconds, with raw client/service0; the actual outer caller
returned1 because `observation-freezer-owned-unit-binding-failed` aborted the
strict monitor. It remains FAILED/UNQUALIFIED, not a qualified compile. All
mandatory final guards passed and the150file/119842453byte native baseline
matched. Independent handback
`native-build-41-handback.json`
(`6630db545c28763aee47566a6061a42f561ce13e3b58565984b7609931eb7736`)
confirmed full unit/cgroup/observed-PID retirement and unchanged source within
75.090seconds of the original anchor. The host owner received actual handback;
the next SettingsComponentTests allocation has priority, not an automatic retry.

A complete-entrypoint synthetic reproduction demonstrates a bound gate
terminating between the initial retirement check and the binding check.
The retained real receipt does not identify which operand failed, so this is
a demonstrated race and leading explanation, not a retrospectively proved
real diagnosis. The maintained correction waits at most2seconds, within the
original deadline, only after the bound gate pidfd is terminal. It retains
twice-terminal unit, absent exact cgroup and absent every observed PID proof;
foreign/failed/reanimated unit states, unreadable identities and observed
control drift still fail. No snapshot failure becomes accepted identity.
Compile41/194 stays spent; unspent195 is now source-stale. A fresh Java43
must use qualified native36, not failed41, as its baseline. No actual990-test
suite, new package, decoder45 or phone update has occurred.

The original signer, UID10194, all six grants and all373 preinstall data/media
hashes passed before and after this in-place update. Preservation:
`/mnt/code/copilot-preserved/PhotonCamera/device-data-27235-postapv/manifest.json`.
The original27235 APK (`057e29ad...`) had already passed three ordinary
launches in one task455 without the reproduced configuration error. Its actual
APV normal02 produced53 frames; Home01 failed on an unmatched retiring tail.
That failed evidence remains unchanged. Revision `lifecycle01` cancels only
unmatched/unencoded frames after metadata admission closes; exact queued
results still encode, live misses still fail, empty recordings still fail.
Test39 genuinely failed one paused-Robolectric-clock assertion; after explicitly
advancing the test clock, fresh compile35/test40 qualified. No failed receipt
was rewritten or promoted.

Installed-revision Home02 produced7 frames and normal03 produced52, both
without APV/runtime exceptions, releasing camera/audio, restoring all seven
original preference bytes and ending at thermal0. Both observed
`cancelledAtRetirement=0`; these real runs did not exercise the cancellation
branch. Its regression exercises the actual writer/retirement boundary.
Independent real-output decoding has subsequently qualified as recorded below.
Real optical precision, fixed30fps and app/GPU memory remain unfinished;
the observed original53-frame timeline was about22.52fps,
not native30 acceptance. `apv720` remains internal and unadvertised.

Invalid01 exposed a further real recovery bug: strict fixed30 configuration
rejection left the shutter showing "Stop recording". Retained logs show the
asynchronous start failure and preview reconstruction; the controller can
skip flag reset when its owner already finished retirement. `retireRawCapture`
now resets controller flags even for an already-retired owner; a new regression
also checks fresh admission and rejection of the old owner's late failure.
**This newest correction/test has raw compile41 evidence only; guarded
qualification, application testing and deployment remain unfinished.**
The failed invalid01 observer still restored every original preference,
released ownership and slept the phone. Preserve its logs and both new
recordings before another update. No own host workload remains at this point.
Fresh compile37 was then denied before launch by an actual concurrent Jelly
Gradle build. Its caller1/no emitted completion/no resume and failed receipt
remain unchanged; the ordinary handback verifier cannot qualify this
pre-admission failure. A separate bounded read-only follow-up found the exact
requested unit absent twice, with no observed camera PID/tree. It does not
promote false retirement defaults or qualify37. Native/source bookends remain
unchanged. All379 current user-data files, including Home02/normal03 output,
are now preserved in `device-data-27235-postlifecycle01`. Coordinate a fresh
distinct compilation after the competing build retires; do not stop it or
weaken the tool-conflict guard.
The Jelly owner later confirmed its exact unit/cgroup/PIDs retired. Fresh39
then separately failed the initial24GiB RAM floor:25263026176 available bytes,
below25769803776 required. Again, no launch/resume or emitted completion;
failure occurred before source/native/tool preflight, so its false defaults
are not evidence of input drift or retirement. A later read showed34931136KiB
available. Preserve both failed admissions;41 retained the same
resource floor and report this assertion explicitly, not relax it.
Fresh41/artifact166 passed the complete source-only fake matrix but was held
before runtime: the OS coordinator identified an independently authorized
active radio/Settings full-platform build with Java phases. Jelly's retired
tree is not global host-idle proof. At that point no41 launch had occurred; coordinate a genuine
host interval after the existing build naturally retires, and refresh the
exact source freeze before release. Do not pause/kill it, lower floors or
broaden process predicates. Independent real-recording APV/FLAC decode is
being prepared through the same maintained helper/controller, not yet run.
Retained normal03's52 frames measure22.0889fps:33 source gaps are33.46ms and
18 are66.92ms; median encoded-output log spacing is43ms. This does not identify
the responsible phase or prove all sensor arrivals. Source-only diagnostics
now log CPU wall times for queue/metadata wait and upload/setup, color/surface
submission and codec drain, plus separate admission-drop counters at retirement.
The existing real saver/queue regression now checks the full-queue counter.
No buffering, codec synchronization, source timestamps or memory cap changed.
These diagnostics and the rejection fix later shared the raw successful
compile41, but remain unqualified/undelivered;
later `lifecycle02` observer acceptance requires matching per-frame timing
records, not an assumed bottleneck. Retained graphics/PSS measurements are
whole-process observations, not proof of the additional128MiB allocation gate.
Source inspection also found APV inheriting the16-slot RAW ImageReader
capacity despite its two-image writer admission bound. The APV-only policy
now uses that shared two-image bound plus one callback acquisition slot for
both readers; MCRAW/DNG/ZIP retain16. A controller regression checks this
policy, and a runtime log exposes both actual reader capacities. This change
has only raw compile41 evidence, remains undelivered and is not proof of total HAL/GPU allocation or
the additional128MiB gate. Earlier prepared controllers178/180 are now
source-stale and must not execute; refresh exact freezes before host release.
The later decoder-only release ran fresh artifact189/stage44, not stale185.
Actual caller/client/service0, mandatory unchanged guards, matching emitted
completion and independent full unit/cgroup/PID retirement qualified within
9.526seconds; all source/input bookends and the150file/119842453byte native
baseline matched. The interval was promptly handed back for platform resume.
It did not reserve compilation, regression, packaging or device work.

Independent FFmpeg decoding now verifies all59 real7/52 APV frames as
`yuv422p10le`, with exact90kHz packet/decoded-frame timestamp lists, plus
23 FLAC blocks totaling129600 stereo sample frames. The streaming FLAC header's
unknown total/MD5 fields do not indicate empty audio. Actual audio durations
are0.28/2.42seconds; common-origin AV synchronization is not established by
separate streams that each start at zero. Gyro139/997 finite monotonic records
span the final video frames but begin20.75/27.52ms after the first frame.
Container timing exactly matches Android16 reference muxer rounding/coalescing,
including normal03's one-tick mdhd/stts difference; this is not proof of
vendor binary identity. Default FFmpeg autorotation produced720x1280 display
hashes from1280x720 coded pictures. Do not treat those hashes as untransformed
coded-domain precision evidence; the maintained next decode must disable
autorotation while retaining the explicit1/90000 framehash clock.

Evidence: `apv-helper-compile-44-handback.json`,
`camera-27235-apv-independent-decoded.json`,
`camera-apv-retained-clock-reconciliation.json`. New documentation requires
a fresh compilation freeze;184 is now source-stale. All562 ELF members of
the13 prebuilt archives also have matching architecture/compiler-comment
and hash-bookend observations. Halide objects identify clang21.1.1 and
ncnn/glslang identify Android clang18.0.2; exact producer revisions/options
and complete transitive license closure remain missing.
The24-item reconciliation is now11 bounded complete/12 gated/1 active,
not whole-backlog completion.

### Historical27234 acceptance

Canonical27234 was packaged, independently inspected and installed in place.
The original signer, UID10194, permission grants and all360 preinstall data
hashes were retained before first launch. APK SHA256:
`4b5b51fa0dff555679443b3c828bc076ca39e90bf935a67166842aa781ab65e8`.
All15 native entries, ZIP CRC and packaged notice bytes match their sources.
Packaging18 and independent inspector20 qualified with actual caller/service/
client0, mandatory guards and full retirement. Packaging17 remains failed,
despite command0: its strict output parser did not recognize systemd's
documented optional invocation-ID suffix. The source correction accepts only
the exact owned singleton unit, optionally followed by32 lowercase hex digits;
all process identity/environment predicates remain unchanged.
Packaging18 left150files/119875833bytes. The latest authoritative normal-
generated baseline was **150files/119842171bytes** after qualified package32
below, unchanged after inspector38. All41 declared native objects/shared
outputs were produced through qualified native31. The earlier25-surviving/
16-absent state belonged to configure25, not the current tree. No old tree was
restored and no user data was touched.

Actual27234 normal RAW Stop produced `VID_20261109_231714.mcraw`:
71/71 exact metadata matches including the final frame, matching PCM/gyro
indexes/footer and a2.342317-second frame timeline. The stale REC badge is absent
both after Stop and after late stats. An initial observer failed before launch
because of ADB date quoting; later restore/task observers failed on panel state
and Android16's double-space `Hist` format. Their failed receipts remain;
independent follow-up restored every original preference hash and verified three
ordinary launches reused task454/one CameraActivity without configuration error.
Only canonical camera and separate gallery launcher entries remain. Home/sleep
released camera/microphone and left the phone Dozing at sampled thermal0.
All364 current data/media files are now preserved and verified in
`device-data-27234-release`; all seven original preference-file hashes match
preinstall. Further acceptance is below. The24-item register now has10 bounded
complete items,13 genuinely gated items and active unfinished RAW-derived APV
camera-backend work; no whole-backlog completion is claimed.

### Historical initial27235 candidate assembly

At this stage candidate27235 was packaged and independently inspected, not installed.
Configure30 qualified both original ABIs; native31 produced all41 declared
ELF outputs with both actual graphs selecting27235; package32 completed all76
tasks. Each had caller/client/service0, mandatory guards, matching emitted
completion and independent full retirement. APK SHA256:
`057e29ad6567c19cdfcdc9b08eb097b41e0f90c5f42463d0f81152010182ffa4`.
Independent inspector37 returned raw0 but failed its freeze command and
remains unqualified; no receipt was rewritten. The maintained correction
handles only `CalledProcessError` from the exact freeze call when the existing
bound-pidfd, absent-known-cgroup/known-PIDs and twice-inactive-owned-unit proof
independently establishes payload retirement. A live or unproved instance
still denies; no failed identity snapshot, retry, cached environment or grace
is accepted. All57 complete inspector-entrypoint cases passed, including
live-root, remaining-cgroup/PID and active/failed-unit counterexamples.
Fresh inspector38 qualified with actual caller/client/service0, matching
completion, all inputs unchanged and independent full retirement within
8.277seconds. Independent ZIP inspection verified the original signer,
canonical27235, both ABIs,15 exact native entries with current source/strip
proofs, ZIP CRC and byte-exact notices. Camera/GPU/output acceptance remains
unfinished. A fresh read-only handset census found installed27234, idle
calls, no camera clients, audio Inputs(0), no Photon writers and Dozing.
All364 current user-data files and their preserved objects were independently
verified again in `device-data-27235-preinstall`; this is not permission to
interrupt another session's handset work.

The missing native HAL422 stream is not a blanket blocker for implementing
a RAW-derived route. Candidate source now connects `RawApvEncoder` and
`RawVideoColorTransform` through the canonical `RawVideoProcessor` and the
existing capture-result, ownership, Stop and FLAC/gyro sidecar lifecycle.
The internal `apv720` container is not advertised in either output chooser.
It requires Android16's exact software APV42210 encoder,720p30, unbinned
RAW_SENSOR and exact per-image capture results. It rejects missing per-frame
white balance/color transforms, unsupported CFA/crops/geometry and non-direct
or shifted plane buffers. No420 or cached-result substitute is admitted.
Dynamic black/white levels, or documented static sensor levels, are retained
in floating-point normalization, Bayer demosaic, color correction and BT.709
OETF until the RGB10_A2 codec window. Two held images are capped at24MiB
each; codec/process/GPU memory still needs real measurement. The process-wide
canonical EGL display is shared, not terminated by this writer's retirement.

Production/test Java compiled after correcting the test fixture's non-static
settings accessor. Native19 remains a failed compiler attempt;20 returned
command0 but incorrectly required a deleted historical APK in its
packaging-derived output guard. The compile-only guard now claims only declared
classes and existing native ELF outputs. Fresh21 passed source/task/output
guards, but its exact freeze command failed during service retirement; it
remains failed/unqualified, with full independent retirement. None of those
receipts was rewritten or promoted.

Fresh helper35 independently pinned the retained classpath/resources and passed
98 combined RAW/APV regressions. Helper36 ran all117 canonical app test classes,
reporting JUnit `OK (986 tests)`, zero failures, with existing assumption gates
retained. Both had actual caller/service/client0, mandatory guards, matching
completion and full independent retirement;36 finished within148.453seconds.
These are real host integration results, not camera/GPU acceptance.

Earlier, candidate27235 was selected in source but not packaged or installed.
Read-only inspection found both then-retained native Ninja graphs still defined
VERSION_BUILD27232, despite installed Java27234. CMake now explicitly tracks
`version.properties` for reconfiguration. A fresh bounded configure and native
rebuild must reconcile actual version defines before another package; no
historical binary/version acceptance is invented. Configure-only22 then denied
the real `:app:preBuild` prerequisite before its intended configure tasks;
it was stopped only through its owned unit (client143/caller1). Inputs and all
native output hashes remained unchanged; independent full retirement passed.
It remains spent/failed. A distinct scope must include exactly the
`preBuild`/`preManualPhotoBuild` prerequisites already present in the retained
native04 graph, not broaden compilation or packaging permissions.
Fresh23 admitted those prerequisites but rejected the actual exact NDK CXX
`-print-resource-dir` query. Integrated project dispatch shadows the existing
native resource-query predicate.23 remains failed (client255/caller1), with
owned stop/kill and full independently verified retirement. Normal AGP removed
one old configure fingerprint and refreshed its log; the authoritative
149files/119873604bytes baseline is retained, not restored. All native objects
and shared outputs are byte-identical. The maintained correction routes only
that exact CXX query at the canonical app cwd to its existing native predicate,
before generic project dispatch, with unchanged identity/environment/reread.
It is not a project-compilation allowance or retroactive23 qualification.
Configure24 passed all67 full-entrypoint fake cases after correcting simulated
cgroup membership to include the third process. Its real run then denied
Java17's `jspawnhelper` before any configure task (client255/caller1,
owned stop/kill). Independent retirement and all input/native bookends passed
within17.329seconds;149files/119873604bytes is unchanged.
No helper-protocol or arbitrary Java-child allowance was added. The next
bounded alternative explicitly selects OpenJDK17's supported Linux `FORK`
process-launch backend through its exact inherited JAVA_TOOL_OPTIONS, with
module/libjava/release bytes pinned. All existing process predicates, literal
stopped launcher and resource caps remain unchanged. FORK may fail with ENOMEM
under memory/overcommit pressure; no fallback, sampling guarantee or successful
configuration is inferred from source or fake tests.
That distinct alternative was exercised as configure25, not accepted as a fix.
All70 complete-entrypoint fake cases passed, including denial of missing/
foreign FORK options and the original jspawnhelper. Its real run then observed
a live Java child with its parent's daemon argv and `comm=Exec process`;
the exact single-daemon identity rejected it. The retained PID/parent records
are consistent with the documented pre-exec fork path, but do not establish its
future executable/argv. No grace, cached identity, helper or fork-child role
was admitted.25 remains failed: client255/caller1, owned stop/kill,
all source/input bookends matching and independently complete retirement within
30.662seconds. The generated tree changed during the attempted configuration:
58 files disappeared, including16 old arm64 objects and configure metadata.
All25 remaining declared native outputs are byte-identical.
The authoritative91files/110958845bytes inventory is preserved exactly;
do not reconstruct149 files or claim successful native version reconciliation.
The host build is currently blocked on a process-start observation design that
can establish an admissible role without relaxing live identity predicates.
The default POSIX_SPAWN helper and the explicit FORK alternative both have
retained concrete failures; changing the backend alone is not sufficient.
A future configure scope also needs explicit absent-output bookends for the
new partial baseline, not the obsolete requirement that all41 outputs exist.
No new runtime scope or executable role is prepared or automatically retried.
Subsequent source/controller work added a fully readable inherited-daemon-image
role, not an unreadable-identity fallback. Its direct exact daemon parent,
copied executable/argv/cwd/UID/cgroup/environment, ordering and independent
parent/child rereads are mandatory.89 full-entrypoint fake cases passed;
configure26 then reached a canonical compiler-ID command but exposed a second
project-dispatch shadowing defect. It remains failed with full retirement and
matching inputs, leaving94files/110984274bytes.
Configure-only now routes through the unchanged exact native producer rather
than project compilation dispatch.112 complete cases cover both-ABI C/CXX
compiler-ID, ABI and working checks, bound Ninja/link shells, source/rule
drift, foreign sources/objects/outputs and all prior negatives. An inspection
failure now persists explicit unknown output closure and a failed receipt,
not an empty success-shaped list or a missing final receipt.
Real27 instead denied CMake's exact `/bin/sh -c "/usr/bin/uname -m  2>&1"`
host query. It remains failed (client255/caller1), with full independent
retirement and unchanged source/input bookends within29.642seconds. Its
91files/110958972bytes inventory is current; no manual cleanup/restore occurred.
The installed CMakeDetermineSystem module proves Linux's exact uname -m/-r
queries. A maintained narrow role binds those two forms to a directly
revalidated canonical CMake parent, optionally through one exact query shell,
at app cwd. Module/uname bytes and /bin/sh alias are pinned. Foreign commands,
flags, cwd, parents, environment and reread changes remain denied.
The full127-case entrypoint matrix passed after correcting the fake filesystem's
directory-symlink model and an unreachable query-process fixture. Real28 then
observed canonical CMake in its exact arm64 CMakeTmp directory, with the
standard generated CMakeLists and installed C compiler-ABI source. Its guard
required build.ninja before CMake had generated it, so it failed closed
(client255/caller1, owned stop/kill). Independent full retirement and every
source/input bookend passed within30.847seconds. No finalization-success line
was emitted; the failed receipt/completion is not qualified. The new
100files/111029101bytes baseline is retained, never restored. The next
source correction must bind the exact generation-phase CMakeLists/source/flags
independently, while retaining full Ninja/rule proof before any native compiler
or linker action. No unreadable identity or arbitrary CMakeTmp prefix is admitted.
The maintained source binder now handles generation separately from the native
producer's mandatory complete Ninja/rule proof. All153 integrated cases passed,
including16 both-ABI C/CXX ABI/working stable/cross-cwd positives and explicit
source/flags/instruction/drift/unreadable/premature-compiler negatives.
Real29 progressed to the standard arm64 C++ ABI ld.lld command and denied its
previously unadmitted `-Bstatic -lc++ -Bdynamic` sequence. It remains failed:
client255/caller1, owned stop/kill, no emitted success completion, independent
full retirement and matching source/input bookends within31.549seconds.
The new110files/111083448bytes baseline is authoritative. The next narrow
correction admits only one exact triple in a source/rule-bound C++ probe linker,
not arbitrary static flags or compiler/project actions. Installed both-ABI
libc++.a scripts and their selected libc++_static/libc++abi archives are pinned.
Configure30 qualified after166 complete-entrypoint cases: both actual ABI
metadata sets, VERSION_BUILD27235 graphs, compiler/cache/profile/platform26/
NDK27/Debug/direct-Ninja-j2/rule/import/OpenMP/task and nonproject-output
closures passed. Actual client/service/caller0, singleton normal service,
no interventions, exact emitted completion and independent full retirement
were confirmed within21.085seconds. All input/source guards match.
The132files/111332829bytes baseline is current;28/29 remain failed.
Next is an exact native compilation scope. Every current54 driver/shell record
must match the prior pinned producer except the four27232-to27235 macro tokens,
with unchanged source proofs, fresh actual graph hashes and inherited exact
internal argv. No compiler diagnostic query or historical workload is executed
to construct that manifest.
Native31 qualified after67 integrated build-stage cases, including exact
both-ABI compiler/internal/link-driver/link-shell/linker positives and
old-version/source/argv/cwd/exported-command negatives. All54 current driver/
shell records matched the prior producer with only four literal version-token
changes; no compiler diagnostic process was launched. Actual caller/client/
service0, mandatory guards and matching completion/full independent retirement
passed within29.379seconds. All41 declared native ELF outputs are restored by
normal compilation, not copied from an older tree. The new150files/
119845116bytes baseline is authoritative. Canonical Java/resources/package
and independent APK inspection remain unfinished before any handset update.
The configure-only output model keeps13 shared libraries mandatory and unchanged;
12 already-existing stale armeabi objects may disappear during normal
configuration but cannot change, and16 already-absent arm64 objects cannot
reappear. This permits no project compilation or manual invalidation.
Actual camera output, precision/color,
timing/throughput, normal/lifecycle Stop, partial-start failure and ownership
recovery still require qualification before exposing a recording choice.
Installed27234 and its364 preserved data/media files are unchanged.

### 27234 final bounded release reconciliation

The canonical independent MCRAW decoder verified1092 retained frames from four
recordings in qualified helper24. Qualified helper25 then decoded all65 frames
of lifecycle-ended `VID_20261109_234557.mcraw`, including matching PCM/gyro indexes
and footer. Independent metadata inspection has65/65 exact sensor-result
matches, including its final frame. Normal-stop83/83 on27233 and71/71 on27234
remain separate actual results. Historical27232's two unmatched final frames
were not retroactively corrected. The original lifecycle observer failed on
an actual non-UTF8 system-log byte; byte-preserved log, container, metadata,
decoder and retirement/restoration follow-up support bounded acceptance, not
the failed observer or all possible callback interleavings.

Fresh helper28/controller96 ran all115 canonical compiled app test classes:
JUnit `OK (973 tests)`, zero failures, with existing descriptor-variant
assumption gates retained. Actual caller/service/client0, final guards,
matching completion and full retirement qualified within147.874seconds.
Attempts26/27 remain failed offline SDK-resolution runs. A pinned properties
map references existing cached API26/28/33/35 jars without downloading,
copying binaries, changing tests or removing coverage.

Actual27234 normal Stop produced the one-minute encoded recording
`VID_20261110_001016_1142390843766874325.mp4`,374019503bytes/SHA256
`e697aa45836df6e4cf53fc5870c74e1724eb72308af586e5dcd398226982b53f`.
Independent qualified helpers31/32/33 decoded1000/1000/941 HEVC7680x4320
8-bit420 frames, and helper34 decoded2797 stereo AAC frames/2864128 samples per
channel. Concatenated decoded timestamps equal the complete ordered source
packet lists, with no omissions or duplicates. Video duration59.607344seconds,
audio59.669333seconds, observed cadence49.339fps and maximum video timestamp
gap0.040366seconds are measured output, not exact50fps/native-sensor proof.
Full decode attempts29/30 exceeded the180-second service limit and remain
failed/unqualified with complete retirement. The successful exact keyframe
partitions preserved every limit and streamed data-hash bookend; no timeout
extension or spent-window retry was used.

During recording, six samples have thermal0, battery27.8-27.9C and application
PSS557776-575888KiB; after Home PSS446952KiB. Six subsequent real
launch/Fn/Home/sleep cycles released camera/microphone each time, with
after-Home PSS418257-420215KiB. Android reported first launch596ms and later
68-78ms; those are Activity timings, not sharp-preview readiness. The fresh
final preview still has no detail/upright/face/distant target, so optical timing
and the other optical feature gates remain genuinely blocked. Home/sleep left
the phone Dozing; no user settings or capture data were removed.

Final installed APK bytes were independently streamed and matched27234's
expected hash before disposable cleanup. Exactly that deployed host APK and
eight consumed helper22/23 object/executable files were removed
(72083030bytes); no binary backup was made. Their source and receipts remain,
but historical frozen invocations that require removed binaries are not
ready-to-run. All150 native generated files/119875833bytes were independently
rechecked unchanged. Do not invalidate them or delete recordings, preservation
objects or installed test-package data. Explicit package removal/migration
confirmation remains a separate gate.

### Historical27233 delivery and RAW checks

Canonical27233 is installed with the original signer, UID10194, permission
grants and all359 preinstall data hashes unchanged before first launch.
The new3x normal-shutter RAW recording `VID_20261109_223726.mcraw` has83/83
exact metadata matches, including its final frame, approximately29.9fps,
24 PCM chunks and1184 gyro samples. Item boundaries/indexes/footer match;
this is not pixel decoding. All360 post-test data files are preserved and
hash-verified. The user's encoded Video8K50/3x preferences were restored;
private preference hashes match their pre-RAW values. Camera/microphone clients
are empty, sampled thermal0 and the phone is Dozing.

The duplicate-launch/startup investigation reproduced the actual configuration
failure in obsolete `videotest`27212: camera6 `endConfigure` returns
`Function not implemented (-38)` repeatedly. Canonical27233 excludes depth-only
lenses and started normally five times, reusing task452 and one CameraActivity.
Its exact reported toast wording was not captured; do not claim every possible
startup failure is disproved. Android denied individual component changes
without changing either component. The normal user-level package-disable API
then reversibly disabled only `com.particlesdevs.photoncamera.videotest`.
Its installed package and all54 private data files remain intact and verified.
Only canonical camera and separate gallery launcher entries remain; the final
two real ordinary starts passed without a configuration error. Other legacy
package removal/migration gates remain separate, not silently completed.

The normal RAW Stop check also exposed a stale red REC badge after the writer
had retired. Canonical UI source now hides it on RAW shutter Stop and rejects
queued/late stats across Stop, mode change or view destruction. Compilation16
qualified; helper19 ran85 RAW/UI regressions successfully, including four new
actual shutter/view integration cases. At this stage candidate27234 was not yet
packaged or installed; the current delivery is recorded above.
Source-only artifact79 failed the fake unit/receipt
binding check and was never launched; corrected immutable81 qualified.

### Historical27233 packaging and preparation

Next source candidate27233 adds normal RAW Stop sequence draining with a bounded
explicit-failure deadline, without fabricating missing metadata. Qualified
native12 refreshed canonical Java/tests and real unit-test resources; helper17
ran63 RAW regressions successfully with exact offline classpath/resource pins
and full retirement. Packaging15 and independent signer/manifest inspection18
subsequently qualified with the original signer. Candidate SHA256 is
`fc496e3ad6e0bc0d955ba2aca663fc6c64bdb488217d8b20461be9aee5a09ee2`.
It was not installed at that stage. The authoritative generated
baseline is150files/119875363bytes; the older value below is historical27232.
Native09/11 remain failed exact-task-closure attempts despite raw compiler0;
distinct10/12 qualified with the explicit runtime-jar selector.
The installed27232 evidence below is historical; fresh27233 results are above.

The user added two priorities: one camera launch entry rather than3–5, and a
configuration-error message on opening a camera. They are items23/24 in the
24-item register. Read-only evidence finds canonical and `videotest`
camera/gallery launcher entries, but the intended icon/window distinction
remains unconfirmed. Recent canonical logs do not retain the reported startup.
No app was removed/disabled, data cleared, active camera interrupted or error
hidden. Investigate the exact startup failure and coordinate launcher cleanup
with the existing data-preserving temporary-app retirement gate.

Canonical27232 is now genuinely built, independently verified and installed
in place with the original signer, UID10194, permission grants and all354
preinstall data hashes retained before launch. Both original native ABIs
(native04), Java/resources05, package07 and independent signature/badging15
qualified with actual service/client/caller0, mandatory guards and full
owned retirement. Exact-owned frozen observation resolved the former
post-release observation obstacle without accepting unreadable identities.
Failed packaging06 remains failed; package07 narrowly binds the actual
`llvm-strip`/`llvm-objcopy` alias and canonical app cwd.

The authoritative normal-generated native baseline is
**150files/119875140bytes**. APK SHA256:
`5f15940832b6948c3cc5ac5a25aeea8cb8a5ea2729569edf84cb57cc3ddc060d`.
All15 native entries and the limited-scope notice asset match their sources;
comprehensive prebuilt provenance/licensing remains unresolved.

Actual27232 RAW inspection verifies938 frames' item/index/footer structure:
869/870 lifecycle-stop and67/68 normal-stop frames have exact matching sensor
metadata, approximately29.9fps, stereo PCM and gyro. The final frame of each
alone retains an explicitly unmatched retirement fallback. This is a working
live metadata handoff, not complete final-frame accuracy or new pixel-decode
acceptance. The first capture ended through Home after accessibility-idle
observation failed; the second used live frame logs and normal shutter Stop.
Encoded Video8K50 was restored; camera clients are empty, the phone asleep
and sampled thermal0. All356 current data/media files have verified preserved
copies, including both new captures; no old data was deleted.

The24-item register remains authoritative: items2,3,13 and19 are
complete for their bounded demonstrated behavior; twenty remain unfinished
or behind genuine physical/vendor/provenance/removal gates. The backlog is
not complete. Current candidate regression reconciliation and final-frame
metadata are actionable, not a lingering build blocker.

### Historical pre-27232 execution status

The complete22-item stage register and actual renewed execution results are
in [CAMERA_BACKLOG.md](CAMERA_BACKLOG.md). Installed canonical27231 remains
unchanged; no new APK was delivered. Both-ABI configure10 qualified, but
three subsequent native builds stopped on unverifiable live process
observations despite an exercised instance-bound terminal alternative.
The authoritative normal-generated partial baseline is now
**116files/84673806bytes**, not configure10's99-file baseline or older trees.
All attempted owned units/PIDs/cgroups retired; no current build is running.

The corrected APV helper05 compile fully qualified. Actual synthetic ingress
then passed codec configuration but failed its exact P210 ImageWriter layout
predicate before any frame queue/encode. Additional diagnostic source could
not compile because helper06 denied a pre-gate environment observation
(zero pidfd resumes); that run remains failed. The exact failing image
properties and kernel access-control cause are not established. Do not
retry spent windows, accept unreadable live identity or claim a422 backend.

Subsequent source work corrected the pre-gate boundary: bounded status-only
readiness precedes mandatory stopped identity/environment reads; errors after
identity verification begins abort without retry. All previous nested
predicate ASTs are unchanged. Fresh helper07/controller27 qualified with real
service/client/caller0, matching finalization and full retirement within
5.643seconds; native outputs remain116files/84673806bytes. The post-release
native observation blocker is not fixed by this pre-gate correction.

The newly compiled diagnostic's ingress03 reports image1280x720 but public
format0/UNKNOWN; Android throws before exposing planes. Actual exit137,
zero-byte output, retired probe and sampled thermal0 are retained. This
identifies that attempt's exact failure, not the unrecorded ingress02 layout.
Public upstream format-mapping source supports further investigation but is
not proof of the handset binary. No new APK or APV backend has qualified.

Later autonomous work bypassed that mapping through exact RGB10_A2 EGL
ingress in the same diagnostic, now maintained under
`tools/diagnostics/CodecCapabilitiesProbe.java`. Helpers08/10 and independent
decoders09/11 all qualified with normal service/client/caller0 and full
retirement. Fresh ingress04/05 produced60 independently decoded1280x720
APV10-bit422 frames; adjacent-row chroma alternation survived. Framebuffer
readback verifies1024 exact input levels. The flat-patch decode has351
distinct center means and is explicitly lossy, not lossless precision
acceptance. This is a working synthetic input route, not a genuine422
camera route or installed-app backend. Native outputs remain
116files/84673806bytes and canonical27231 is unchanged.

A fresh real canonical preview still offers no usable optical reference.
Real RAW Video/Night/Motion/Unlimited pipelines also restored across verified
idle process death/cold launches; no capture was started. Original encoded
Video and every preference/media hash were restored; Home/sleep released the
camera/microphone and the phone is Dozing at sampled thermal0. All354
canonical data files are verified preserved, including old and new copies of
the only two app-generated log/profile changes. All five legacy packages'
noncache private data was separately preserved/verified; no package was
removed. Only the exact retired APV diagnostic binaries/empty synthetic output
were discarded, not native partial outputs or source/evidence.
The nineteen unfinished items and concrete gates remain explicit in the
register; the whole backlog is not complete.

## Autonomous backlog reconciliation after 27231

The renewed autonomous work is tracked item-by-item, including separate build,
runtime and deployment stages, in [CAMERA_BACKLOG.md](CAMERA_BACKLOG.md).

The user authorized autonomous camera implementation, testing and preserve-data
installation, but not Git commits or pushes. The canonical installed runtime
remains 27231, with the original signer and UID10194. The earlier follow-up
changed host tests only. A subsequent RAW metadata handoff change is now in
canonical source and has passed targeted host regressions, but has not been
packaged, handset-qualified or deployed; see below.
The entire backlog is **not complete**.

| Item | Implementation / integration | Real-application evidence and remaining gate | Deployment |
|---|---|---|---|
| Upright preview / touch mapping | Canonical renderer and touch fix | Pixel/transform regressions passed; no physical upright reference available | 27231 |
| Remember last mode | Canonical committed-mode persistence | Actual Photo/Video launches passed; Night/RAW persistence regressions passed | 27231 |
| Two mode families / A and manual dials | Canonical Photo/Video picker and shared reset | Actual MF dial and A reset passed; ownership rejection retained | 27231 |
| Continuous AF / video taps | Canonical mode-aware AF sequence and shared labels | Real recording taps/Stop passed; moving optical target unavailable | 27231 |
| AF zones | Canonical small/center/wide and gated multiple regions | Real small/wide Fn selection passed; optical per-lens accuracy unavailable | 27231 |
| Physical AF transition speed | Not implemented: vendor-control contract blocked | HAL descriptors, Camera2 and official CameraUnit investigated; software region cadence is not motor velocity | Not deployed |
| Face / eye subject AF | Canonical gated tracker | EIS/OIS-off 1x route admitted Face/Eye and response controls; no face in actual scene | 27231 |
| Manual / infinity focus | Canonical dials and backend ownership | Real MF/A passed; no distant reference for optical infinity/per-lens acceptance | 27231 |
| Fn / layout / rotation | Canonical controls and viewport | Actual portrait scrolling and host orientation tests passed; physical rotation unavailable | 27231 |
| Zoom / stabilization / physical lenses | Canonical lens and stabilization routes | Four rear JPEGs decoded; EIS/OIS off/on exercised and restored; no physical motion reference | 27231 |
| Night / common crop | Canonical Night merge and crop policy | Actual eight-frame burst merged and saved JPEG; handheld-motion/detail/ghosting acceptance blocked | 27231 |
| RAW / audio / gyro / retirement | Canonical MCRAW writer and owner; metadata handoff correction in progress | Normal/lifecycle Stop, 856 decoded frames, PCM/gyro indexes and retirement passed; all 83 normal-stop frames used unmatched startup metadata, so per-frame accuracy is unfinished | 27231; metadata correction not deployed |
| Foreground intervals | Canonical sequence ownership and recovery | Actual two-JPEG completion; controller rejection/recovery regressions passed | 27231 |
| Startup / pause / resume | Canonical lifecycle | Six actual launch/Fn/Home/sleep cycles, camera release and memory sampling passed; no 0.3-second sharp-preview claim | 27231 |
| Sustained / thermal / memory | Canonical recording path | Bounded one-minute 8K decode/thermal run passed; not hours-long or every-mode certification | 27231 |
| Genuine O-Log2 | Not implemented: vendor recipe/transfer contract blocked | Actual log tags exist, but supported enums/session recipe/color contract are unknown; HDR/Main10 is not O-Log2 | Not deployed |
| Preserved 4:2:2 video | Not implemented: native camera-input route blocked | All seven HAL maps lack YUV422/P210; software APV alternative characterized below | Not deployed |

The real rear preview shows only an occluded, featureless close surface. It has
no identifiable upright marker, face, near/far focus detail or moving target.
Remote UI input cannot uncover/reposition the handset or introduce those
references. These are concrete physical qualification blockers, not a generic
"not tested" label. Host/synthetic tests and HAL focus states cannot substitute
for those optical checks. Do not silently disable stabilization or claim
tracking/optical acceptance from merely enabling its controls.

### Additional real-output and lifecycle evidence

The actual MCRAW recordings are `VID_20261109_103224.mcraw` and
`VID_20261109_103942.mcraw`. The first contains 773 decoded frames over
25.725 seconds, 206 PCM chunks and 10,372 gyro samples; the second contains
83 frames over 2.732 seconds, 22 PCM chunks and 1,107 gyro samples. All frame,
audio and gyro index offsets/timestamps and both final footers matched.
The first recording ended through activity pause after the UI automation
incorrectly waited for an idle accessibility hierarchy during recording.
The helper was corrected to Stop at prevalidated shutter coordinates; the
second recording exercised normal shutter Stop and subsequent ownership.
Both original captures are retained.

Header/JSON-only inspection subsequently found `metadataMatched=false` in all
83 normal-stop frames and all 773 lifecycle-stop frames. Within each recording,
exposure, ISO, neutral point and metadata timestamp were the same recording-start
snapshot; the metadata timestamp was exactly 99,968,125 ns before frame zero.
This does not invalidate frame decoding,
indexes or finalization, but those checks did not establish per-frame metadata
accuracy. Actual RAW geometry is 4080x3064, rowStride8160, BGGR, black64/white1023.

The ordered writer previously looked up the exact sensor result only once,
immediately after encoding, although Camera2 results and RAW images arrive
asynchronously. Canonical source now uses a 250 ms absolute deadline anchored at
each frame's admission, on the existing bounded metadata map, with notification
on result arrival and retirement. Queued frames do not each start a new 250 ms
wait when the writer reaches them. It neither
holds a camera Image during the wait nor blocks the camera callback. Retirement
still closes result admission and preserves queued matches; missing results
remain explicitly unmatched startup fallbacks and now produce a warning.
New regressions cover late/exact versus unrelated metadata through the actual
RAW saver/encoder/writer boundary, queued deadline expiry and retirement while
waiting. All 48 selected host regressions passed: 23 RAW drain, six RAW start
and 19 continuous-capture admission cases, with zero failures/errors/skips.
These include all three new metadata cases and all 45 existing selected cases.
The first attempt exposed the expiry fixture's paused Robolectric monotonic
clock; explicitly advancing that clock and notifying with a nonmatching result
fixed the fixture without relaxing its one-second no-serialization assertion.
The final run took 34.953 seconds and peaked at 1724776448 bytes inside a verified
4 GiB hard / zero-swap / two-CPU cgroup, with 768 MiB Gradle and 1 GiB test heaps.
Both attempts' owned processes/cgroups retired; version/build configuration and
canonical source hashes were unchanged during execution. No native build,
APK assembly, device use or installation occurred. This is not a new full-suite
or handset qualification result.
This fixes a concrete ordering gap, not proof of the handset's actual cause:
callback routing, timestamp correspondence, sustained slot pressure and final
Stop behavior still require host regressions and a new canonical-app capture.

The existing `mediacinemaraw/test/roundtrip_test.cpp` now supports
`--inspect /path/to/recording.mcraw`, reusing its independent decoder with
bounded one-frame memory rather than loading a multi-gigabyte recording.
It checks frame geometry, metadata timestamps, PCM/gyro ordering, finite gyro
values, all indexes and finalization. Its 192 format and 264 Java-geometry
roundtrips passed, as did six explicit truncated/corrupt-file rejections.
The complete native roundtrip/geometry suite also passed under AddressSanitizer
and UndefinedBehaviorSanitizer, without a sanitizer finding.
Decoding a real frame establishes format validity, not optical quality or
pixel equality to an unavailable original sensor buffer.

Live heap inspection proved the retained RAW owner was RETIRED, with null
reader/finish/close callbacks and no static current owner. All recording,
writer, executor, held-image and pending-write state was idle. The retained
`mcrawAudioActive` value records that the finalized container had embedded
audio; it is not microphone ownership. Actual `FlacAudioRecorder` AudioRecord,
thread, sink, native context and output handles were all null/zero. No
production ownership guard was bypassed or reset to obtain this result.

An actual eight-frame Night capture completed all callbacks and seven merge
steps, saving `IMG_20261109_104617.jpg`, decoded at 3064x4080. This qualifies
the integrated multi-frame pipeline, not handheld-motion common-crop quality
against the featureless stationary scene.

The one-minute 7680x4320 HEVC Main / 8-bit 4:2:0 trial saved
`VID_20261109_104841_5804060869521902398.mp4`: 59.712 seconds including AAC,
2,986 video frames, about 50.034 fps by actual PTS, and maximum PTS gap
20.089 ms. All video/audio frames decoded. MP4 PTS and DTS are strictly
increasing. FFmpeg's default null-output time-base rounding emitted two
duplicate-output-DTS warnings; independent original packet inspection found
no duplicate or backward source timestamps. Thermal status remained zero
and battery temperature was 28.7-28.8 C during the bounded run.

Six real warm launch/Fn/Home/sleep cycles released every camera client.
Foreground PSS settled at 756,905-758,541 KiB after the first 837,453 KiB
sample, without monotonic growth across the six cycles. Those timings include
UI automation; they are not launch-to-sharp-preview measurements.

### Backend alternatives investigated

Read-only inspection covered all 1,503 HAL vendor descriptors and native
stream maps. `com.oplus.movie.log.enable` is a byte tag and
`com.oplus.log.video.mode` an integer tag; enumeration does not establish
legal values, required session/input configuration or the O-Log2 transfer and
color contract. No speculative vendor writes were attempted.
The [official CameraUnit interface](https://github.com/oppo/CameraUnit) and its
public feature/capability implementation do not document the missing O-Log2
recipe or physical AF-speed contract. Manual-distance interpolation changes
AF ownership; it is not an equivalent hardware-speed control.

Actual regular hardware AVC/HEVC encoders expose 4:2:0 inputs/profiles, not
AVC High422. Android 16's `c2.android.apv.encoder` does expose
APVProfile422_10 and P210, so "no 4:2:2 encoder exists" would be false. It is
software-only, max width/height 1920, and rejects 4K30 in its advertised
size/rate contract. All seven native HAL camera stream maps lack both
YUV_422_888 (39) and YCBCR_P210 (60); P010 (54) is 4:2:0, not 4:2:2.
Converting that camera input to APV would not recover lost chroma. A RAW
demosaic-to-APV alternative needs a separate real-time color/precision and
performance-qualified backend, not a switch in the existing MediaRecorder
Surface path. No upsampled 4:2:0 or RAW file is labelled as delivered 4:2:2.
See Android's [APV platform documentation](https://developer.android.com/about/versions/16/features#apv).

### RAW-to-APV ingress implementation in progress

The existing `runtime-followup-20261109/CodecCapabilitiesProbe.java` under the
preserved PhotonCamera evidence directory now has an explicit `--encode-p210`
diagnostic mode. Its ordinary, no-argument capability query is unchanged.
The new mode uses public `ImageWriter` P210 images feeding a MediaCodec encoder
Surface, not a 4:2:0 camera Surface. It checks the actual format, all three plane
strides/capacities and full-height chroma before submitting a native 10-bit luma
ramp with alternating chroma rows. It requires 30 encoded APV frames, increasing
timestamps and MP4/EOS completion, with exclusive creation of one scratch file,
a 16 MiB encoded-data bound, a three-second output-stall bound and a
30-second own-process watchdog. It does not open the camera or microphone.

This diagnostic compiled with Java17 and installed D8, but is **not
runtime-qualified** and is not an implemented camera backend. Public framework versions differ:
the ByteBuffer-backed MediaCodec `MediaImage` constructor inspected in
frameworks_base `22de88b7` rejects 2x1 chroma subsampling, even though newer
Codec2 buffer conversion and the APV encoder have P210 paths. Therefore codec
advertisement alone does not establish usable Java ingress. The public
ImageWriter alternative still needs actual allocation, encode, independent
decode and retirement qualification on this handset. Do not select an
upsampling fallback or expose this as a delivered recording option.

Calculated initial bounds, not measurements: 1280x720 P210 occupies
3,686,400 bytes per frame and requires about 105.47 MiB/s at 30 fps. A
98 Mbit/s encoded target is about 12.25 MB/s. A capped 4096x3072 RAW16 input
would occupy 24 MiB per frame and present 720 MiB/s of source data at 30 fps;
two RAW slots plus three P210 slots require about 58.55 MiB before scratch,
codec buffers and process overhead. The proposed app-managed additional
memory budget is 128 MiB; codec/process memory must be measured separately.
These are conservative bounds rather than measured real-time performance; the
preserved normal-stop recording's actual RAW geometry is given above.
Color processing must retain floating-point black/white normalization and
calibrated sensor color until final 10-bit BT.709 quantization, without an
8-bit or vertically subsampled intermediate. This is SDR, not O-Log2.

After explicit OLED handback, the bounded single-source host compile passed
with all pinned source/tool/SDK hashes matching. Javac took 1.340 seconds at
100624 KiB peak RSS; D8 8.10.9-dev took 1.604 seconds at 150848 KiB peak RSS.
The successful sequence used one CPU and 3.097 seconds, with 32494 bytes of
outputs/evidence. The missing host `time` utility was replaced by `wait4`
resource accounting without installation. D8's installed launcher needs
`-JXmx256m`, unlike javac's `-J-Xmx256m`; the initial failed version query
and corrected commands are retained with the resource receipt.
Exactly two generated classes and one DEX were hashed and removed. The unique
helper source and text evidence remain; the host slot was handed back.
The helper was subsequently hardened with an explicit software-only codec
identity guard and an exclusive scratch-creation receipt for safe cleanup.
That revision also compiled after explicit re-pinning: javac 1.316 seconds /
100492 KiB, D8 1.556 seconds / 150160 KiB, 2.874 seconds total on one CPU.
This granted no Gradle/native/app build, device execution, capture or install.
A fresh read-only handset census found no canonical process, active camera
client, current microphone client, call or known writer process, with the
display Dozing; that observation is not a reservation or future idle guarantee.
One separately admitted software-only synthetic episode then failed during
`MediaCodec.configure`, before any P210 image allocation or frame submission.
The exact probe's log reports the required I-frame interval was missing
(`BAD_VALUE`); RuntimeInit terminated the standalone probe after its uncaught
configuration exception. The receipted scratch file was empty, and independent
ffprobe correctly rejected its missing MP4 metadata. This is a probe
configuration defect, not evidence that P210 ingress is unsupported.
The required all-intra `KEY_I_FRAME_INTERVAL=0` is now corrected in the same
source, but that revision has not been recompiled or retried.

Exactly the owned device DEX/empty MP4/directory and host generated binaries
were hash-checked and removed. Final census showed no probe, canonical app,
camera, microphone, active playback, call or known writer, with thermal status
zero and the display still Dozing. No camera, microphone, activity, settings,
installation, root or shared-service operation occurred. The host/device slot
was handed back; any retry and RAW host-test/build/runtime qualification need
separate releases. Installed build27231 is unchanged.

### Native build and notice prerequisites (source only)

Canonical CMake no longer downloads four mutable upstream headers during
configuration. The existing `deps/tiny_dng_writer.h`, `technicallyflac.h`,
`archive.h` and `archive_entry.h` remain byte-identical in place, with explicit
ignore exceptions and one reused existence/SHA256 check that fails rather than
fetching or accepting different bytes. Eight anonymous metadata/raw requests
(236449 response bytes) matched all four frozen inputs to the exact immutable
upstream commit/path references beside their CMake checks. No replacement source
or cache copy was retained. Explicit missing/mismatched-input rejection has not
been executed. Native configuration subsequently completed as recorded below.

The normal main-assets file `third_party_native_notices.txt` contains all five
complete original notice blocks: TinyDNG and embedded lj92 MIT, technicallyflac's
grant/disclaimer, and both libarchive BSD notices, with immutable attribution.
Static comparisons match each source block exactly. Its scope is explicitly
these four headers, not comprehensive licensing of all native dependencies.
No packaging/UI/source-set hook was added. Actual candidate APK asset inclusion
and full-text equality still require verification.

`app/src/main/cpp/CMakeSettings.json` uses the installed AGP8.10.1 settings path,
not a Ninja wrapper or a compile/link-only pool. That AGP version selects
`android-gradle-plugin-predetermined-name` for each ABI/variant, reads adjacent
user settings before its defaults and selects the first matching profile.
The sole user profile specifies `buildCommandArgs=-j2` and explicitly inherits
`ndk`; it does not shadow the traditional base profile. AGP overlays it on that
base, retaining unspecified generator/toolchain/platform/build-type fields and
per-ABI environment values. This relies on the current AGP selection/overlay
semantics and must be reverified when changing AGP.

This alone is source-supported configuration, not observed Ninja concurrency.
The configuration milestone below verifies the selected profile, retained
toolchain/ABI inputs and actual per-ABI Ninja `-j2` arguments, but not project
compilation or measured concurrency.
One-worker and whole-cgroup CPU/memory limits remain necessary; configure-time
shader generation, compiler subprocesses and generated/custom/console rules
cannot be certified from a compile/link pool alone. Source inspection found all
16 declared native C++ inputs and 13 tracked project archives present, but did
not hash/scan those archives or prove their ELF architectures/ABI compatibility.
Both original ABI filters remain unchanged.

The existing `assembleDebug` graph-ready hook advances the persisted version
counter even with `--dry-run`; it is not a source-unchanged graph inspection.
The proposed `:app:packageDebug --dry-run` inspection remains unexecuted and
must check the version hash before and after. The counter remains27232 and the
installed package remains27231. No source-only prerequisite above constitutes
APK, signing, installation or corrected RAW recording acceptance.

### Qualified native configuration (2026-11-09)

The normal offline `:app:configureCMakeDebug[arm64-v8a]` and
`:app:configureCMakeDebug[armeabi-v7a]` tasks both completed in configure-only10.
The service and actual controller caller exited0 without a stop intervention.
The immutable receipt, matching emitted completion and independent compound
verification agree on this configuration-only milestone. All final mandatory
source/input/version/resource/ownership guards passed; no project object or
shared-library output was produced. Final owned unit, client, processes and
known cgroup were retired. Receipt preparation took11.45 seconds and the
additional handback readback finished36.25 seconds into the original240-second
budget. The generated baseline is99 files/753055 bytes, preserved in place.

The blockers were in the monitoring/controller path, not a held build lock.
The controller now diagnoses nested process-read failures without retrying an
unreadable environment or accepting incomplete identity. It admits CMake's
exact pinned `CC`/`CXX` exports and Bash's exact compiler-path `_` export only
in the applicable probe roles. It also distinguishes a disappearing owned
cgroup from a live error only with actual client0, exact retired unit state
and known-cgroup absence. The original configure06 permission denial remains
an unproved historical access failure; it is not retrospectively reclassified.

Actual AGP8.10.1 metadata records the selected profile in
`variant.cmakeSettingsConfiguration`, not
`cmake.effectiveConfiguration.name`. Resolved inheritance is empty; declared
`ndk` inheritance is checked separately against the frozen source profile,
actual NDK27/toolchain/module bindings and compiler records. Both ABIs have
Debug/platform26 cache entries, completed C/CXX ABI records, expected pointer
sizes/little-endian/implicit-link properties, native imports and project Ninja
rule classes; arm64 OpenMP configuration is present. Both generated aggregate
build commands directly invoke the installed Ninja with `-j2`, exact ABI
directory and `{LIST_OF_TARGETS_TO_BUILD}`. Library ABI/output mappings are
checked from actual generated metadata, without inventing absent per-library
build commands.

No app build, APK, installation, device operation or corrected RAW recording
is covered by this milestone. Version counter27232 and last recorded installed
package27231 remain unchanged. The source guards matched before this
documentation-only update; future workload bookends must include its new hash.

### Preservation and final device state

All original private preference values and types were compared with the
verified preflight objects and restored through normal UI controls, including
frame count1, main1x Video8K50, EIS/OIS on, Subject AF off, normal response,
legacy AF area and the original interval settings. No user media was removed.
The verified 354-file manifest is
`/mnt/code/copilot-preserved/PhotonCamera/device-data-20261109-followup-campaign/manifest.json`.
Objects are deduplicated; the earlier failed log-changing snapshot did not
invalidate the captures or the successful manifest. The preservation helper
now promotes copied content to its hash filename only after verification.

No signing identity, grants, package UID, device lock/timeout policy or other
app was changed. The idle canonical process was stopped only after live
ownership checks so its log could be snapshotted consistently. The phone is
asleep with no active camera client. No app build, binary backup, commit or
push was performed in this follow-up.

## Preserved development work

`5c877ee27cf0d07dd97a7d37c9a320f25a3b0951` preserves the combined camera
updates and foreground interval experiments: 64 existing source/documentation
paths, including the previously untracked interval and subject-focus classes and
regressions.

`8c7536358817baeb0c5a0d831a760a6e4e257983` preserves 87 portable inert
experimental source files plus their index and documentation under
`tools/experimental/host-watchdog`. These files are excluded from the Android
implementation by location and `.source` suffix, not runtime-qualified helpers.
Private path placeholders invalidate historical execution pins. Source104's
independent static review was interrupted by consolidation and was not run.

The canonical camera contains the combined manual-focus/infinity, autofocus,
Fn controls, preview/layout, RAW recording ownership, handheld Night/common-crop
and subject-AF source work. Later foreground interval work is also preserved in
that implementation. Their individual qualification limits remain in README;
preservation does not turn unstable or unbuilt features into accepted ones.

The checked camera source-text inventory from the frozen accepted 27225
snapshot has no authored files missing from the canonical checkout; generated
native-build headers and compiler-ID sources are not authored source and must
not be restored as features.

## Completed local history integration

All 235 reviewer and 61 Night dirty source files were committed before their
histories were integrated. The source worktrees became clean without overwriting
their files or deleting untracked source.

| Local commit | Purpose |
|---|---|
| `0c64282a65755a4fa8025c2c33463803b4570ce8` | Preserve the exact 235 reviewer source files |
| `2cbaa3f8dd3b144e33e6a2f9c604187eec078199` | Preserve the exact 61 Night source files |
| `dd93cf422442329be834e313cc04273ee3c948b7` | Actual two-parent reviewer integration |
| `9208e0a18b35b0c8aa00a0304fde80079abf928a` | Actual two-parent Night/manual/AF integration |

The second merge also makes `681766debc1748c511bbae16b1583a7c2fc82e32`
(manual PHOTO) and `2188fa09136e5ad5b48edee8d34b59b2a93271ed` (AF lifecycle)
reachable. The existing mode, performance and handheld-Night baseline
`b2eff821a858033515eb2700e7292befecc95225` was already an ancestor.

Actual merging exposed 31 reviewer conflict paths and 11 Night/release-parent
conflict paths. Two identical tuning resolutions reused by Git were independently
checked against canonical bytes; nine Night paths remained unresolved before
explicit reconciliation. This corrects the earlier informal 30/6 count: the
dirty-only inventory omitted release-parent overlaps and undercounted reviewer
paths. All conflicts are now resolved, with 51 older text variants and per-file
rationale in `tools/experimental/camera-history/{reviewer,night}-index.json`.
No blanket strategy-ours merge or older-tree replacement was used.

Inspection found no missing unique functional delta: existing infinity/manual
focus, one-shot/tagged AF, Night saver/result ownership, registration and common
crop already contain that work. The older alternatives would remove newer
subject/interval controls, RAW/gyro ownership, guarded UI transforms and tuning
repairs. Their exact bodies remain in inert `.source` history instead of
replacing current behavior. All active `app/` implementation, resource and
regression bytes remain identical to the newer pre-merge
`1ec1a30d968714d3c528a1f5e8d8e22766b915a2` tree; no retracted Fn clipping patch
was reapplied. This is source/history reconciliation, not new runtime acceptance.

Exact original private copies, patches, merge candidates and capture records
remain on the source disk at
`/mnt/code/copilot-preserved/PhotonCamera/consolidation-20261107`.

The remaining authored experiment-code recovery gap is closed in
`tools/experimental/host-watchdog/authored-history/code-index.json`. It maps
881 source/patch occurrences: all 646 original PF texts, 176 shallow cooperative
host/native antecedents, 43 Root ABI/host helpers and 16 reviewer native91/decoder
sources. After reusing existing and duplicate source bodies, 470 missing inert
portable bodies were added (7,823,380 bytes). This includes native91's six
C/header implementations and Root's ABI probe/worker/controller variants.
Imported SDK/dependency bodies, binaries, signing keys, media and raw execution
receipts were not collected.

The selected source/patch snapshots are now redundant for code recovery; Git
holds the portable logic and indexes its original hashes. Path normalization
invalidates old authority and execution bindings. This is not permission to
delete an entire mixed archive: unselected unique authored work, user data and
still-required provenance remain separate cleanup checks. Do not execute
archived operators or treat preserved source as runtime qualification.

## Runtime and cleanup boundary

The last handset observation documented in the current README is canonical
27224's bounded ordinary capture/MCRAW campaign. Accepted 27225 source and its
subject controls are a separate source/candidate milestone. The actual current
installed build, writer activity, permissions and phone state were not freshly
inspected during consolidation and remain unknown.

The coordinator's `/mnt/code/copilot-preserved/OPPO/HANDOFF.md` records a later
installed canonical 27225 with bounded rear-camera QA. Treat 27224 as the older
README observation, not the latest known installation. Neither historical
record establishes current phone state or qualifies the later interval source.

Continuation source inspection at `c261cb93` found an interval ownership leak
when manual still focus is rejected before submission. The canonical controller
now finishes that unsent interval ticket as failed; the real-controller
regression in `IntervalCaptureCallbackTest` covers PHOTO/NIGHT and subsequent
sequence admission. These source changes are committed locally, not a build/test
or handset pass. The unchanged-app-byte statement above describes consolidation,
before this follow-up. Build/test and device authorization gates remain in force.

No build, test, install, device operation, push, reset, git-clean, worktree
removal or session deletion was performed by this consolidation session. Build outputs
are disposable; media, settings, signing keys, data backups and unique source
are not. Session/artifact deletion is coordinator-owned and requires verified
preservation under the user's cleanup condition. This source task performs no
deletion; the coordinator retains removal ownership.

For the next coding session: inspect current clean/dirty state and confirm the
integrated ancestry before cleanup. The supplied local camera histories are now
integrated; do not replay old alternatives over later interval/27225 fixes.
Run the combined canonical build and focused regressions only after the
disk-cleanup gate permits that workload. Handset
qualification and any separate host-bootstrap execution need their own
authorization. Do not fabricate a host qualification record, relax camera
ownership/retirement gates, infer O-Log2 from Main10/HDR, or promote advertised
sensor modes to demonstrated runtime support.

## Canonical 27226 build and preserve-data update

The user explicitly cleared the camera build/test hold on 2026-11-08 and
authorized installation, without build backups. Canonical debug 27226 (0.97)
was built from `dev` at `b9e753f51b99ee8f9546cf53bf114b8dbaaad7c4`
using normal Gradle/AGP+CMake for arm64-v8a and armeabi-v7a. The preceding
same-source build passed 99 focused regressions with zero failures/errors/skips,
including the PHOTO/NIGHT invalid-manual-focus interval regression. The next
build changed only the version identity; existing Gradle auto-increment leaves
`app/version.properties` at the next build number, 27227.

The connected handset was PMA110, serial `3B164H00N0900000`, with canonical
27225 and UID 10194 before the update. Installed and candidate signer SHA256
both matched `255cb09eaddd26a9cc680786e4985372cf24d0e54bb120fc44d48f3273ff3956`.
A read-only live heap inspection confirmed the RAW process owner was null,
all retained RAW processors had no writer/encoder, held images, pending writes
or recording/audio activity, and the controller had no device/session,
recording attempt, burst or processing. A repeated inspection passed immediately
before stopping the idle process. The diagnostic heap was removed afterward.

Verified user-data preservation reused existing content objects and saved only
missing data, not APK/build backups. The manifest is
`/mnt/code/copilot-preserved/PhotonCamera/device-data-20261108-27226/manifest.json`.
All 339 checked private settings/data and shared media files retained their
hashes after `adb install -r`, before launch. UID 10194 is unchanged. Installed
APK SHA256 is
`e8f0d57a2abeccd26610a72706a5c1b9087868a4fecefedf061d4c3e5fd4566e`;
streaming readback matched the candidate exactly.

A bounded normal launcher smoke reached CameraActivity (575 ms Activity launch
measurement) and opened rear camera 2. It did not capture or record, measure
sharp preview/AF readiness, or qualify later interval/subject/Night outputs.
The user will test the combined app. Per-lens saved output, AF/manual/infinity,
zoom/stabilization/rotation, Night quality and interval/drain/recovery remain
the next camera priorities; O-Log2 and preserving 4:2:2 remain feasibility gaps.
No source commit, push, alternate app installation, data reset or media deletion
was performed. GitHub CLI account KonTy was freshly selected and verified;
Git remotes were left unchanged.

After installed-byte/data verification and launch, only this build's generated
`app/build`, `app/.cxx`, `circularbarlib/build` and root `build` directories were
removed (about 526 MiB). Small text build/test evidence remains in session
artifacts; source, signing keys, user-data copies and shared Gradle/SDK caches
were not removed. No APK or native-build backup is retained.

## Landscape preview hotfix: installed 27227

The rear sensor90/display90 preview used the opposite GL quad rotation sign,
inverting landscape by 180 degrees. The actual-renderer regression failed before
the correction: screen top sampled sensor y2700 rather than y300 on a 4000x3000
sensor. `MainRenderer.setDisplayOrientation` now adds display rotation;
ordinary touch focus uses `Gravity.rotationForDisplay` to match physical poses.
Saved capture orientation, session ownership and recorder hints are unchanged.
A stale rotation expectation and a missing camera-manager dependency in the
warm-preview test fixture were corrected. All 66 targeted renderer/layout/
lifecycle/touch/subject regressions passed afterward.

Canonical debug 27227 (0.97) was built and installed in place on the same
PMA110, package and UID10194. Fresh live ownership checks established idle before
stopping the old process. Signer identity remained unchanged; all340 checked
settings/data/media files retained hashes before launch, using verified copies
under `/mnt/code/copilot-preserved/PhotonCamera/device-data-20261108-27227`.
Installed APK SHA256 matches the candidate:
`a239a0c8867710559564a1d8a912d8b8ee5350109d51c03fc7eb56fd625aadb2`.
Normal launch reached CameraActivity (577 ms Activity measurement). This is not
yet handset visual/optical acceptance; the user is testing the preview.

Subsequent uncommitted AF work adds small/wide center zones to the existing
capability-gated preference/controller path, retains manual focus when choosing
a zone, and makes the tracking-cadence-versus-lens-speed distinction explicit.
It is not part of installed27227. Its first regression attempt stopped while
writing Gradle Java analysis because the system filesystem was full; do not
record that attempt as a test pass. The failed disposable Java analysis cache
was removed after confirming no Java build owner, and available space recovered.
The new fixture initially lacked app resource initialization and attempted to
inline-mock a final Robolectric builder; it now reuses the existing subject-policy
builder shadow to check actual controller metadata writes. All102 focused
canonical AF/UI/manual/subject/preview regressions passed, with zero failures,
errors or skips. This is host source evidence, not optical or lens-speed
acceptance. The AF revision has not been installed;27227 stays on the phone.
Mode restoration and unified Photo/Video with an Auto action remain recorded
requests, not implemented changes in this revision.

After recording the hotfix/AF evidence, only exact ignored generated directories
`app/build`, `app/.cxx`, `circularbarlib/build` and root `build` were discarded.
No APK/build backup was retained; signing keys, user data and verified media
copies remain untouched.

The subsequent normal canonical assembly succeeded for debug27228/0.97,
including both existing native ABIs. Candidate SHA256 is
`c189c32c52b186ac3c910ab66d22ebfcf434fbb140dffb2f1bbacf28e27c7bdc`;
SDK verification confirms the same certificate SHA256 recorded above.
The normal version file is now27229, not the packaged identity.
The phone still reports canonical27227. At14:11 the foreground activity belonged
to `com.particlesdevs.photoncamera.videotest`, repeatedly reconnecting camera6.
Its capture/writer state is ambiguous, and it was not inspected invasively,
stopped, replaced, or removed. The user was unavailable to confirm that testing
had finished; that response is not idle-state evidence or permission to
interrupt. Update/launch is therefore blocked pending fresh whole-phone idle
and preservation checks. No27228 install or new data-preservation receipt is
claimed. This candidate is a build output for the pending update, not a backup
of a previous installation.

## Combined AF/Auto revision: installed 27229

The existing canonical main picker already uses Photo/Video families and the
existing `CAMERA_MODE` preference is restored by startup defaults/cache/UI.
No duplicate persistence setting or Pro-mode implementation was added.
New regressions prove admitted mode commits survive preference recreation and
startup defaults, and actual UI recreation restores Photo/Video/Night/RAW Video
without starting capture. Installed ordinary launch restored the saved Video.

An A action beside Fn now uses `CaptureController.applyAutoControls` under the
existing preview/capture lock. It requires the current idle configuration,
retires tap/subject ownership and resets the existing manual console, retaining
mode and saved policy/settings. Dial models and backend sentinels synchronize
to Auto; the final model reset follows dial synchronization so ISO/shutter are
the backend's -1 sentinels rather than manual zero values. Explicit A also
resets WB without modifying the saved preserve-WB preference. Observer updates
mark Auto/manual state, and UI teardown removes that observer. Busy/draining
requests reject before model or ownership mutation.

All222 focused combined regressions passed with zero failures/errors/skips,
including actual UI/controller/manual-model boundaries, recorder-owned mode
rejections, saved-mode restoration, subject/tap AF, interval manual recovery,
and preview mapping. A source-wiring fixture was updated to require the existing
guarded `preserveIntervalManual` initialization rather than the obsolete
unconditional initializer; production recovery safeguards were not relaxed.
Canonical27229/0.97 assembled with both existing native ABIs. The normal next
version counter is27230.

The phone subsequently slept and the old test activity stopped, with camera
reconnections ending at14:12:19. That package is historical videotest27212,
not canonical27227. A strict canonical ownership schema initially rejected
its absent later RAW-owner class. In-memory inspection of its exact installed
APK proved there are no RAW-owner or recording-prepared references; the
diagnostic added an exact-APK-hash-bound legacy profile, requiring every
remaining controller/RAW ownership field. Fresh and final heaps verified
controller device/session/recording attempt/processing null or false and all20
retained RAW processors without writers/executors, pending/held images or
recording/audio. Canonical had no live process before the update. Diagnostic
heaps were removed; no app was force-stopped to obtain idle.

Installed27229 SHA256 is
`38050f995e160cfda43b3797d319e657a1595a20b403a7aca451905bc8e753a3`,
matching the candidate byte-for-byte. The same signer and UID10194 were
verified. All340 private settings/data/shared-media files retained hashes after
`adb install -r`, before launch. The verified data manifest is
`/mnt/code/copilot-preserved/PhotonCamera/device-data-20261108-27229/manifest.json`;
338 records reused existing verified objects, with93586 new bytes copied.
Private and device-protected directory scopes were freshly checked. No binary
backup, data clear, media deletion, test-package removal or signing-key change
occurred.

Normal canonical launcher smoke reached CameraActivity (617 ms Activity launch
measurement). The actual UI exposed A ("Auto controls active"), Fn and the
saved Video shutter ("Record video"). No shutter/recording control was pressed.
Optical AF/eye capability, upright preview perception, saved-output and sustained
acceptance remain user qualification; cadence controls do not implement actuator
velocity. CameraActivity is left open for user testing. The separately requested
coordinated device-use window was released; future device work requires fresh
idle/drain/preservation checks and its own approval.

After collecting small text/JSON evidence, the exact generated `app/build`,
`app/.cxx`, `circularbarlib/build` and root `build` outputs were discarded again.
Source remains uncommitted on canonicaldev; no branch/ref/remote changes or push.
GitHub CLI's saved KonTy account was selected and freshly verified.

## Autonomous rear qualification and installed 27231

The user explicitly authorized continued camera-only implementation, host
builds/tests and bounded handset capture/install checks while away, asking
that blocked features be noted rather than bypassed and that the display sleep
whenever unused. No Git publication, package removal or data reset was inferred.
The saved GitHub account was freshly verified as KonTy. Canonical dev HEAD
remains `b9e753f51b99ee8f9546cf53bf114b8dbaaad7c4`; source is uncommitted.

`ContinuousVideoTapTest` reproduced a real video-tap sequencing defect after
its Camera2 builder fixture was corrected: the old path armed the still
acknowledgment/START sequence for AF-C video. The production change stays in
`TouchFocus`: submit CANCEL and IDLE repeating with the new regions, then
leave continuous video tracking without an armed START watcher. It covers both
continuous AF modes in Video while preserving Photo AUTO/continuous sequences.
The real handset accepted preview and recording-region taps.

Handset inspection also found passive-focused continuous AF falsely labeled
LOCK. The separate `AutoFocusStateLabel` helper is the single mapping used by
the Fn HUD and detailed camera readout, distinguishing FOCUS/LOCK/SCAN/FAIL/LOST
without touching capture ownership or lens policy. Host tests exercise the
shared mapping and actual configured HUD. No alternate focus implementation
or additional app copy was introduced.

All215 focused combined regressions passed, and the normal build assembled
27231 with both existing native ABIs. The first broad-suite attempts were not
clean: mocked main-handler rejection held diagnostic continuations, and the
512MiB test heap later spent most of its time in full GC. Follow-up host-only
fixture repairs and the measured test-heap adjustment are recorded below.
No production ownership safeguard was weakened.

Canonical27230 was an installed intermediate tap-fix revision. The final
27231 installed SHA256 is
`809211290083ab9b595e1595c957eb74f2955a3413b41ba00a523089faedacc8`.
Fresh exact signer/idle ownership checks, a verified data snapshot and
`adb install -r` preceded byte equality, unchanged UID10194/grants and equality
of all349 preinstall data hashes before launch. The original signer remains
`255cb09eaddd26a9cc680786e4985372cf24d0e54bb120fc44d48f3273ff3956`.
The next version counter is27232, not the installed version.

Verified user-data manifests are under
`/mnt/code/copilot-preserved/PhotonCamera/device-data-20261109-camera-baseline`,
`device-data-20261109-27230`, `device-data-20261109-27231` and
`device-data-20261109-27231-postqa`. They reuse existing content-addressed data;
the post-QA inventory covers350 files. These are settings/media preservation,
not binary backups. Keep the new captures on the handset.

Bounded normal-UI runtime evidence:

| Route | Saved output / result |
|---|---|
| Main1x Photo | `IMG_20261109_071340.jpg`, 3064x4080, EXIF7.73mm |
| Ultra0.6x Photo | `IMG_20261109_071408.jpg`, 3072x4096, EXIF2.63mm |
| Tele3x Photo | `IMG_20261109_071419.jpg`, 3072x4096, EXIF20.1mm |
| Long9.8x Photo | `IMG_20261109_071432.jpg`, 3072x4096, EXIF34.8mm |
| Main Night path | `IMG_20261109_072824.jpg`, 3064x4080; log reports one input frame, not multi-frame Night-quality acceptance |
| Photo foreground interval | Two distinct `_I...jpg` saves at07:29:55/57; both3064x4080, automatic completion |
| Final27231 Video | `VID_20261109_073320_3960432416537248645.mp4`, 7680x4320 HEVC Main8-bit4:2:0,245frames/4.910s, AAC48kHz stereo; complete video/audio decode without errors |

An earlier saved8K50 probe produced285 frames/5.7045s with strictly increasing
packet PTS/DTS (18.322-28.311ms spacing). Decoder-null-muxer rounding warnings
disappeared with a suitable output timebase; the original timestamps were not
corrupt. Neither probe establishes native sensor cadence or sustained8K support.
All listed JPEGs fully decoded; dim-scene output is not optical quality evidence.

Real UI checks applied small/wide AF zones, then restored the original policy.
The focus wheel changed Auto to MF5.50 and A restored Auto/backend preview.
Photo and Video each survived an install/normal-launch boundary. The original
interval period30s/countOff and main1x Video configuration were restored.
Final27231 launch reached CameraActivity in599ms (Activity measurement), exposed
AF-C video FOCUS, recorded after a tap, and returned to Record video after Stop.

Current subject controls correctly reject the stabilized route with the explicit
EIS/OIS-off/qualified1x requirement. No stabilization was disabled to manufacture
an acceptance result. Face/eye optical accuracy, meaningful physical uprightness,
Night detail/ghosting/common-crop quality, RAW recording and sustained lifecycle/
thermal/memory campaigns remain unqualified. O-Log2 and preserving422 remain
separate feasibility-gated backend work. Tracking response is software cadence,
not actuator velocity. Do not claim all camera features are accepted.

The phone is left asleep/Dozing with no active camera client. Wake/sleep brackets
were used for bounded episodes, not an always-on preview or altered OS timeout.
No other package was stopped/removed and no former coordinator authority was
renewed. Preserve these limits when continuing.

After saving compact per-suite/build/install/output receipts, only the exact
ignored generated `app/build`, `app/.cxx`, `circularbarlib/build` and root `build`
directories were discarded. No binary backup remains. Final strict heap
inspection confirmed recording, processing and RAW writer ownership drained;
the phone remains asleep. User data, captures, signing keys and source were
not removed.

### Completed host-suite recovery after installation

The full default app suite passed963 cases with zero failures/errors and
16 intentional descriptor-variant skips; the library suite passed its one case.
A forced second execution of the full app suite also passed. The actual
descriptor cases ran separately through `testManualPhotoUnitTest`:19 passed,
with only the ordinary-build rejection test intentionally skipped. This was
host testing, not another app build/install. Startup batching/timing enabled
regressions passed144 cases without failures/errors/skips.

The fixture repairs preserve the real production admission paths:

- Continuous capture mocks accept main callbacks into a queue and explicitly
  execute them before notification assertions and teardown.
- Initial video batching supplies the video AF/area policy and thread-local
  worker mocks; teardown executes accepted main callbacks. The delayed live
  picker draw likewise drains its accepted callback.
- Robolectric fixtures supply real resource strings so persistent preference
  keys do not depend on which test initializes their enum first.
- UI guards still reject configuration mutation; assertions now allow only
  their read-only interval checks. The Video picker position is1, not mode
  ordinal5.
- The RAW drain fixture configures all writer answers before submitting work,
  avoiding concurrent mock configuration while its encoder thread runs.

Entry/exit idle assertions retain coverage against future callback leaks.
Descriptor inspection keeps its production DEBUG/manualPhoto gate, with a
separate ordinary-build rejection regression. The app test maximum heap is1GiB:
the previous512MiB run had a99.9% full old generation and1290 full GCs, not a
proven infinite production animation. No diagnostic counter is reset or bypassed.
Temporary continuation tracing was removed before the successful final runs.

These are test/build-configuration changes only; installed27231 still contains
the current production implementation, so no additional install was needed.
The final read-only device check confirmed27231, nonroot adbd, no active camera
clients and a Dozing screen. Saved account authentication again returned KonTy.
Compact XML-derived results and command logs were retained before discarding
the exact regenerated build directories; no binaries or binary backups remain.
The optical, Night-quality, RAW/sustained and backend feasibility limits above
are unchanged by a successful host suite.

### Opposite-landscape preview inversion report

The live installed-camera report identifies the failing pose as the phone
top-to-left in landscape with UI controls still upright: only the camera image
is inverted. The maintained orientation trace uses
`MainRenderer.setDisplayOrientation`; top-to-left maps to
`Surface.ROTATION_90`. The retained OPPO SurfaceTexture matrix maps the old
270-degree quad to its bottom (`v=1`) and the corrected 90-degree quad to its
top (`v=0`). The canonical source now applies the inverse display correction
only for `ROTATION_90`; portrait0/180 and `ROTATION_270` remain byte-equivalent
at this boundary. `LivePreviewRendererTest` covers both landscape rotations with
the retained OPPO transform and the real renderer matrix. This is a preview-only
source repair; capture/EXIF/video orientation is untouched. No build, install
or device requalification occurred in this window, so the currently installed
candidate remains the reported failure until a separately admitted package/
install gate.

### RAW Video to Video picker bounce

The maintained stable mode bar treated its permanent Photo/Video tiles as
family shortcuts and replayed the last Photo-family/Night or Video-family/RAW
mode. A current RAWVIDEO selection therefore made the visible Video tile
dispatch RAWVIDEO again; the UI changed briefly and then restored the retained
RAW mode, while Photo could replay Night under the symmetric history. Stable
built-in IDs are now dispatched as exact destinations in
`CameraUIViewImpl.selectQuickMode`: RAWVIDEO→Video commits VIDEO, and Night→Photo
commits PHOTO. Saved/advanced mode routing is unchanged. Focused picker
regressions cover both exact destinations; no build, install or device
requalification occurred in this window.

### Startup-timing private package handback

One explicitly admitted private
`:app:packageDebug -PcameraUnsignedVerification=true
-PcameraStartupTiming=true` attempt ran after the AF trace integration. It
stopped once after25s at`:app:compileDebugJavaWithJavac`: `CaptureController`
lines540 and544 referenced `CameraStartupTiming.Still3a` without the existing
public helper's package import. No APK was produced and no retry or source edit
followed inside that admitted run. Its transient systemd unit was inactive and
collected, with no Gradle/compiler/aapt2 worker left active.

The only subsequent production delta adds
`com.particlesdevs.photoncamera.util.CameraStartupTiming` to
`CaptureController`; the failed preimage is
`12933634236f371fa854d06253039554421f86b3f4a71fb5fb1d7f1486fa1fe3` and the
import-fixed postimage is
`18ba567b29e95000d65d5be1af08b5fd7d7bea16e2718e4315e29e84f97c9ed8`.
`CameraStartupTiming` remains
`712f859f64d90f27c9e449d9de886ff88ccc7cc760da20d3f0117f701e157394` and its
public `Still3a` nested record resolves that exact ownership type. The counter
and retained artifacts remain byte-identical: `version.properties` is
`6992b1c0730ddb1b962329964fdf50dd9f4f757f02d4d55e5d9426f2fd8144dc` at27357,
unsigned27357 is
`091f1523e988987ebc63b3fbc5a98e713ba132cbbf493c2fe4ac147a2e7e541e`, and
signed27356 is
`bb0f0a1492f518177f75e2f5dd97312c07966f14f86deb820c58bfda6bc06fe2`.
The failed private output root is retained as read-only evidence. Its v2
runner pins the pre-fix source and is obsolete; any later attempt requires a
fresh handoff, distinct private output root and newly computed source/state
bookends. No compiler, package, signing, ADB, install or device action occurred
while sealing this import-only repair.

## Slow motion (HFR) is blocked in the camera HAL (27553+)

Photon offers 120/240 fps only when `VideoModeSupport.halHfrBroken()` is false (true on board canoe, models PMA110/CPH2841). On lighthouse the CamX
`RealTimePreviewVideoHFR` pipeline selects sensor mode 0 (full resolution, 10-15 fps); id 2 fails with
`ExtIFEAcquireResourceFailure`, id 3 records about 15 fps. A two-surface constrained session and EIS off make no
difference, so the app is ruled out. Image-side clues to inspect: `/vendor/lib64/camera/com.qti.sensor.lighthouse*.so`,
`com.qti.sensormodule.lighthouse*.bin` (HFR sensor modes), `/odm/etc/camera/Oplus*.xml` (op-mode / usecase tables)
and the CamX HFR usecase table. Fps choices above 60 and the slow-mo entries are hidden in non-lab video while the flag is set.

Evidence (27734 on lighthouse, 2026-12-10): 4K/120 (50 Mbit/s) and 1080p/240 constrained high-speed sessions both end in Camera2
`onError error=4`, then `RuntimeException: stop failed`, `VIDEO_CADENCE ... high_speed_batch_fps=120 active_capture_failures=2`.
Bitrate is not the cause. `CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES` tops out at [60,60], so a normal session cannot run 120.
The HAL advertises high-speed sizes 4K and 1080p at 120 and 1080p/720p at 240 (`dumpsys media.camera`) but cannot start them.

Vendor-tag survey (`dumpsys media.camera`, 27737 phone, read-only, nothing set yet):
- Static: `org.quic.camera2.customhfrfps.info.CustomHFRFpsTable` (0x800d0000) and `CustomHFRConfigurations` (0x800d0001) list
  4K and 1080p at 120 and 1080p/720p at 240 (the same sizes Camera2 reports); `org.quic.camera2.sensormode.info.SensorModeTable`
  (0x80090000) lists the sensor modes. `com.oplus.available.stream.fps.ranges` (0x81190024) and `custom.video.60fps.zoom.range` are OPLUS tags.
- Session-parameter keys advertised in `availableSessionKeys`: `org.codeaurora.qcamera3.sessionParameters.ForceSensorMode` (0x8020003e),
  `SensorModesInConfig` (0x80200044), `dynamicFPSConfig` (0x80200008), plus `com.qti.chi.superslowmotionfrc` (CaptureStart/InterpolationFactor, an
  interpolated super-slow-mo path), `org.codeaurora.qcamera3.sensor_meta_data.targetFPS`/`dynamicSensorModeSwitch`.
- Untested idea: a plain (non-constrained) session with ForceSensorMode set to the HFR sensor mode index from SensorModeTable, or `dynamicFPSConfig`
  / `targetFPS`, via `SessionConfiguration.setSessionParameters` (vendor keys are readable through `CameraCharacteristics.getAvailableSessionKeys`).
  The stock camera app's exact choice is not known; needs a probe build that logs the keys' values on the stock app, or a trial in a debug build.


## R4 (27560)

R4 order: ⋯ (MORE), EV, ISO, SHUTTER, APERTURE, FOCUS, AUTO. ⋯ swaps R4 for `ControlLayoutConfig.overflow()` (currently
WB only; metering, locks, anti-banding, zebras etc. have no backend yet). APERTURE shows the fixed f-number of the open
lens and its picker lists every rear lens ("f/1.6 · 1.0x") to switch lens; no lens reports several apertures.

## 27563: tap-track gate, zoom velocity model
- Tap-track (AF AREA "Tap-track") was gated by KEY_TAPPED_SUBJECT_FOCUS, which only the "person" policy set, so nothing tracked. Gate removed; `ObjectTrack` logcat tag shows start/state/score/box.
- RampController is velocity based: zoom moves in log2 stops (full deflection = 1 stop/s, setting 0.25-2), accel limit rate/ease (0.3 s), dt capped at 0.1 s. Rocker/pull clamp to 10x; the lens bar has a 20x stop for the full range.

## 27566
- Top chip row is one opaque full-width black bar of uniform cells (ControlStripView chips mode; palette + gear are inside it).
- Lens bar: 20x stop is placed by `LensStopOrder` (above 9.8x vertically, after it horizontally); ⋯ stays last.
- LumaTracker: scale search (0.8..1.25) resamples from the original template when the score drops, and restores the last good template when LOST.

## 27568: bar background, 20x removed, 8K resolver, flat R4
- Settings "Bar background" (Blur default | Black) via `BarStyle`; every bar takes its background from it.
- 20x lens stop removed. Observed failure: the 9.8x chip showed selected while 20x was active, the image was grainy/noisy, AF did not lock. Likely future path: logical cam 0 with CONTROL_ZOOM_RATIO 20 (HAL tele crop + MFNR), AF regions remapped for the crop.
- 8K was struck through because `advertisedVideoOnly` required HEVC, SDR, 30 fps, session 0 and 30-130 Mbit/s. `EightKResolver` now adjusts those on selection and restores them on leaving 8K.
- R4 and top bar cells are flat; the active cell has a thin underline.

## 27569 layout
- Lens bar is a flat, full-length BarStyle bar with plain number cells (selected = bright text + 2dp underline), flush against the 140dp shutter column. Portrait: full-width flat row.
- R4 is collapsible: arrow cell on the lens bar or a flick (FlickLinearLayout, >=700dp/s along the bar axis; landscape left opens/right closes, portrait up opens/down closes). It translates over the preview in 200 ms (EasingCurve.IN_OUT) and never resizes the TextureView. State persists in pref_r4_collapsed (default open); the arrow is yellow while collapsed with any manual R4 value.

## 27575 column layout and letterbox gap

- The bottom bar's landscape column was shifted right by the display-cutout left inset, because `SystemBarsHelper.padBottomForNavBar` padded all sides. `CameraFragment` now pads only the bottom; side insets are margins from `CameraLayout.applySafeInsets`. This made the shutter clip at the left and overlap the mode strip.
- `CameraLayout`: bar width = shutter + 24dp gap + 52dp mode column (`barWidthPx()`); controls keep `marginEnd = MODE_COLUMN_DP`.
- `CameraFragment.syncBarGap()`: the space between the preview frame and the bars (landscape: right of the frame; portrait: below it) is a view filled by `BarStyle.apply` and blurred like the bars, so Blur and Black match. Measured at 4:3 Blur: gap (20,19,18) vs bars (20-22,19-20,18). Known residual: the top bar over the gap samples black GL there and reads ~16 levels darker.
- Black mode was not screenshotted: the phone was locked and Settings refused to open.

## Follow-person re-acquire (face tracker)

- `PersonMemory` remembers the chosen person: HSV face+torso histogram (EMA), last box, constant-velocity motion, last-seen time. `best()` scores candidates (geometry 0.25, colour 0.6, predicted proximity 0.15); geometry relaxes from 0.6 to 0.3 over a 2 s absence (scale change, edge-clipped re-entry); a runner-up within 0.05 makes the result ambiguous so a look-alike is never claimed. Memory expires after 30 s.
- `TappedSubjectTracker.update()` rejects an overlapping face whose colour is below 0.4 of the remembered person, so crossing people do not steal the lock.
- `SubjectAutoFocus` now has a SEARCHING state: when the face is lost but a person is remembered, the AF region/mode stay held on the last box for up to 3 s (no hunting) while every frame tries to re-acquire. This works for tap modes too (previously only AUTO_* re-acquired). The user tapping/cancelling focus forgets the person (no surprise re-lock).
- Tests: `PersonFollowSequenceTest` (exit/re-entry with scale+edge clip, occlusion, other person in the old spot, crossing, twins, timeout, gradual scale).
- Needs device verification: SIMPLE face-detect flicker on real clips, histogram sampling (~3 Hz PixelCopy) freshness at re-entry, AF hold/release feel, box UI during SEARCHING (shown as LOST), CPU/battery.

## Super steady (gyro EIS) — design note

Not to be confused with the offline FlowNet "Super Steady" post-process above (requires EIS and
OIS off, different product). The top-bar STEADY control is now Off / Standard / Super steady
(`PreferenceKeys.getVideoStabilization()`, int 0/1/2; Standard == HAL `CONTROL_VIDEO_STABILIZATION_MODE_ON`).

**HAL findings (OPPO Find X9 Ultra, CamX, all 7 cameras).** `CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES`
= OFF, ON, PREVIEW_STABILIZATION; `LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION` = [OFF] only, so OIS is not
controllable and no `STATISTICS_OIS_DATA_MODE`. The only vendor tag is an opaque `video.stabilization.mode`
(no strength/crop/look-ahead). `SENSOR_INFO_TIMESTAMP_SOURCE` = REALTIME, so gyro `SensorEvent.timestamp`
is directly comparable to `SENSOR_TIMESTAMP`. `LENS_INTRINSIC_CALIBRATION` is present (cam 0 fx=fy=2760.71,
c=(2040,1532) on 4080x3064). HAL EIS is not tunable or strong enough, so Super = HAL EIS off + our EIS.

**Pipeline** (`processing/eis`, active only while recording in Super):
camera -> `SurfaceTexture` (OES) -> copy into an RGBA FBO ring -> warp shader -> MediaRecorder surface.
- `GyroIntegrator`/`Quat`/`AxisMap`: trapezoid integration of the gyro into camera orientation (device->camera
  axis map from SENSOR_ORIENTATION); gaps >200 ms are not integrated.
- `EisPlanner`: Gaussian look-ahead path smoother in the tangent space of each frame (sigma 0.15 s, look-ahead
  ~0.3 s limited by a 256 MB ring: ~5 frames at 4K30, 9 at 1080p30), adaptive sigma when the crop guard
  utilisation is high, `CropGuard` scales the correction so the output footprint never leaves the source
  (never a black border), per-frame 17 row rotations for rolling shutter (`SENSOR_ROLLING_SHUTTER_SKEW`, used
  only if 0 < skew <= frame period).
- `EisGlRenderer`: output frames carry the original sensor timestamp as presentation time, so A/V sync is
  unaffected by the delay; the ring is flushed before `MediaRecorder.stop()`.
- Crop headroom is 15% (`EisCapture.CROP`). `SuperSteadyResolver` moves resolution/fps/HDR/Lab into the
  envelope (<=4K, <=30 fps, SDR, no Lab) with a toast instead of striking options out; later settings that
  no longer fit demote Super to Standard.
- If Super cannot start (front camera, no gyro, HDR/Lab/hyperlapse/slow-motion/non-realtime timestamps, GL
  failure) the clip records unstabilised with a toast; it never throws.

**Limits.** No horizon lock. Rotation-only model (no lens distortion correction; uncontrolled OIS residual).
Intrinsics are static, so mid-recording zoom/lens changes are not tracked. Preview is unstabilised.

**Offline tests** (`processing.eis.*`): quaternion math, gyro integration, 5x jitter reduction while a 10 deg/s
pan is followed, no border exposure under violent motion, delay/flush, rolling-shutter row angle, resolver,
intrinsics scaling.

**Needs device verification:** shader compile/link on Adreno; recordable EGL surface into MediaRecorder
(HEVC) and clip playback orientation; gyro axis signs (shake/pan test: horizon should not drift or counter-rotate);
`SENSOR_ROLLING_SHUTTER_SKEW` availability; A/V sync; 4K30 sustained fps, heat and battery; look-ahead ring
memory; behaviour with zoom changes; Standard/Super/Off switching without leaks (GL thread and gyro listener
stop when recording ends).

## 27596 shutter dial

- `circularbarlib/.../control/ShutterStops` is the canonical shutter model: 1/3-stop series merged with video/flicker values (1/24..1/1000 incl. 1/48, 1/50, 1/120, 1/180, 1/240), clean integer denominators, clamped to the sensor range and, in video, to 1/fps.
- The dial (`ShutterModel`) uses it; the 180° stop for the current fps (set via `ShutterStops.setVideoFps` before `manualModeConsole.init`) is marked with a diamond and labels carry the shutter angle. `ParamController.setShutter` clamps with it (the old 1/5 s cap is gone).
- Helpers ready for UI use: `angleToNs/nsToAngle`, `fineStep` (1/10 stop), `parse` (numeric entry "180" → 1/180). Not yet wired: fine/numeric entry UI, haptic detent, real-value readout, angle/speed toggle.
- `ShutterStops` has a keep rule in `circularbarlib/proguard-rules.pro` (library is minified).
- 27596+: haptic CLOCK_TICK when the dial lands on the 180° stop (ShutterModel.hapticView set in ManualModeConsoleImpl.init).

### 27598/27599 shutter readout and preview brightness
- Shutter: double-tap the value for exact entry (180, 1/180, 0.5s, 180°); dialog button toggles speed/angle readout order (persisted). `SENSOR_EXPOSURE_TIME` is shown when the HAL differs >2% from the request.
- Preview brightness (`pref_viewfinder_brightness_key`): new default `keep` freezes the window brightness read from Settings at camera open (window override only; Settings are never written, override cleared in `stop()`). Other values: system, steady, max (existing). Users with a stored value keep it.


## 27600
APV now takes precedence over Video Lab in `CaptureController.VideoInput` (Lab was silently overriding APV, producing HEVC). Selecting APV resets the manual bitrate to Auto so the APV auto bitrate (~1.6 bit/px) is used. Device ffprobe verification of 4K30/8K30 APV clips is pending.

## 27601 - no red errors for transient states
- Setting changes during a reconfigure are queued (`PendingSelection`, latest wins) and applied once idle; only recording shows "Stop recording to change this setting."
- 8K output is capped to 30 fps on read for every codec (`EightKResolver.capFpsMode`); the stored choice is kept.
- APV treats a stored manual bitrate below 200 Mbit/s as Auto. The 12-bit option is hidden.
- Open: banner overlap with menus, double recorder stop, on-device verification.

## APV rate analysis (user 8K clip)
- 8K30 APV menu 1000 Mbit/s produced ~728 Mbit/s (701-766 per second); 4K/1080p reach ~95% of request (docs APV_CODEC.md). The encoder (c2.qti.apv, VBR) is quality/QP limited, so APV rates are labelled "up to" / "<=". Stored values are unchanged.
- Logged "[apvE] Few parameters failed to configure" and the single 66 ms sensor gap are not yet root-caused (needs a device C2 param dump while the phone is Asleep).

### 27603: resolver notes are informational
8K resolver adjustments now use `UserMessages.info` (neutral grey, auto-dismiss), never the red banner; they no longer announce HEVC when APV is selected or an unset (0) fps. APV auto bitrate is capped at the 1000 Mbit/s menu maximum and the chip reads "AUTO ≤N M".

## 27604: tracking fails open, visible AF area
- Subject tracking unavailable on a route (logical-opened/aux lens) no longer throws a red "could not apply" error; it falls back to app-side tracking and ordinary focus. The unsupported/mapping notices are neutral info banners.
- TrackBoxView is fully opaque (held target turns amber instead of fading). Fixed AF policies (center/auto/spot/wide) draw a white AF-area box (`CaptureController.fixedAfAreaFraction`).
- Eye/face boxes without the HAL: see "HAL-independent face source" below. Not done: body boxes. objectTick reuses its bitmap/pixel/luma buffers (only small per-tick box arrays remain).

## 27605: face/eye overlay

With AF AREA = Person, `CaptureController.processFaceOverlay` enables Camera2 face detection (FULL, else SIMPLE; skipped when the tapped-subject tracker owns the mode), maps `STATISTICS_FACES` through `FaceMapping.sensorToView` (inverse of `TouchFocus.mapTapToCrop`) and draws opaque corner brackets in `FaceBoxView`. A green eye square marks a locked eye (FULL landmarks; estimated for SIMPLE). AF regions follow the primary face or eye, rate-limited to 250 ms. `objectTick` now reuses its bitmap and buffers, and `LumaTracker` reuses its rescale trial and blend-crop scratch arrays (allocates only when a new template size is adopted; `LumaTrackerTest.traceDigestIsStable` pins identical output). Live face lock is unverified on the phone; the top-bar RES-cell background mismatch is not yet root-caused.

- 27610: the top chip row is now a solid scrim (`BarStyle.topRowColor`) instead of the translucent blur tint, so it no longer looks darker where it crosses the black letterbox strip beside the rail. FPS chip shows the 8K-capped rate, COLOR chip follows 10-bit APV, and a toast announces APV finalizing after stop.

### 27611
- Reconfigure watchdog: a session configuration pending over 5 s triggers restartCamera (RECONFIGURE_WATCHDOG log).
- Long-press on the Photo shutter switches to Video and starts recording once the session is settled (isVideoStartReady). Live-unverified (phone locked during test).

### 27612
- Hold-shutter auto-record now waits for videoStartSlotAvailable + settled session (3 consecutive 150 ms polls, 6 s cap); red banner is cleared when a recording starts (UserMessages.clearBanner). Live: hold from Photo recorded ~10 s at 30 fps without the "not ready" error.

### 27613
- REC pill moved below the top chip row (marginTop 68dp) so it no longer covers BIT DEPTH/BITRATE. Live (8K APV 422 10-bit): FPS chip 30, REC pill clear of chips, "Finalizing video" toast shown.

### 27614 – 8K APV fps no longer capped

`EightKResolver.capFpsMode(resolution, fpsMode, apv)` caps only the regular 8K HEVC path to 30 fps; APV keeps its stored fps so the real rate is measured. Standalone encoder harness (synthetic frames, encoder-only): APV 7680x4320 ~41 fps, HEVC 7680x4320 ~58 fps single instance. Real 8K60 sensor rate (SENSOR_TIMESTAMP deltas), 10K/DCI-8K, and the capability-matrix menu are NOT done yet.

### 27615 — 8K24/25/60 through the normal HEVC path
- `VideoCodecSupport.isEightKFpsMode` admits fps modes 1/2/3/8 (24/30/60/25) at 8K; `lenientEightKHevcEncoder` skips the (soft) advertised size/rate check; `EightKResolver` only caps non-APV 8K above 60 fps.
- Live (lighthouse, 7680x4320 H.265 60 fps, 200 Mbit/s menu pick): 893 active frames over 14.87 s of SENSOR_TIMESTAMP = 60.04 fps, min gap 16.66 ms, one 33 ms gap at frame 2 (start-up); file 897 frames, 346 MB / ~14 s. Log tag was VIDEO_LAB_CADENCE because the bitrate was outside the 30-130 normal window.

## Shared subject tracker (backlog 34-36 consumers)

`tracking/SubjectTracker` is the single tracker for tap-to-subject, Person AF/eye AF and
(next) Auto Framing and Super Steady follow-person. `MediaPipeSubjectDetector` (BlazeFace +
EfficientDet-Lite0 person, ~55 ms per 1056x480 frame on the test phone) feeds it through
`SubjectTrackingService` (PixelCopy of the preview, own thread, runs only while a subject is wanted).
Consumers read `SubjectTrackingService.latest()` (normalised view coordinates). The luma tracker
stays only as the fallback for non-person taps. R8 keep rules for MediaPipe/protobuf/flogger are
required in `proguard-rules.pro`; without them the release build fails at detector creation.
Live status: detector loads and runs on device; person/eye lock still to be verified on the
ballet-video rig (single-take clips, split metrics at hard cuts).

## 27631: no disabled video choices (VideoPickResolver)

RESOLUTION/FPS/COLOR/OUTPUT/BITRATE choices in video mode are never `enabled=false`; incompatible ones are flagged `Choice.conflict`. Picking one calls `CameraQuickSettings.resolveVideoPick`, which uses the pure `VideoPickResolver` (tests: `VideoPickResolverTest`): current combo + pick -> highest compatible *verified* combo (dialog lists the exact changes; Yes applies, No changes nothing), or, if no verified combo exists, the dialog offers "Use Lab (unverified)" with the highest advertised values. A small opaque "Lab" badge shows at the top-left while Video Lab is active. Only O-Log2 (hardware-unavailable) stays rejected.

## Hike hyperlapse (27642, partially wired)

- `HikeHyperlapsePlan` (pure, tests `HikeHyperlapsePlanTest`) turns hike length + output length or interval into speed, shots, sensor fps (stream strategy under 3 s, idle-between-shots from 3 s) and gyro bytes. Default: 120 s output at 30 fps.
- `HyperlapseCaptureSpec.HIKE_SPEED_PRESETS` = 30/60/120x (STEADY speed chip). Hyperlapse has no length or frame cap (27661): no `setMaxDuration`, analysis RAM is bounded by `ANALYSIS_FRAME_BUDGET` (longer sources widen the stride instead of failing), and `HyperlapseRecordingGuard` stops and finalizes the file on low storage or battery <=3% while unplugged. The render streams: one scratch JPEG exists at a time (`HyperlapseVideoSource.streamSelected`, `NightSkyTimelapseSource.stream`), output identical to the old materialized path (host-tested by digest). Still open: speed chip reachability, battery/thermal numbers.
- Done (host-tested, not yet live-verified on the phone): hike sources use `LowFpsRange` (lowest fixed AE range >= `HIKE_SOURCE_FPS`, else highest below) instead of the selected video fps; `HikeGyroLogger` batches the gyro via SensorManager with the report latency clamped to the sensor FIFO (`HikeGyroBatching`); all timelapse/hyperlapse renders deflicker with `LapseDeflicker` (centered average, gain 0.8-1.25; night sky keeps `NightSkyTimelapseDeflicker`); still timelapse with an interval >= 10 s stops the repeating preview between shots and restarts it `IdleShotPlanner.WARMUP_MS` before the next one (`CaptureController.intervalStreamIdle`, logs "Interval idle:"). Live-checked on 27752 (30 s interval): "Interval idle: stream stopped" / "waking stream" lines appear and shots save without failure. Two bugs found there are fixed: `finishIntervalShot` now routes long waits through `advanceIntervalCapture` (it used to schedule the full delay, so idle never ran), and `IntervalCaptureSequence.finish` tolerates a start up to min(1.5 s, period/10) late instead of skipping a whole slot. Still to check live: 5+ consecutive shots on 27753+ with no skipped slots, and per-shot focus/exposure after a wake.
- Optional "Close camera between long interval shots" (`pref_lapse_close_device`, off by default, `IdleClosePlanner`, min gap 50 s): live-checked on 27761 at a 60 s interval, 5 shots saved at ~60 s spacing, 5 device closes and 4 reopens ("Interval idle: camera device closed for ~53 s" / "reopening camera device"), consistent exposure and sharpness after each reopen. Bugs found live and fixed: the 60 s threshold never matched because the remaining delay is ~55 s (27760), and `intervalOpenToken` went stale when the close/reopen bumped `openToken`, which stopped the interval (27761). With the setting off the idle-stream path saves 5/5 (27759 run). `LapseTelemetry` line works (cpuTemp readable). Not verified: battery %/h (phone was charging on USB), streaming Night-sky render live.
- Night-sky live (27779, `scripts/live_nightsky_render.sh`, gated `DEBUG_LAPSE mode=nightsky` sets session-only infinity focus and restores it on `cmd stop`): Night-sky timelapse started, 3 stacked shots saved at 45 s spacing and rendered to a valid 8K HEVC clip (ffprobe nb_frames=3), only logged files deleted. Finding: production renders directly from `TimelapseCaptureSession` frames via `TimelapseMovieEncoder`; `NightSkyTimelapsePipeline` (sole caller of the scratch-frame streaming materializer) is not wired into `CaptureController`, so no scratch frames exist and the "onDisk<=1" log never fires. Wiring it in, or deleting it, is an open item. Panorama cancel/progress logic now lives in `PanoramaCancelMonitor` (3 host tests).
- Night-sky render memory bound: production `TimelapseMovieEncoder` decodes one frame at a time from the session's per-frame files (all N files stay on disk until the render ends, needed for the two-pass deflicker); never more than one decoded bitmap is alive. The unused `NightSkyTimelapsePipeline`/`NightSkyTimelapseSource` duplicate was deleted. Proof log: `TimelapseRender frame=i/n liveBitmaps=0 peakBitmaps=1` (host-tested via `LiveFrameGauge`; `scripts/live_nightsky_render.sh` requires peakBitmaps=1). `DEBUG_LAPSE` count/period/speed/pwr/service/finishLater overrides are session-only (`DebugSessionOverrides`, restored on `cmd stop`).
- Panorama no-tap live check (not yet run on a phone): `scripts/live_panorama_stitch.sh` uses the gated `DEBUG_LAPSE pano=stitch [panoFrames panoW panoH panoCancelMs]` broadcast. `PanoramaDebugRun` synthesises overlapping JPEG frames and runs the production `renderPanorama` path. It logs `PanoDebug` peak VmHWM/RSS and leftover cache entries, and `Panorama: stitch stopped` for cancel latency. The script covers full, cancel, Home, Back and pause mid-stitch, requires no crash and no leftover temp files, and deletes only the logged PANORAMA output.
- Panorama debug-run measurements and limits (27782/27788; offline analysis, no phone turn yet for 27788): on 27782 an 8-frame 4000x3000 stitch peaked at about 2.13-2.16 GB VmHWM and took 20-40 s. Native cancel took about 6.1 s because `panorama_core.cpp` checks `isCancelled()` only between stages and `estimateTransform`/`composePanorama` are single OpenCV calls; replacing that pipeline is deferred until the stall is measured per stage and a quality-preserving change is scoped. Production Back and pause: `isPanoramaBackOwned()` intercepts Back and `handleOnBackPressed` calls `cancelPanoramaCapture()`; `onPause` calls `closeCamera()`, which also calls `cancelPanoramaCapture()` (skipped only when screen-off recording is retained). Both need `panoramaCapture` to still hold the session while stitching (it does until `retirePanoramaSession`). Before 27788 `debugStartPanoramaStitch` set only `panoramaRendering`, so those handlers had nothing to cancel and the 27782 Home/Back/pause runs finishing the stitch say nothing about production; it now also sets `panoramaCapture`, so the next run qualifies cancel-on-Back/pause, which is still unverified. The synthetic run does NOT qualify: real camera sweep capture/guide, exposure lock/unlock, lens-lock, sensor-fallback, real image content, or user-visible UI state. Stale `cache/panorama/debug-*` dirs from the rejected 27782 runs are intentionally left (no clear-data/reinstall). Night-sky admission: the saved global interval is never modified; `TimelapseCaptureSpec.nightSkyAdmissionInterval` raises it to at least 45 s for both the UI spec and the capability path, and a plan conflict now reports the actual interval and exposure. A failed debug start releases only its own session overrides (focus and prefs) via `DebugSession.release()`.
- Lapse disk budget (`LapseDiskBudget`, host-tested): at start logs `Lapse disk budget: need~X MiB free=Y MiB` and toasts a non-blocking warning if run estimate + 512 MiB floor exceeds free space; after each accepted shot, free space below the floor (minus the last frame size) stops the timelapse cleanly with a toast. Per-frame files are deliberately NOT deleted during the encode pass: normal timelapse frames are the user's saved gallery stills. Not live-verified.
- Stop while the device is closed (27766, `IdleClosePlanner.reopenOnStop`): live-checked with the setting on at 60 s: 8 shots saved over 8 min; a shutter tap during the closed window stopped the interval, reopened the camera 2 s later (preview rendered, shutter idle) and no stray shot followed. Also: setting-off 60 s run saved 3/3 on 27761. Panorama full-res stitch has a pre-check (`PanoramaMemoryBudget`, 3.5 GiB default) that fails early with a clear message. Observed, not fixed: the Video BITRATE chip drifted from Auto 300M to 50 and later 30 Mbit/s after Photo/Video tab switches (per-mode saved snapshot suspected); needs a follow-up.
- NOT done: closing the camera device (only the repeating request stops). NOT measured: battery %/h and thermals. The test phone is USB-powered over adb, so the battery counter cannot show drain without unplugging it.
- Known bug (investigate, not fixed): launching via the Photon Gallery launcher alias (`.gallery.ui.GalleryActivityLauncher`) can fail with "No app can perform this action"; launch via `.ui.SplashActivity`.

## Screen off recording (SOR)
- Top-bar chip "SOR" (legacy persisted control id `stealth`, not user-visible). Works identically when tapped before or during a recording: recording is armed on a recorder-only session plus the `ScreenOffRecordingService` foreground lease, so it survives the Power button as one continuous clip. Mid-recording entry only drops the preview target from the repeating request (`CaptureController.setScreenOffPreviewDetached`); no session reconfigure.
- Settings > Video "Show recording indicator during screen off recording" (`pref_video_screen_off_indicator_key`, default ON): ON shows a black screen with a single pure #FF0000 dot (3.5 dp radius, blink 1.5 s on / 0.5 s off) confined to the four corner zones, jumping to a different corner with jitter every 25 s (`RecordingIndicatorPlanner`). The overlay draws nothing else (no text). Warning state (recorder stopped): larger, fast blink, auto-exit after 6 s. OFF leaves the screen to Power.
- Window brightness is 0.3 (a 0.01 override made the dot invisible). Exit: double-tap, or long-press of a volume key; all volume key events are consumed while the overlay shows. Power+Volume-Up (ringer vibrate shortcut) is handled by system policy and cannot be blocked by the app.
- Live-verified (27700/27701, landscape): dot on/off x before/during recording, Power off 60 s, one continuous clip. Not yet verified: portrait screenshots, warning-state live check, battery comparison.
- Battery method (root, test phone only): `mmi_charging_enable=0` makes the phone run on USB passthrough, so usb V x I is whole-phone power; full capacity `charge_full` = 7050000 uAh. Always restore `mmi_charging_enable=1`. Do not drive Developer options UI to toggle Rooted debugging without the user present.

## Lapse output, queue and files (27709-27712)
- One media folder: everything user-facing lives in DCIM/Camera (`LegacyFolderMigration` moves old files in place; logs/tuning are app-private). Hyperlapse output is `HYPERLAPSE_<date>_<time>_<speed>x.mp4`; pending sources are `HYPERLAPSE_SOURCE_*.mp4` with the lapse metadata (speed, fps, size, bitrate, gyro) embedded as a trailing `lpse` MP4 box (`HyperlapseRenderQueue.embed/readEmbedded`). MediaProvider refuses non-media files in DCIM, so the `.lapse` sidecar is an app-private index (`getExternalFilesDir/lapse-queue`) rebuilt by `rebuildIndex` scanning DCIM/Camera; `.done` markers stop re-rendering. Hyperlapse chips (RES, codec, bit depth, bitrate) show the real lapse output, and a blue "N to process" badge opens the Lapse processing list. Needs rig: stabilization-quality judgments.
- Settings > Video "Lapse resolution" (`pref_lapse_resolution`, `LapseResolution`: 1080p30 / 4K30, encoder-gated with a confirm dialog, highest supported on Yes). In Hyperlapse the RES chip shows this value (`CameraControlBindings` wrapper), so chip == saved file. 8K is not offered.
- Settings > Video "Lapse processing" (`LapseProcessingDialog`), the render notification tap, and the share (ACTION_SEND) and open (ACTION_VIEW) target "Photon: Make hyperlapse" (`LapseShareActivity`, only matches pending HYPERLAPSE_SOURCE_* files) start `LapseRenderService`. The lapse metadata (speed, settings) is embedded in the source, so no speed prompt is needed.
- Timelapse is NOT incremental: stills are saved, then `TimelapseMovieEncoder` encodes after stop. Its size/fps follow the top-bar video resolution (chip is truthful) and it is not tied to Lapse resolution. Night-sky timelapse is hardcoded 1080p.
- Open: cold-start RES chip showed the video resolution on 27710 (27711/27712 add refreshes; root cause unknown), "N to process" badge, charge-auto-process, speed prompt / ACTION_VIEW in share-to, bitrate/codec chips still show the video setting in Hyperlapse, live ffprobe of 1080p/4K outputs.

### Lapse: process while recording (live segments)

Opt-in setting `pref_lapse_process_while_recording` (default off). Hyperlapse records in 5 minute parts
(`LapseSegments.SEGMENT_MS`); `MediaRecorder.setMaxDuration` plus `setNextOutputFile` rolls over, and on
`MEDIA_RECORDER_INFO_NEXT_OUTPUT_FILE_STARTED` the finished part is queued as `HYPERLAPSE_SOURCE_*_partN`
with an embedded `lpse` box that carries `session`, `segment` and `last`. `LapseRenderService` renders each
part into app-private `lapse-queue/parts/<session>/` while recording continues; once nothing is recording the
session and no part is pending, `LapseConcat` re-muxes the parts (no re-encode) into one `HYPERLAPSE_*`,
verifies it, scans it and deletes the temporary parts. Sources are kept. Gyro slices share interpolated
boundary angles (`LapseSegments.slice`), so the path is continuous across a join. After a crash the parts that
finished are joined at the next launch (`resumeIfDue`).

Live-verified: `setNextOutputFile` rolls over only on the max file size (not duration), so parts are size-based; three
parts joined into one monotonic 4K HEVC file. Needs phone (not live-verified): A/V timing, concat A/V timing, 3-axis gyro sign/focal calibration, and the timelapse
frame-gap run (`TimelapseEncodeFrameGaps` log line).

Debug: write seconds (10-300) to `Android/data/<package>/files/lapse_segment_seconds` to shorten live lapse
parts for tests. The phone procedure is `scripts/live_lapse_phone_test.sh`.

## Debug lapse control (phone tests)

`DebugLapseReceiver` (action `com.particlesdevs.photoncamera.DEBUG_LAPSE`) is exported but needs the DUMP permission
(adb shell only) and is ignored unless `files/lapse_segment_seconds` exists. Extras: `mode` (hyperlapse|timelapse),
`speed`, `pwr`, `finishLater`, `segSeconds` (10..300, rewrites the override file), `cmd` (start|stop|status).
It uses the same setters and mode/shutter paths as the UI and logs state under tag `PhotonLapseDebug`.
`scripts/live_lapse_phone_test.sh` drives it unattended; the pan calibration stays a guided manual step.

`cmd=start` waits for the settled preview session (no fixed delay), refuses to start unless the requested mode prefs are
committed, and logs `start recordPath=hyperlapse|video|timelapse`; a path that contradicts the requested mode stops the
recording. The real shutter reads the committed prefs synchronously in `VideoStart`, so a quick mode switch followed by
a tap cannot pick a different path; it is only rejected ("not ready") while the session reconfigures.

Timelapse failure handling: interval capture requires the RAW provider path (a RAW-capable back camera with RAW or
RAW + JPEG output). If a shot fails (for example camera id 2 on the RAW-less provider path), the timelapse session is
cancelled and cleared (`TimelapseCaptureSession.abandoned()`), so `timelapseActive` resets, and the user gets the
conflict dialog offering to switch the output format to RAW + JPEG (No changes nothing). The camera is not switched
automatically. The frame-gap run (`TimelapseEncodeFrameGaps`) must use a RAW format on a RAW-capable back camera.

## Incremental ESD4D merge: design notes (offline, not implemented)

Today `ESD4D.runMerge()` needs the whole burst before it starts: f16 convert (now parallel, `preUploadMs`), a scan of all frame exposures (`minExp`, `lowCnt`), `buildNoiseBlendFrame` over up to `noiseBlendMaxFrames` frames, the noise histogram/fit, hot pixels, brightmap, then one merge loop (`mergeAlign` -> optional kernelnet join -> `combine`) per frame against the base. `StreamMergePlanner` already picks the reference and rejects frames as they arrive (shadow mode matches batch, 3/3 so far).

Staging that keeps output equal to batch:
1. Per frame on arrival (already possible): f16 convert and texture upload; record exposure/ISO. Free the raw once converted.
2. After the reference is chosen (first K frames, planner decision): build base, noise blend frame, histogram/fit, hot pixels, brightmap and start KernelNet. These need only the reference plus the first `blendFrames` frames, so wait for max(K, blendFrames) frames, not the whole burst. `minExp`/`lowCnt` need all frames; check which downstream parameters really use them before moving this (open question: if they affect combine weights, hold combine for frames beyond K until the exposure set is final, or fall back to batch).
3. Merge loop per frame as it arrives, in arrival order. `combine` accumulates, so order matters only if weights are order dependent; verify with the byte compare below.
4. `finish()` disagreeing with the planner (a later frame beats the reference by the margin) -> discard the accumulation and rerun batch.

Acceptance: flag off is byte-identical to today; flag on gives the same DNG/JPEG bytes as batch on a still scene (compare files before deleting, tracked on the phone A/B list); `mergeMode=stream overlapMs=` logs the overlap; any fallback logs its reason. Host tests: planner decisions on synthetic score/exposure sequences, the stage-2 gate (`max(K, blendFrames)`), no frame used twice or dropped silently.

### Fixed-input merge harness (`BurstReplay`, hidden flags, default off)
- `files/burst_dump` ("1"): `HdrxProcessor` writes the selected burst (per-frame timestamp, size, packedBits, iso, exposure, layerMpy, raw bytes) to `files/burst.bin` just before the merge. Pull it with `adb pull`.
- `files/merge_digest` ("1"): logs `Stage[merge-digest] mergeDigest=<fnv64> bytes=` of the merged raw (`BurstReplay.digest`). Two merges of the same input must give the same digest; that is the byte-identity oracle for batch vs a future stream path.
- `BurstReplay.read/write` round-trips the file (host tested). `burst_dump` now also writes `files/burst_params.bin` (`BurstReplay.MergeParams`: the Parameters fields ESD4D reads — rawSize, cfa, white/black level, whitePoint, iso, exposure, tile/tilesX/alignmentSize, physicalID, noise base model, analog/sensitivity ISO, frameCount; host round-trip tested).
- `files/burst_replay` (text "1".."5" = run count; consumed on start): at app start `BurstReplayRunner` rebuilds the frames and Parameters from both files and runs `ESD4D` with no capture, logging `BurstReplay: replay frames= inputDigest=`, per run `Stage[merge-digest] mergeDigest=<fnv64> run=i/n`, and `replay identical=true|false`. Workflow: shoot with `burst_dump`, `adb pull` both files if wanted, then `adb shell "echo 3 > /sdcard/Android/data/com.particlesdevs.photoncamera/files/burst_replay"`, start the app, read logcat tag `BurstReplay`. Replays disable the dynamic noise store (`BurstReplay.replaying`) so runs cannot leak state into each other. Limits: `commonCrop` is not replayed (legacy non-night-crop alignment path), prefs/tunables are read live (keep them unchanged between replays you compare), GPU results are what they are: `identical=false` is a real finding. Host tests cover the file formats, input digest stability and the verdict; ESD4D itself needs the phone (GL), so the two-replay identical result is an on-device check (pending a phone turn with a dumped burst).

## HFR probe (REMOVED after use: it was an exported activity)
The 27738 probe `HfrProbeActivity` (deleted from the tree; see git history, commit 9728015b) ran a normal session at 4K with AE [120,120], once without and once per HFR sensor mode (found in the
vendor `SensorModeTable`, layout `[count, 3, (w,h,fps)*count]`) with the vendor session parameter `ForceSensorMode` set to that index.
It logs real fps from sensor timestamps for 5 s per attempt (tag `HfrProbe`). Arm it by writing the camera id (default 2) into
`Android/data/com.particlesdevs.photoncamera/files/hfr_probe`, close Photon, then
`am start -n com.particlesdevs.photoncamera/.capture.HfrProbeActivity`. The file is consumed on run; no flag, no action.

Probe result (27738, lighthouse, camera 2, 4K, AE [120,120]): without ForceSensorMode 59.8 fps; with ForceSensorMode = index 28 or 38
(the 3840x2160@120 entries found by the parser) 59.8 / 59.6 fps, 0 capture failures. The HAL clamps a normal session to 60 fps
(the parameter is ignored or the index mapping is wrong). No normal-session slow-mo path; keep >60 fps hidden on this device.

## AI denoise early bail
27740 Night HEIC on lighthouse logged `aiTileFallback=30/30` with aiMs ~19 s (each rejected tile also runs a second, blurred pass), then discarded the result.
`AiDenoiseTiler` now abandons the run once the first 4 tiles are all rejected (`aiBail=4/N reject=<reason>` in the fallback log; pixels restored) and records the
first failing `sane()` check (`nonfinite|meanShift|range|residual|roughness|roughBlock`) as `reject=`. The reason is the root-cause lead: read it on the next device run.
AI denoise dark skip: 27742 showed the rejection on a black scene is correct (`meanShift c0 in=0.001 out=-0.254`; the model adds an offset on near-black input), so the 0.05 threshold stays. `AiDenoise.denoise` now skips inference when the largest per-channel mean is below 0.005 (`aiSkip=dark mean=...`).

## Night save-time stages (27745-27747, dark room, tripod, 20 frames)
Capture ~14.1 s (20 x 658 ms exposure, not optimizable); params+pack (RAW scrub) 2286 -> 617 ms after `getRow` bulk unpack, spike min/max early reject and a row-based hot-pixel candidate scan (host-tested exact: `TemporalSpikeScrubTest`; the replay dump is taken after the scrub so mergeDigest cannot cover it); frame-select ~0.15 s; esd4d.Run ~1.8-2.1 s (merge loop ~1.4 s = ~30 ms mergeAlign + ~40 ms combine per frame, ~3 ms gaps, so GPU-bound; no digest-safe change found); post+encode ~1.6 s. Saved 20.5 -> 18.2 s.
Logcat's main ring buffer is only 256 KiB: a Night shot's early lines (scrub) are evicted within ~a minute. A "missing scrub log" on the first shot after install is eviction, not a skipped scrub (the scrub runs whenever a night policy and >=3 frames exist).


## HAL-independent face source (offline, unverified live)

With AF AREA = Person and no Camera2 face in the result, `CaptureController.scheduleFrameFace` copies the preview (PixelCopy, 1/8 size, every 400 ms, only while Person AF is on and Camera2 reports no face) into an RGB_565 bitmap and runs `android.media.FaceDetector` (framework, no ML Kit). `EyeFaceBoxes.derive` (host-tested) turns its eye midpoint and eye distance into the face box and a left-eye box; results older than 800 ms are dropped. The fallback face draws brackets and the eye square but does not drive AF. Live check pending: face in view, no face, and CPU cost.
- **Panorama reliability/quality (offline, synthetic-only evidence; handset unqualified).** Native: sensor-guided fallback `valid`/weights/overlap scoring come from remap coverage (white mask warped with the same maps); phase correlation is windowed by coverage(a)&coverage(b); its divide bug (epsilon added to channel 0 only) is fixed; it now applies per-frame overlap gains (valid, unclipped pixels only, chained, centred, bounded 0.75-1.33, never lifted into highlight clipping). It is not tagged as a panorama. OpenCV result is rejected (next attempt, then fallback, logged reason) when `component()` registers fewer frames than supplied or the result is degenerate. OpenCV exposure compensation is BlocksGainCompensator wrapped to bound per-pixel gain to 0.75-1.33. Auto-crop uses the stitcher warp-validity mask (`resultMask`): largest inscribed rectangle proposed on a downsample, then verified against the full-resolution mask (edges pulled in until fully valid; skipped with a note if none, or if it would lose >20% width / >50% height); darkness is never consulted. GPano is written only when the native code reproduced the stitcher canvas from its cameras (SphericalWarper::warpRoi with the median focal scale / workScale) and the crop sits inside the sphere: it carries the exact full size (2*pi*scale x pi*scale), crop left/top and size, and no PoseHeading (no compass claim); otherwise no GPano. Acquisition: `PanoramaFrameQuality` is guide-only: a soft frame (Laplacian variance < 45% of the sweep median) only shows a "Pan slower" toast and is still admitted by the gyro guidance; undecodable frames give no hint and never enter the median; save-time yaw drift is not used (it measured normal panning plus save delay, not exposure blur); the early partial-stitch cutoff after consecutive guidance rejections is 8 (announced). Host evidence: `scripts/host_panorama_native_check.sh` (synthetic scenes, host OpenCV 5: placement consistency, exposure-step flat field 31 -> 0, highlights, black pixels, empty borders) plus `PanoramaFrameQualityTest`/`XmpGPanoTest`. Not qualified: real handheld sweeps in both directions, mixed light/low texture, RSS/cancel (~6.1 s)/metadata on the handset, and GPano placement against a real viewer.
- Panorama auto sweep axis (host only): the guide stays neutral (`detecting_direction`, `ambiguous_diagonal`) until the camera moves >= 7% of the field of view along one image axis with >= 2x the cross-axis movement (each axis normalised by its own FOV; roll and too-fast ticks never latch). `PanoramaCaptureSession.latchSweep` then latches `PanoramaAxis` and a signed direction for the whole sweep; overlap, reversal (`wrong_direction`), exceeded-step and cross-axis drift (`pitch_drift` for horizontal, `yaw_drift` for vertical) apply to the latched axis only. Horizontal = Δheading, vertical = Δelevation (= -pitch; the sign is derived from the rotation-vector convention, not verified on a handset). `CaptureController` derives horizontal/vertical FOV from the JPEG orientation (portrait swaps the sensor sides). The stitcher is given sweep-axis angles and the axis FOV; native rotates vertical frames 90° clockwise on load, runs the one existing pipeline (feature stitch, sensor fallback, auto-crop) and rotates the result back. Vertical output carries no GPano (not an upright equirectangular projection) and the manifest records `sweep_axis`/`sweep_direction`. Horizontal behaviour and output are unchanged. Evidence: `PanoramaAutoAxisTest` (four directions, portrait/landscape FOV, jitter, diagonal, reversal, drift, vertical dot), `PanoramaManifestTest`, and `scripts/host_panorama_native_check.sh` (synthetic vertical feature stitch and vertical sensor fallback: orientation, crop, no GPano). Not qualified: real handset sweeps up/down/left/right in portrait and landscape, the elevation sign on a real device, overlay appearance.
- Panorama axis limits and handset matrix: native now accepts a sweep-axis FOV of 10-120° for vertical sweeps and keeps 20-120° for horizontal (host check: 12° vertical accepted, 12° horizontal and 9° vertical rejected). Handset sweep matrix must add: physical left/right/up/down sweeps in portrait and landscape confirming the latched direction and guide arrow match the motion (host fixtures do not prove physical direction), the elevation sign (tilt up must give a positive elevation delta), and the logged horizontal/vertical FOV against the lens/JPEG orientation. 27793 and its follow-up are not promoted into the current image.

## High-resolution Photo (qualified, not offered, 27805)

Find X9 Ultra: `dumpsys media.camera` lists ULTRA_HIGH_RESOLUTION_SENSOR and
maximum-resolution JPEG/YUV sizes (8160x6128, 6560x4928) for the hidden HAL
devices 1-5, but the public Camera2 characteristics return an empty
`SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION` for the logical camera 0
and for every physical member (1-5), measured on the device with
`maxResJpegSizes()`. Camera2 therefore cannot admit a max-resolution stream
(`SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION`), and the existing hi-res path in
`CaptureController` correctly never offers it. Main and 3x also fail IFE
allocation in the 200 MP/50 MP HFR modes (see above). Decision: keep the
12.5 MP (1x) and 12.6 MP (3x) defaults. The offer appears automatically if a
future build exposes the map, because `PhotoResolutionOptions` already merges
the `max:WxH` ids and falls back with a toast.
