package com.particlesdevs.photoncamera.processing.encoder;

/** Per-take clock bridge. Camera encoder surfaces can already have been converted
 * to MONOTONIC even when CameraCharacteristics says REALTIME. Never subtract the
 * first packet of one track from the other track's unclassified timestamps. */
final class RecordingTimeline {
    private static final long MAX_START_US = 250_000;
    private static final long MAX_CLOCK_ERROR_US = 1_000_000;
    private final long startUs, suspendUs;
    private final Track video, audio;

    RecordingTimeline(long startUs, long suspendUs, int fps, int audioRate) {
        this.startUs = startUs;
        this.suspendUs = suspendUs;
        video = new Track(Math.round(1_000_000d / fps));
        audio = new Track(Math.round(1_024_000_000d / audioRate)); // AAC-LC access unit
    }

    private static final class Track {
        final long step;
        long raw, written = -1;
        int corrections;
        Track(long step) { this.step = step; }
    }

    long next(boolean isVideo, long ptsUs, long nowUs) {
        Track t = isVideo ? video : audio;
        long elapsed = Math.max(0, nowUs - startUs);
        long next;
        if (t.written < 0) {
            long relative = ptsUs - startUs;
            long converted = relative - suspendUs;
            if (isVideo && Math.abs(converted) < Math.abs(relative)) relative = converted;
            // Encoder preroll and vendor-relative epochs must not create an empty edit.
            next = relative >= 0 && relative <= Math.min(MAX_START_US, elapsed) ? relative : 0;
        } else {
            long delta = ptsUs - t.raw;
            next = t.written + delta;
            // APV has no B-frames. Keep real capture gaps, including missed frames,
            // but never feed a clock reset or a collapsed run of zeros to MediaMuxer.
            if (delta < t.step / 4 || next <= t.written || next > elapsed + MAX_CLOCK_ERROR_US) {
                next = t.written + t.step;
                t.corrections++;
            }
        }
        t.raw = ptsUs;
        return t.written = next;
    }

    int corrections() { return video.corrections + audio.corrections; }

    String problem(boolean expectAudio) {
        if (video.written < 0) return "No encoded video samples";
        if (expectAudio && audio.written < 0) return "No encoded audio samples";
        if (expectAudio && Math.abs(video.written - audio.written) > 500_000)
            return "Audio and video end times differ by more than half a second";
        return null;
    }
}
