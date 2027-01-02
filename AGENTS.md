# Agent rules for PhotonCamera

## Core engineering priorities (speed, stability, modularity)

1. **Speed and stability come first.** This is a camera for capturing real-life moments — cold startup, mode switching, lens switching, shutter response, and recording start/stop must be as fast and reliable as possible.
   - Never do disk I/O, MediaStore queries, EXIF parsing, or large bitmap decodes on the main UI thread or during camera launch/mode switching (the gallery button stays a static icon; never decode 200 MP RAW files in the background on the camera screen).
   - Avoid redundant camera closes/reopens, artificial sleeps, coarse polling loops, per-frame heap allocations on GL/sensor/Camera2 hot paths, and long locks across `mVideoLock` or `MainRenderer`.
   - Keep code modular with clean ownership of EGL/GL resources, `Surface`s, `FileDescriptor`s, `HandlerThread`s, `ExecutorService`s, and `SensorEventListener`s so nothing leaks or stalls.
2. **Always run post-deploy verification.** After installing a build on the test phone, run `scripts/verify-photoncamera.py` to verify mode switches, STEADY cycling, gallery open/back, real switch latency, and zero crashes, ANRs, OOMs, or blocking GC allocation stalls.
   - For capture, framing or manual-control changes run `python scripts/verify-photoncamera.py --matrix` on the idle PMA110 in landscape with the 1× lens. This writes test media, exercises the adjustment wheels and returns them to Auto; delete its clips afterwards (see "Test media"). Use `--case photo`, `--case video`, `--case raw` or `--case framing` to rerun an individual failing path.
   - Run `--case stress --rounds 2` to cycle AF/STEADY, stop a real recording with ISO open, and check repeated Photo/Video recall. `--case edges` checks Settings navigation, Focus Pull and two-way wheel gestures. Start on the main lens with ordinary Video and Photo in the landscape mode rail. The handset needs to be unlocked for Settings. These are test-phone actions that change camera preferences.
   - Check finder bounds **and** actual files (DNG dimensions and strip length; MP4 size, cadence, A/V timing and decode). A changed label or a successful camera restart is not a capture test. UIAutomator observation times include XML dump overhead; use camera timestamps for latency claims. Report any skipped or unverified combinations.

## Test media: shoot, verify, delete

Tests must not fill up the phone or leave the user sorting test files from real ones.

1. Every test take is checked (opens, decodes, has picture and, for video, sound).
2. Once it passes, delete it right away, on the phone and on the computer. Keep only
   a failed take, report its name, and delete it after the failure is understood.
3. Delete only files the test itself made (compare the folder before and after),
   never by date or pattern. The user's files are untouchable.
4. Older scripts that leave clips behind must be cleaned up by hand after the run
   until they follow this.

## Mode switching never refuses

A mode tap always ends in that mode. While the camera is busy saving, the switch
waits; if remembered or saved settings do not work, the mode opens with what does.
No error box for either. Only a running recording or sequence may hold a switch.

## Hard UI rules (all camera modes)

1. **Foreground is always fully opaque.** Text, icons, chips and mode labels are never alpha-faded; only backgrounds may blur or darken.
2. **Never disable, grey out or hide a menu option.** Every option stays selectable.
   When the user picks an option that conflicts with the current settings (for example
   240 fps slow-mo, 8K60, 8K 4:2:2), show a confirmation dialog that says the option is only
   supported with other settings and lists the exact changes.
   - Yes: apply the choice and set every conflicting setting to the highest value compatible with it
     (highest resolution, then bit depth/chroma, bitrate, ...), taken from `VideoRules` and `app/video-profiles/`.
   - No: keep the previous selection unchanged.
   Saved settings that are impossible on load are clamped to the nearest valid combination.
