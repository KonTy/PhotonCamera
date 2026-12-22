# PMA110 regular-session edge matrix — 2026-12-21

**Update through 28938:** [SDR follow-up](VIDEO_SDR_CADENCE.csv) adds 17 attempts including repeats.
The 1× 720p120 HEVC SDR8 15 Mbit/s request returned 59.869 Camera2 results/s and
60.04 encoded fps. The same regular path at 240 triggered a provider SIGSEGV in
CamX `ProcessFenceCallback` (15:24:22); the ISP diagnostic reported an MCTFE
output fence timeout. The 28,796-byte partial failed the timeline check. It was
retained. This is distinct from the earlier constrained high-speed abort.
On guarded devices, quick settings, Lab, restored requests and the debug operator
now exclude rates over the profile's regular maximum. Plans keep historical cells;
`--next` skips guarded rates and explicit attempts are rejected before phone access.

### Super slow motion: separate sensor, session and encoder evidence

* Current `dumpsys media.camera` static data: camera 2 `SensorModeTable` includes
  2000×1148 at 480. Qualcomm `CustomHFRConfigurations` lists fixed 480 at both
  1920×1080 and 1280×720. Camera 4 has 1280×720 at 482 in the sensor table and
  480 in the custom stream table. Cameras 3/5 top out at 240. Standard Android
  fixed high-speed lists top out at 240. None is evidence of delivered cadence.
* The existing DUMP/file-gated receiver accepts `rateQuery` (e.g. `2:1920x1080:480`)
  on API 35+. It only queries CameraDeviceSetup with a deferred recorder output
  and reads codec capabilities. Both regular and high-speed queries also accepted
  **999 fps** for 1080p and 720p. Never promote a rate based on these responses.
  Hardware AVC and HEVC advertised 480 but not 490 at those sizes, and 120 but
  not 240 at 4K. The generic codec bitrate range ends at 100 Mbit/s; real video
  can exceed it. No published session key for ForceSensorMode or vendor super-slow
  capture start was found on ID 2. No 480 or 490 session was started.
* `ANDROID_HOME=... python tools/video-lab/burst.py` tests the **encoder alone**
  with synthetic SDR8 and a binary frame index. Each run encodes two seconds of
  input as fast as possible. At 1080p480/100M the device encoded 675 fps HEVC and
  587 fps AVC wall-clock; at 720p480/50M, 965 and 1008 fps. Each decoded all 960
  consecutive IDs. Both also passed 1080p240/50M and 1080p120/30M. These are
  requested bitrates and a simple pattern, not scene quality or sensor results.
  A working vendor session and independently clocked moving target are still
  required before enabling genuine 16× slow motion at 30 fps playback.

### Recording quality controls

1× STEADY Off: 4K60 SDR8/200M lost 9 and 2 buffers in separate trials. SDR8/130M
and SDR8/100M had no gaps in 20-second trials. Main10 SDR/100M and /200M had no
gaps over 20 seconds, but 3 and 5 gaps respectively over 30 seconds on 28938,
with no reported buffer losses. The 28938 picker showed 24/25/30/50/60 for 4K
APV and HEVC. Four UI takes decoded with audio; 8K APV PQ at 58.77 fps narrowly
missed the 2% threshold despite passing the UI smoke check.

The operators now check decoded video for ≥250 ms at ≥99% near-black pixels
(4% luma threshold). This is a lit-scene regression test, not an on-phone filter.
Dark scenes may trigger it. No automatic deletion or recording-time decode.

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

## First working high-speed capture (2026-12-22, camera 2, temporary experiment)

Constrained high-speed, 1920x1080, AE [240,240], temporary app build (not committed;
it only opened the high-speed route for the existing `hfr-240` probe).

| How the sensor mode was chosen | CamX sensor mode | Result |
|---|---|---|
| session tag `...sessionParameters.ForceSensorMode=42` | 0 (full size, 10 fps) | tag ignored, CSID overflow, no frames |
| `overrideForceSensorMode=42` in camxoverridesettings | 42 (2000x1148@240) | 240.4 fps, timestamps 4.167 ms apart |
| `overrideForceSensorMode=43` | 43 (2000x1148@480) | sensor 480.86 fps, app still receives 240 fps |

The override was bind-mounted, then removed. It applies to every camera and mode
while present, so it cannot ship as is: the HAL must select the mode only for a
high-speed session. Frame content uniqueness was not checked (probe clip deleted).

## Slow motion on the flashed image (2026-12-22, build 28959)

The OS now selects the sensor mode for constrained high-speed sessions; no
temporary mounts. Silent 1080p H.264, played at 30 fps.

| Lens | Capture | Frames unique / encoded |
|---|---|---|
| 1x | 240 | 1127 / 1127 |
| 1x | 120 | 572 / 572 |
| 0.6x | 240 | 1136 / 1136 |
| 3x | 240 | 1112 / 1112 |
| 9.8x | 240 | 1120 / 1120 |

480 fps (bind-mounted experiment, not shipped): timing fixed, but only about 74%
of frames arrive (camera skips request batches), at both 1080p and 720p.
