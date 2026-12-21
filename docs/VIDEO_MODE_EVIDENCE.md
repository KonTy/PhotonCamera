# PMA110 video mode evidence — 2026-12-21

See the [edge matrix](VIDEO_EDGE_MATRIX.md) for direct APV and HEVC camera trials,
including 8K60 APV and 4K120 requests. Earlier failures below are route-specific.

Selected observations, not a whitelist. A recording proves only the tested route.
Do not infer stabilization quality, sustained cadence, sensor coverage or another
lens/codec from a short encoded clip. A 4:3 crop of 16:9 is not full sensor.

| Aspect | Encoded size | Requested fps | Route | Observation | Source |
|---|---|---:|---|---|---|
| 16:9 | 7680×4320 | 30 | 1× APV 10-bit 4:2:2 + AAC | 26,138,184,258 bytes, 29.99 fps, video 264.878378 s, audio 264.874667 s starting 71.708 ms later. Full decode, no timestamp corrections. Separate short APV/HEVC takes had non-silent AAC. | 28925 integrity --seconds 265 |
| 16:9 | 7680×4320 | 30 | 1× APV 10-bit 4:2:2 + AAC | 49.88 s, 4.92 GB, 29.97 fps; repeat 29.81 fps. AAC starts 66/67 ms after video. Both tracks strictly increasing, full decode, no timeline corrections | 28925 integrity |
| 16:9 | 3840×2160 | 60 | 1× HEVC Main10 + AAC | 60.17 fps, Camera2 zoom ratio 1→2.963→1 without camera reopen, ~7.84 s | 28925 zoom |
| 4:3 | 4080×3064 | 30 | 1× HEVC Main10 + AAC | 29.96 fps, back to 7680×4320 at 60.04 fps after Scope | 28925 framing |
| 16:9 | 7680×4320 | 60 | HEVC, STEADY Off | 59.78 fps | 28915 framing |
| 16:9 | 7680×4320 | 60 | HEVC Main10, STEADY Off | 60.04 fps before switching, 58.93 fps on return from Scope | 28921 framing |
| 16:9 | 7680×4320 | 60 | 3× camera 4, HEVC Main10 SDR 130 Mbit/s, STEADY Off | 3236 frames / 54.141 s, 59.77 fps, 12 PTS gaps >25 ms (max 50.02 ms), AAC | 28921, auto shutter after lens change |
| 16:9 | 7680×4320 | 60 | 3× camera 4, Concert Tripod, Main10 SDR 130 Mbit/s, STEADY Off, 1/120, Auto ISO | 20 s clips at 59.49 / 58.52 / 59.68 fps; 11 / 31 / 7 PTS gaps >25 ms; AAC; recording exposure 8,333,330 ns | 28923, final `--case concert` decoded; not drop-free or a sustained concert test |
| 16:9 | 7680×4320 | 60 | GPU Super Steady | 49.74 / 46.63 fps, below target | 28896 / 28901 |
| 16:9 | 7680×4320 | 30 | APV 4:2:2 | ~29.7 fps | CAMERA_HANDOFF, APV live results |
| 16:9 | 3840×2160 | 30 | APV 4:2:2 | 241 frames in 8 s | CAMERA_HANDOFF, APV live results |
| 16:9 | 3840×2160 | 60 | APV 4:2:2 | Start rejected by route validation; hardware limit unproven | CAMERA_HANDOFF, APV live results |
| 16:9 | 3840×2160 | 30 | HEVC | 29.97 / 30.11 fps | 28915 framing / 28917 first |
| Scope | 3840×1608 | 30 | HEVC | 29.94 fps | 28915 framing |
| 4:3 | 4080×3064 | 30 | HEVC | 29.93 fps | 28915 framing |
| 4:3 | 4080×3064 | 60 | regular | HEVC SDR 60.04 fps, APV SDR 59.78 fps despite advertised 30; HEVC HDR10 only 52.84 fps | camera 2, see edge CSV |
| 4:3 | 2560×1920 | 60 | regular | Advertised, recording unverified | camera 2, PRIVATE |
| 4:3 | 7680×5760 | 60 | regular | Not advertised; no verified clip | camera 2, PRIVATE |
| 4:3 | 8160×6128 | 60 | maximum resolution | Listed at ~10 fps only, no verified video; known provider failure on native YUV/JPEG still route | camera 2, maximum-resolution PRIVATE |

Camera metadata: `dumpsys media.camera -v 2`, **vendor_qti/2** static section,
`android.scaler.availableMinFrameDurations` and `…MaximumResolution`, format 34.
The regular table also omits working 7680×4320. Absence alone is not proof of failure.
Since 28921 the aspect picker considers native recorder sizes up to the encoder
edge guard and remembers the previous wide selection for a return on the same
lens. See [video profiles](../app/video-profiles/README.md) for policy vs. evidence.

`tools/video-lab/matrix.py` generates 480 planned combinations for two 16:9
sizes, four frame rates, four color modes, five bitrates and three chroma modes.
It initializes `actual_recording_tested` to false. `scripts/verify-photoncamera.py
--case framing` samples actual outputs; its `--matrix` is a UI regression, not a
Cartesian sweep. For any newly qualified mode record the build, camera ID, codec,
color, stabilization, exact dimensions, requested and delivered fps, and duration.
See [recording integrity](RECORDING_INTEGRITY.md) for the clock failure signatures,
on-device MP4 metadata guard, and offline reference archive checks.
