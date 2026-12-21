# PMA110 video mode evidence — 2026-12-20

Selected observations, not a whitelist. A recording proves only the tested route.
Do not infer stabilization quality, sustained cadence, sensor coverage or another
lens/codec from a short encoded clip. A 4:3 crop of 16:9 is not full sensor.

| Aspect | Encoded size | Requested fps | Route | Observation | Source |
|---|---|---:|---|---|---|
| 16:9 | 7680×4320 | 60 | HEVC, STEADY Off | 59.78 fps | 28915 framing |
| 16:9 | 7680×4320 | 60 | GPU Super Steady | 49.74 / 46.63 fps, below target | 28896 / 28901 |
| 16:9 | 7680×4320 | 30 | APV 4:2:2 | ~29.7 fps | CAMERA_HANDOFF, APV live results |
| 16:9 | 3840×2160 | 30 | APV 4:2:2 | 241 frames in 8 s | CAMERA_HANDOFF, APV live results |
| 16:9 | 3840×2160 | 60 | APV 4:2:2 | Start rejected by route validation; hardware limit unproven | CAMERA_HANDOFF, APV live results |
| 16:9 | 3840×2160 | 30 | HEVC | 29.97 / 30.11 fps | 28915 framing / 28917 first |
| Scope | 3840×1608 | 30 | HEVC | 29.94 fps | 28915 framing |
| 4:3 | 4080×3064 | 30 | HEVC | 29.93 fps | 28915 framing |
| 4:3 | 4080×3064 | 60 | regular | Untested at 60; app caps at 30, matching advertised period | camera 2, PRIVATE |
| 4:3 | 2560×1920 | 60 | regular | Advertised, recording unverified | camera 2, PRIVATE |
| 4:3 | 7680×5760 | 60 | regular | Not advertised; no verified clip | camera 2, PRIVATE |
| 4:3 | 8160×6128 | 60 | maximum resolution | Listed at ~10 fps only, no verified video; known provider failure on native YUV/JPEG still route | camera 2, maximum-resolution PRIVATE |

Camera metadata: `dumpsys media.camera -v 2`, **vendor_qti/2** static section,
`android.scaler.availableMinFrameDurations` and `…MaximumResolution`, format 34.
The regular table also omits working 7680×4320. Absence alone is not proof of failure.
`VideoFraming.largest` excludes widths above 4096 and `CameraQuickSettings`
selects 3840×2160 on return to wide. These are picker policies, not measurements.

`tools/video-lab/matrix.py` generates 480 planned combinations for two 16:9
sizes, four frame rates, four color modes, five bitrates and three chroma modes.
It initializes `actual_recording_tested` to false. `scripts/verify-photoncamera.py
--case framing` samples actual outputs; its `--matrix` is a UI regression, not a
Cartesian sweep. For any newly qualified mode record the build, camera ID, codec,
color, stabilization, exact dimensions, requested and delivered fps, and duration.
