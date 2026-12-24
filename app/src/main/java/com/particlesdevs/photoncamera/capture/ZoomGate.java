package com.particlesdevs.photoncamera.capture;

/**
 * Time for a moving zoom, advanced only by the frames the camera delivers. A pause while a lens
 * starts therefore adds one ordinary step, never a leap.
 */
final class ZoomGate {
    private static final long MAX_STEP_NS = 40_000_000L;

    private long previousNs, clockNs;

    /** Records a delivered frame and returns the time it adds. */
    synchronized long frame(long timestampNs) {
        long step = previousNs == 0 ? 0 : Math.max(0, Math.min(MAX_STEP_NS, timestampNs - previousNs));
        previousNs = timestampNs;
        clockNs += step;
        return step;
    }

    synchronized long clockNanos() {
        return clockNs;
    }
}
