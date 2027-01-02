# Smooth lens changes during video: research

Researched 2026-12-23 on the OPPO Find X9 Ultra (PMA110). Research only: nothing here
has been tried on the phone, and no app code was changed.

## Recommendation

1. Try the lens alignment already in the phone's camera driver (HAL), by requesting
   OPPO's video session mode. This may need no code change.
2. If that fails, correct the jump in the app's GPU recording path, up to 4K60 first.

## Problem

Video records through logical camera 0 (physical 3=0.6x, 2=1x, 4=3x, 5=9.8x) and zooms
with `CONTROL_ZOOM_RATIO`. The picture jumps in size and position when the HAL changes
lens. Reported: a very large jump between 1.0x and 1.1x with STEADY Standard
(`PREVIEW_STABILIZATION`), and about 16% in size at 3x on a close subject without
stabilization. `activePhysicalId` is not reported in Standard.

## Findings

- The build ships OPPO's alignment node (`com.oplus.node.mvgsat.so`, `libsat.so`,
  `mvg_sat_config.json`, `OplusSATVideo.xml`). This phone's factory stereo calibration
  is present in `/mnt/vendor/persist/camera/*StereoParams*.bin`.
- `CameraHWConfiguration.config`, `[MvgSatSettings]`: `useVideoStrategyMode = 0x800B; 0x8021`
  (30 and 60 fps). The app was seen running in operation mode 0. Whether mode 0 gets any
  alignment is not known.
- `[SATSwitchRatio]`: the video rules switch at 0.9667 / 2.9764 / 9.8494, the ordinary
  rules at 1.0 / 3.0 / 10.0. So 1x is already on the main lens under the video rules.
  This may explain the 1.0x to 1.1x jump; not proven.
- `LENS_POSE_ROTATION`, `LENS_POSE_TRANSLATION` and `LENS_DISTORTION` carry no
  per-lens data (same rotation, zero translation and distortion on every lens), so a
  warp cannot be derived from them.
- From the intrinsics the real ratios are 0.593 / 1 / 2.963 / 9.81. Labels explain only
  about 1% of the 16% jump. The rest probably depends on subject distance, so one fixed
  correction will not work.
- The app already warps frames between camera and encoder: `EisGlRenderer` (Super steady)
  and `AutoFrameGlRenderer`. Both use 8-bit EGL configs, and Super steady refuses HDR.

## HAL switches

| Setting | Verdict |
|---|---|
| Session mode `0x800B` (32779), `0x8021` (32801) | Best candidate |
| `com.oplus.is.sdk.camera.package`, `camera.mode`, `original.zoomRatio` | Advertised session keys on camera 0. Add one at a time, only if the mode alone is not enough |
| `com.qti.chi.transitionMode` | Appears to select in-sensor zoom modes, not a visual transition |
| `PhyCamFOVMargin`, `com.qti.node.sat`, `spatialAlignmentTransform` | Internal, not advertised to apps. Leave alone |

Crash risk: on 2026-12-23 the phone held 28 camera provider SIGABRT reports from that day,
all through `ChiMulticameraBase::OnNotifyMessageCallback`; the trigger is unknown.

## Options

| Option | Smoothness | Formats | Main risk |
|---|---|---|---|
| A. OPPO video mode in the HAL | Potentially closest to stock; unproven for this app | 4K30 first, then 4K60 and HDR. OPPO's stabilization table lists 8K as single-lens only | Provider crash or refused session |
| B. Correct the jump in the app | Hides most of the size and position jump; near objects may still shift | 4K30 and 4K60 SDR first | Heat, dropped frames, slight crop |
| C. Two lenses streaming, cross-fade | Can blend live; near objects may ghost | Unknown | Most heat and complexity |
| D. Hide the switch inside a quick zoom | Jump remains, less obvious | All | Low |

Cost of B:

- 4K60 is about 500 million pixels/s per pass. No speed test of the warp was found.
- 8K30 is twice that, untested. 8K60 GPU Super steady measured 46.6-49.7 fps
  (`VIDEO_MODE_EVIDENCE.md`), so leave it alone.
- HDR10/HLG and APV need a 10-bit path. The GPU lists
  `EGL_EXT_gl_colorspace_bt2020_hlg`, `EGL_EXT_gl_colorspace_bt2020_pq` and
  `GL_EXT_YUV_target`. 4K60 APV was rejected at start.
- Standard stabilization does not report the active lens, so the switch would have to be
  detected from the picture.

## Open-source projects

No Android camera app was found that aligns or blends lenses in recorded video.

| Project | Licence | Use |
|---|---|---|
| [Open Camera](https://opencamera.sourceforge.io/history.html) | GPL-3.0 | Smooth zoom slider (release notes only checked) |
| [Aperture](https://github.com/LineageOS/android_packages_apps_Aperture) | Apache-2.0 | Animates the zoom ratio only |
| [GrapheneOS Camera](https://github.com/GrapheneOS/Camera) | MIT | Ordinary zoom in the parts checked |
| [Jetpack Camera App](https://github.com/google/jetpack-camera-app) | Apache-2.0 | Leaves switching to the HAL |
| [Zoomify](https://github.com/Houssam-2021/Zoomify) (iOS) | PolyForm Noncommercial | Blur and cross-fade idea, described for preview |
| [ZoomGS](https://github.com/ZcsrenlongZ/ZoomGS), [DCSZ-v2](https://github.com/hitfanjj/DCSZ-v2) | None found | Research on this problem; do not copy code |
| [RIFE](https://github.com/hzwer/ECCV2022-RIFE) | MIT | In-between frames; not proven live at 4K |
| [Grafika](https://github.com/google/grafika) | Apache-2.0 | Example of recording through GL |

A copy of Qualcomm's CamX/CHI source is on GitHub with no licence shown. It was not opened
and should not be used. Cross-fading between lenses in video is covered by at least one US
patent ([US10706518](https://image-ppubs.uspto.gov/dirsearch-public/print/downloadPdf/10706518));
check before publishing option C.

## Test plan

1. **Baseline.** Film a detailed scene at about 0.5 m, 2 m and far away. Cross 1x, 3x and
   9.8x both ways with STEADY Off and Standard. Older clips predate the frame-paced zoom
   change and gave unreliable measurements.
2. **OPPO mode.** 4K30 SDR with Session Type (SDR) = 32779. If stable, 4K60 with 32801, then
   HDR using Session Type (HDR). Use normal recording: Video Lab forces session type 0.
3. **Decide.** Suggested pass: size jump under 3%, position jump under 1% of picture width,
   no new dropped frames, no provider crash in 50 crossings. On any crash, clear the
   setting (empty = default) and stop.
4. **Only if step 2 fails.** Prototype B at 4K30, then 4K60: match the first new-lens frame
   to the last old one, then ease the correction away over about 10 frames.
5. **Extend** to HDR and 8K30 only if speed and heat pass. Leave 8K60 unchanged.
