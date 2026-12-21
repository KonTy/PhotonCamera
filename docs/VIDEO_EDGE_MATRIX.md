# PMA110 regular-session edge matrix — 2026-12-21

[1× measured CSV](VIDEO_EDGES_1X.csv) contains 68 distinct attempts, including all
42 initial boundaries: 8K 60/30/25 and 4K 120/60/30/25, APV and HEVC Main10,
200 Mbit/s requested, SDR preview, HDR10 PQ preview, and PQ recorder-only.
The other 26 cover 4:3 full-height and bitrate changes. Camera ID 2, STEADY Off,
Android 16 Lighthouse. No extrapolation between cameras, rates or preview paths.

There are **152 distinct initial cells** across the four physical rear cameras.
60 passed the short screen without a large timing gap, 50 met average cadence
with gaps, 36 missed rate, and six could not start. All 146 finalized files
decoded with audio. Counts exclude separate menu regression clips and retries.

[0.6× measured CSV](VIDEO_EDGES_0_6X.csv) covers the same 28 boundaries as 3× on
physical ID 3. The 120 fps regular-session requests returned ~59.83 Camera2
results per second. Some 60 fps requests measured within a few thousandths of
the 2% threshold. Do not round a marginal failure into a pass.

[18-second rechecks](VIDEO_EDGES_RECHECK.csv) retain the longer APV trials
separately. On ID 3 the 60/30 requests reached 58.91/29.51 fps, with one gap
per take and zero reported buffer losses. On ID 4, 8K60 SDR reached 59.23 fps,
4K60 PQ reached 59.23 fps, but 8K60 PQ missed rate again (57.565 fps, 35 gaps).
Short UI checks can vary: one 3× SDR 8K60 take reached only 57.95 fps. The
18-second production menu retest reached 59.06 fps. These are not endurance claims.

Build 28935 production UI, main lens, `--case measured` and `--matrix`: 8K60
APV PQ (preview paused) 58.87 fps; 4K60 APV PQ (preview active) 59.53 fps;
4080×3064 Main10 59.69 fps and 4K60 Main10 59.73 fps in the measured case.
The separate matrix recorded 8K → 4:3 → Scope → 8K at 59.53/58.86/59.73/59.73
fps. Audio, playback and timeline checks passed. Preview shutter monitoring
still saw intermittent 1/60 results after a 1/120 request; verify separately.

[3× measured CSV](VIDEO_EDGES_3X.csv) covers 28 more attempts on physical ID 4.
At the 200 Mbit/s target, 8K60 APV SDR recorded at 59.695 fps with preview,
whereas 8K60 PQ recorder-only reached 57.322 fps. Offer the tested 30 fps HDR
alternative rather than labeling 57 fps as a verified 60. HEVC 4K60 PQ with
preview recorded at 59.003 fps with three gaps. Earlier sustained 3× failures
override a short pass when the exact settings overlap. No named concert preset
is rewritten from a trial.

[9.8× measured CSV](VIDEO_EDGES_9_8X.csv) is another 28 attempts, physical ID 5.
HEVC 4K60 preview averaged 59.92 fps for both PQ and SDR. Requesting 4K120 on
this camera yielded only 29.90–30.06 fps, **lower** than asking for 60. At 8K
both SDR encoders reached the 60 fps tolerance while PQ reached about 55 fps.

* On 1×, 29 passed the short timing and format screen, 20 averaged within 2% but had
  timing gaps, 13 missed rate, six could not start. `gaps` counts encoded PTS
  intervals >1.5× the **requested** frame period, not sensor drops. Thus a 60 fps
  file requested at 120 shows a gap at virtually every frame. Zero gaps is not
  evidence of unique frames or scene motion.
* APV 8K60 HDR10 shared preview failed `endConfigure` (-38). Recorder-only
  delivered 59.932 fps over 64.656 s (7 timing gaps), 10-bit 4:2:2, BT.2020/PQ,
  stereo AAC. Actual video rate was 1330.78 Mbit/s, not the 200 Mbit/s requested.
  A modal warning intercepted the first Stop tap in the trial build. The released
  UI now indicates paused preview without putting a dialog over the shutter.
* HEVC Main10 SDR 4K60 with preview met the rate target at **every** profile
  step (15/30/50/100/130/150/200 Mbit/s). HEVC HDR10 4K60 missed rate at all
  four tested targets (50/100/130/200). APV 4K60 HDR10 with preview reached
  59.704 fps with two gaps. SDR 4080×3064 HEVC Main10 delivered 60.04 fps at
  all seven targets, despite a 33.3 ms advertised minimum frame duration.
* All six regular 4K120 attempts delivered approximately 60 fps. Do not substitute
  synthetic timestamps or claim support. The separate high-speed route has a
  known provider abort; this operator never opens it. See `CAMERA_HANDOFF.md`.
* Measured targets inform optional device profile routes. `supported` means a
  usable size/codec/color/rate route, not guaranteed bitrate, perfect cadence,
  sensor precision, or sustained qualification. The CSV separately records
  measured video bitrate and percentage deviation. All finalized files were
  probed and decoded with audio. Tags alone cannot verify optical dynamic range,
  mastering metadata, or perceptual synchronization.

## Reproduction

`tools/video-lab/edges.py --plan FILE` generates the full 5,544-row **candidate**
grid per lens from the JSON profile. APV is 4:2:2 and HEVC is 4:2:0. A color
candidate is not evidence the encoder implements it. Unsupported routes and
unknown cells are not overwritten by successes at larger dimensions.

The operator takes the exclusive PMA110 lock, checks camera/audio idle, provider
identity, storage, battery and thermal state, then uses the visible Video shutter.
Requires an unlocked test phone in landscape, ordinary Video, neither a saved
special recording mode nor a running capture. `--lens 3x --camera 4` selects and
checks the physical telephoto camera. A gated, short-lived request sets the next
take's exact regular-session inputs. It cannot start recording by itself, use
CHS, or persist the trial settings. The runner selects STEADY Off; test media
remains on the phone. Stop and inspect errors before testing another batch.

```bash
python tools/video-lab/edges.py --results /tmp/opencode/take.jsonl \
  7680x4320:60:apv:hdr10:200:recordOnly 3840x2160:60:hevc:sdr10:200:preview
python tools/video-lab/edge_report.py --full --output /tmp/opencode/results.csv /tmp/opencode/take.jsonl
python tools/video-lab/edges.py --covered /tmp/opencode/results.csv --next 4 --results /tmp/opencode/next.jsonl
python scripts/verify-photoncamera.py --case measured
```

`--next` runs a bounded batch only when explicitly requested. Give `--covered`
the previous report for the same device/firmware. It skips both passed and failed
attempts, never a different lens or preview route. Keep rejected cells in the
report and rerun them by explicit ID only after addressing the failure.

The last command exercises the production picker and real finder, not the one-take
operator. Keep the separate `--matrix` photo/video and `--case integrity` checks.
Do not count a startup failure as an encoder ceiling or a menu label as a pass.
