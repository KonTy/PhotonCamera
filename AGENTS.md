# Agent rules for PhotonCamera

## Core engineering priorities (speed, stability, modularity)

1. **Speed and stability come first.** This is a camera for capturing real-life moments — cold startup, mode switching, lens switching, shutter response, and recording start/stop must be as fast and reliable as possible.
   - Never do disk I/O, MediaStore queries, EXIF parsing, or large bitmap decodes on the main UI thread or during camera launch/mode switching (the gallery button stays a static icon; never decode 200 MP RAW files in the background on the camera screen).
   - Avoid redundant camera closes/reopens, artificial sleeps, coarse polling loops, per-frame heap allocations on GL/sensor/Camera2 hot paths, and long locks across `mVideoLock` or `MainRenderer`.
   - Keep code modular with clean ownership of EGL/GL resources, `Surface`s, `FileDescriptor`s, `HandlerThread`s, `ExecutorService`s, and `SensorEventListener`s so nothing leaks or stalls.
2. **Always run post-deploy verification.** After installing a build on the test phone, run `scripts/verify-photoncamera.py` to verify mode switches, STEADY cycling, gallery open/back, real switch latency, and zero crashes, ANRs, OOMs, or blocking GC allocation stalls.

## Hard UI rules (all camera modes)

1. **Foreground is always fully opaque.** Text, icons, chips and mode labels are never alpha-faded; only backgrounds may blur or darken.
2. **Never disable, grey out or hide a menu option.** Every option stays selectable.
   When the user picks an option that conflicts with the current settings (for example
   240 fps slow-mo, 8K60, 8K 4:2:2), show a confirmation dialog that says the option is only
   supported with other settings and lists the exact changes.
   - Yes: apply the choice and set every conflicting setting to the highest value compatible with it
     (highest resolution, then bit depth/chroma, bitrate, ...), taken from `VideoCapabilityMatrix`.
   - No: keep the previous selection unchanged.
   Saved settings that are impossible on load are clamped to the nearest valid combination.
