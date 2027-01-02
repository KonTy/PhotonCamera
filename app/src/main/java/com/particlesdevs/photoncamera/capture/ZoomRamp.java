package com.particlesdevs.photoncamera.capture;

/** An eased zoom glide between two ratios, one step per delivered frame. */
final class ZoomRamp {
    private final ZoomGate clock = new ZoomGate();
    private final float from, to;
    private final long durationNs;
    private long elapsedNs;

    ZoomRamp(float from, float to, long durationMillis) {
        this.from = from;
        this.to = to;
        this.durationNs = durationMillis * 1_000_000L;
    }

    boolean done() {
        return elapsedNs >= durationNs;
    }

    /** Zoom to request after a delivered frame with this timestamp. */
    float advance(long timestampNs) {
        elapsedNs = Math.min(durationNs, elapsedNs + clock.frame(timestampNs));
        if (elapsedNs >= durationNs) return to;
        double t = (double) elapsedNs / durationNs;
        double eased = t * t * (3 - 2 * t);
        return (float) (from * Math.exp(Math.log(to / from) * eased));
    }
}
