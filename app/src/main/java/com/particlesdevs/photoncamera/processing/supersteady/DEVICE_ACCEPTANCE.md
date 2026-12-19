# Super Steady moving-scene acceptance

**Status: pending physical device qualification. This source lane contains no
simulated acceptance result.**

The canonical integration must connect the package without changing the proven
capture identity. Run this procedure on one verified device/build at a time.
Record the exact device fingerprint, camera id, physical producer id, source
and output dimensions, codec, frame rate, output-plan identity, battery level,
thermal level, and readout duration in the app-generated acceptance manifest.

## Source/frame contract

The integration must provide the package with:

- one producer-proven timestamp domain for camera, gyro, rotation, and flow;
- session-local source sequences starting at zero with no skip or reuse;
- frame timestamps at the start of the first sensor row and an exact readout
  duration through the last row;
- calibrated gyro/rotation samples carrying the same named axis map;
- optical flow whose current timestamp and sequence and reference timestamp and
  sequence exactly match the current/previous source frames; and
- a transform passed to the encoder with the same source sequence, clock
  domain, first-row origin, readout duration, crop geometry, and 1x PTS.

The adapter and estimator reject rather than reinterpret elapsed-realtime,
display, converted, skipped, duplicated, or inferred frame evidence.

## Output ownership

The output store must first reserve a destination exclusively. The encoder
adapter then owns that reservation and exactly one encoder owner. A successful
path writes only contract-checked transforms, finishes the encoder, and commits
the reservation. Any write/open/finish/publish failure or cancellation aborts
and closes both owners; it must not commit, replace, scan, or publish a partial
target. The synthetic package integration and mock ownership tests prove
contract order, 1x PTS, crop/guardrail checks, and rollback behavior; they are
not a substitute for the physical encoder acceptance below.

## Paired input

1. Establish a real route containing a straight walk/run, repeated footfalls,
   steps or uneven pavement, a deliberate 2-3 second pan, a vertical head/hand
   movement, a horizon change, moving people or traffic, static detail, and
   both bright and textured/shaded areas.
2. Capture one continuous physical camera stream with sensor-clock timestamps,
   calibrated gyro and rotation samples, and the same dense optical-flow
   evidence supplied to `SuperSteadyEstimator`.
3. Fork that **identical captured frame/IMU sequence** into two exports:
   - an identity/camera crop output with no stabilization;
   - a Super Steady output using the one-frame-at-a-time transform and crop.
4. Keep the producer, exposure controls, frame rate, codec, bitrate target,
   focal length, and audio source identical. Do not compare two unrelated
   handheld takes, synthetic jitter, or a pre-rendered scene.
5. If a second take is required to check repeatability, use the same route and
   motion pattern, but keep it as repeatability evidence rather than replacing
   the paired-input comparison.

## 8K/4K proof gate

An output may be named 8K-source stabilized 4K only after the exact
`SuperSteadyCapability` contains all of the following:

- the physical producer id and camera id;
- an independently recorded `7680x4320` or larger producer result;
- the same dimensions in the capability and producer proof;
- a device verification record id;
- one shared camera-sensor timestamp domain; and
- matching source/output/codec/FPS/bitrate capability verification.

An advertised 8K size, a derived renderer, a scaled 4K buffer, or inferred
capability is a failure. On a device without this proof, qualify and report the
exact separately verified fallback from the output plan, with its actual source
and output dimensions. Do not label that fallback 8K/4K.

## Pass/fail gates

| Area | Required comparison and gate |
| --- | --- |
| Shake reduction | Track the same set of static scene features in both paired outputs. Stabilized high-frequency translational jitter RMS and 95th-percentile displacement must each be at least 50% lower than the identity output. Confirm the same frames, not just the visually best segment. |
| Deliberate motion | The prescribed pan/vertical move must remain monotonic and complete. Stabilized terminal path position and average velocity must remain within 10% of the identity output; no motion freeze, snap-back, or repeated oscillation is allowed. |
| Horizon and jitter | Over level portions of the route, stabilized horizon error must be at least 50% lower than identity, and there must be no horizon over-correction greater than 2 degrees. No frame may have a transform outside the configured rotation guardrail. |
| Crop and borders | Zero black borders, clamped seams, NaN transforms, or physical-source corner escapes. At every frame, retained width and height must be at least 82% of the physical source and the crop must stay within the configured 18% maximum. Record the largest crop. |
| Cadence and 1x playback | Encoded output FPS must exactly match the saved plan. Input and output duration must differ by no more than one nominal frame, presentation timestamps must remain source-rate 1x, and no frame may be duplicated, skipped, accelerated, or Hyperlapse-style retimed. |
| Resolution, codec, and bitrate | Probe the file: dimensions, codec, and FPS must equal the saved output-plan record. Average bitrate must be within 15% of the plan bitrate (and never above the verified encoder maximum); report peak bitrate and the requested/effective values. |
| Source fidelity and FOV | The paired output must be produced from the same physical stream. Retained horizontal and vertical FOV must be no more than the configured 18% crop below the identity crop. Static detail must not expose an upsampled or replacement producer. |
| Thermal/battery | Start at a recorded battery and ambient/device thermal level. Run long enough to cover at least 10 minutes of walking/running input. Record battery change, thermal level over time, and any guardrail stop. Severe/critical thermal state, unknown thermal state, power saver, or configured battery floor must stop the transaction; neither a warning nor a degraded EIS-only export counts as Super Steady. |
| Cancellation and save | Cancel once during encode. Confirm the provisional target is aborted, no prior destination is replaced, and no scanner/publication event references a partial file. A normal finish must preserve the same saved-plan identity in the export manifest. |

## Required evidence

Attach to the physical-device result:

- the paired identity and stabilized outputs plus the source/IMU/flow manifest;
- the saved output-plan canonical form and SHA-256 identity;
- per-frame PTS, transform, crop, corner margin, flow confidence, thermal level,
  and in-flight frame count;
- measured feature tracks, jitter RMS/p95, pan velocity/path, FOV/crop, horizon,
  cadence, codec/resolution, bitrate, and thermal/battery plots or tables; and
- the no-proof fallback result and exact capability id, if 8K production proof
  was unavailable.

Any failed gate blocks acceptance. Do not backfill a result from unit tests or
desktop estimation; those tests cover contracts and arithmetic only.
