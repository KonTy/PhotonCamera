# Mode set: separable modules and easy-UI entry (draft for the Photon owner)

All code is new, pure Java, Android-free: `tools/modes/java/com/particlesdevs/photoncamera/processing/modes/` (tests: `tools/modes/run_java_tests.sh`, `ModesTest`, all pass on host; nothing run on a device).
Ready-to-apply patch: `docs/modes/modes-module.patch` (new files only, under `app/src/main/java/.../processing/modes/`). Panorama is separate (`docs/panorama/`).

| Mode | Module | What it decides | App must supply |
|---|---|---|---|
| Timelapse | `TimelapseScheduler` | Drift-free due times on a monotonic clock, skips (never queues) slots while a shot is in flight, cancel, progress | Timer/Handler calling `poll(System.nanoTime())`; AE/AWB/AF lock; still capture; encode frames to video |
| Night sky | `NightSkyPlan` | NPF max exposure, clamp to sensor limit, frames for a total integration, stack SNR gain, trail length | Manual exposure/ISO/focus-infinity; tripod hint; stacking worker |
| Hyperlapse | `HyperlapseSelector` | Chooses frames near the stride that best follow a smooth orientation path; jitter metric | Per-frame gyro yaw/pitch/roll (same `Gyro` feed as panorama); video encode |
| Slow-mo | `SlowMoPlan` | Picks fixed high-speed fps range from `CameraCharacteristics`, hides the tile when none | `CONTROL_AVAILABLE_HIGH_SPEED_VIDEO_CONFIGURATIONS`/`getHighSpeedVideoFpsRanges`, constrained high-speed session |
| Screen-off | `ScreenOffPolicy` | Latched stop on low battery (unless charging), severe thermal, storage floor, user stop | Foreground service + partial wake lock, battery/thermal/storage readings before each shot |
| Saved modes | `SavedModes` | `v1;NAME;k=v` presets keyed by mode name (not ordinal); rejects malformed/unknown versions | SharedPreferences read/write |
| Entry UI | `ModeCatalog` | Tile list gated by capability | Rendering |

## Easy-UI entry design
* One "Modes" button next to the shutter opens a bottom sheet of big tiles in two rows: **Photo** (Panorama) and **Time** (Timelapse, Night sky, Hyperlapse, Slow-mo) plus a **More** tile (Screen off). Unsupported tiles are not shown (`ModeCatalog.tiles(slowMoSupported, hasGyro, fgServiceAllowed)`).
* Tapping a tile enters the mode with a **default preset already applied** (see `summary` text): one tap + shutter works with no settings. A gear on the tile expands the 1-2 key parameters (interval, duration/shots, speed) and "Save as preset" writes `SavedModes`.
* Always-visible progress/cancel chip while a session runs; back/pause cancels and releases locks (same contract as `PanoramaController`).
* Integration rules are the checklist in `docs/panorama/MODES_INTEGRATION.md` (append-only `CameraMode` ordinals, one active session, MediaStore output).

## Not done / caveats
Encoding (frames -> video), stacking, high-speed session plumbing and the UI views are app-side. Defaults in `ModeCatalog` summaries are proposals. NPF uses the standard formula with phone-sensor inputs; verify against real pixel pitch/focal length per device.
