package com.particlesdevs.photoncamera.capture;

/**
 * Decides when a panorama capture trigger has waited too long for a stream frame and the screen
 * copy must be used instead (a stream that never delivers must not leave the sweep frameless).
 */
public final class PanoramaStreamWatchdog {
    public static final long FALLBACK_MS = 300L;

    private long waitingSinceMs;
    private boolean fallback;
    private long sweepStartNs;

    public synchronized void start(long nowNs) {
        reset();
        sweepStartNs = nowNs;
    }

    /** A late callback after removing the repeating target can cache the previous sweep's last image. */
    public synchronized boolean fresh(long timestampNs, long nowNs) {
        return timestampNs >= sweepStartNs && timestampNs <= nowNs
                && nowNs - timestampNs <= FALLBACK_MS * 1_000_000L;
    }

    /** A capture was wanted at nowMs and no stream frame was available. */
    public synchronized void missed(long nowMs) {
        if (waitingSinceMs == 0L) waitingSinceMs = Math.max(1L, nowMs);
        if (nowMs - waitingSinceMs >= FALLBACK_MS) fallback = true;
    }

    /** A stream frame arrived for a capture: the stream works. */
    public synchronized void delivered() {
        waitingSinceMs = 0L;
    }

    /** True once a trigger waited FALLBACK_MS without a frame; stays true for the sweep. */
    public synchronized boolean useScreenCopy() {
        return fallback;
    }

    public synchronized void reset() {
        waitingSinceMs = 0L;
        fallback = false;
    }
}
