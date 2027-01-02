package com.particlesdevs.photoncamera.processing.parameters;

/** Conservative tripod Night exposure bound; a trail heuristic, not a sky-quality claim. */
public final class AstroExposurePolicy {
    static final long SECOND_NS = ExposureIndex.sec;
    static final double FIVE_HUNDRED_RULE_DENOMINATOR = 500.0;
    static final double MIN_SECONDS = 0.1;
    static final double MAX_SECONDS = 30.0;

    /** Stills: longer frames record visible trails on phone sensors. */
    static final long STILL_MAX_FRAME_NS = 16 * SECOND_NS;
    static final long STILL_TOTAL_NS = 120 * SECOND_NS;
    static final int STILL_MIN_FRAMES = 6;

    private AstroExposurePolicy() {}

    public static long stillExposureNs(double equivalentFocalLengthMm, long sensorMaximumNs) {
        return Math.min(STILL_MAX_FRAME_NS,
                trailSafeExposureNs(equivalentFocalLengthMm, sensorMaximumNs));
    }

    /** As many frames as fit the total wait; short exposures keep the full stack. */
    public static int stillFrames(long exposureNs, int maxFrames) {
        long fit = STILL_TOTAL_NS / Math.max(1L, exposureNs);
        return (int) Math.max(Math.min(STILL_MIN_FRAMES, maxFrames), Math.min(maxFrames, fit));
    }

    public static long trailSafeExposureNs(double equivalentFocalLengthMm,
                                           long sensorMaximumNs) {
        if (!Double.isFinite(equivalentFocalLengthMm) || equivalentFocalLengthMm <= 0
                || sensorMaximumNs <= 0) {
            throw new IllegalArgumentException("Invalid astrophotography exposure bounds");
        }
        double seconds = FIVE_HUNDRED_RULE_DENOMINATOR / equivalentFocalLengthMm;
        seconds = Math.max(MIN_SECONDS, Math.min(seconds, MAX_SECONDS));
        long proposed = (long) (seconds * SECOND_NS);
        return Math.min(sensorMaximumNs, Math.max(1L, proposed));
    }

    public static long trailRampStartNs(long trailLimitNs, long normalTripodStartNs) {
        if (trailLimitNs <= 0 || normalTripodStartNs <= 0) {
            throw new IllegalArgumentException("Invalid astrophotography exposure ramp");
        }
        long proposed = Math.max(SECOND_NS / 1000, trailLimitNs / 2);
        return Math.min(trailLimitNs, Math.min(normalTripodStartNs, proposed));
    }
}
