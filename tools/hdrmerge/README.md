# hdrmerge

Host harness for the 200 MP EV-bracket merge (`HdrRawMerge`).

1. On the phone enable Settings > debug > **Bracket frame DNGs**, take a 200 MP EV bracket.
   Each remosaiced frame is saved as `IMG_<time>_BRK<i>.dng` (BRK0 = metered).
2. Pull them: `adb pull /sdcard/DCIM/Camera/IMG_<time>_BRK0.dng ...`
3. `tools/hdrmerge/run.sh out.dng IMG_<time>_BRK0.dng IMG_<time>_BRK1.dng IMG_<time>_BRK2.dng`
   (`--ghost` enables ghost rejection with the DNG NoiseProfile; `HDRMERGE_HEAP` sets the JVM heap,
   200 MP x 3 needs ~4 GB.)

It prints per-frame exposure multipliers, right-edge vs inner means, centre same-colour noise of
the metered frame and the merge, and writes the merged DNG (metered DNG metadata, patched
BlackLevel/WhiteLevel). `run.sh --selftest` merges a synthetic bracket and checks the noise drops.
