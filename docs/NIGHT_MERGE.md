# Night and astro merging: research and targets

## Sources

| Work | What it contributes |
| --- | --- |
| Hasinoff et al. 2016, [Burst photography for HDR and low-light](https://hdrplusdata.org) | Same short exposure for every frame; sharpest of the first 3 as reference; coarse-to-fine tile alignment; noise-aware Wiener merge per frequency band. |
| Liba et al. 2019, [Handheld mobile photography in very low light](https://arxiv.org/abs/1910.11336) | Motion metering; per-tile mismatch maps; stronger merging where static, weaker where moving; extra spatial denoise where less was merged. |
| Wronski et al. 2019, [Handheld multi-frame super-resolution](https://github.com/Jamy-L/Handheld-Multi-Frame-Super-Resolution) | Per-pixel robustness mask from a noise model; motion prior from alignment variance. |
| Google 2019, [Astrophotography with Night Sight](https://research.google/blog/astrophotography-with-night-sight-on-pixel-phones/) | At most 16 s per frame and about 15 frames; hot and warm pixel removal within and across frames; sky segmentation; post-shutter viewfinder; long autofocus frames or infinity. |

Open implementations are for reading only until their licence is checked
(the IPOL HDR+ code is CC-BY-NC-SA and cannot be copied here).

## Targets

### Exposure (decides most of the result)

- Measure scene and camera motion before the shutter; cap per-frame exposure so
  blur stays within a set number of pixels (`t = B / v_min`).
- Liba's caps: 333 ms handheld, 1 s when the phone is steady. Total at most 6 s.
- Astro: at most 16 s per frame, shorter on long lenses so stars stay points.

### Merge

- Reference frame is the sharpest, never a late or blurred one.
- Tiles of 16/32/64 px, larger as noise rises.
- Mismatch per tile `m = d^2 / (d^2 + s*sigma^2)`, `s = 0.5`, from the noise model.
- One merge weight for all colour channels (minimum across channels) to avoid
  colour artefacts.
- Spatial denoise follows the number of frames actually merged in each tile.

### Astro

- Align sky on stars and ground separately; never one transform for both.
- Remove hot and warm pixels before alignment, or they move with the stack.
- Show each long frame on screen as it arrives.

## Measuring

A change counts only if it improves a repeatable comparison on the same saved
burst: noise in flat static areas, sharpness on static edges, and no ghosting on
moving content. Real sky and moving-subject checks need a person on site.

## Current pipeline

Night merges equal-exposure RAW frames: hot-pixel and spike clean-up, blur
rejection, sharpest reference, Halide tile alignment (translation, one vector
per 32 px), noise-model deghosting with a 3 sigma clip, then denoise, tone
mapping and optional NAFNet.

### Fixed (2026-12-22), not yet judged on real night scenes

- Both RAW clean-ups removed stars; a lone bright pixel is now a defect only if
  its light does not spread to neighbouring pixels.
- The warp rounded vectors down, moving tiles 2 px on jitter around zero.
- The non-Night merge had swapped `smoothstep` arguments.
- The Astro exposure rule was unreachable behind the 1 s long stack. Now at most
  16 s per frame and about 2 minutes in total.

### Open

- No astro alignment on stars, no sky and ground separation.
- Later clean-ups (warm pixel, impulse, dark speckle, NAFNet) can still remove
  faint stars.
- Merge weight counts frames, not accepted samples per pixel, so moving areas
  are under-denoised.
- No motion metering; handheld exposure comes from fixed presets and gyro.
- Exposure energy comes from the preview, so very dark scenes may be too dim.
- Suspected half-tile offset in the vector field; needs a synthetic test.
- Chroma denoise is skipped if NAFNet is enabled but fails.
- No offline replay of the real Night path on saved RAW bursts.
