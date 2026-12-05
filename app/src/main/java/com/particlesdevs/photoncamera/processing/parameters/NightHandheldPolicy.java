package com.particlesdevs.photoncamera.processing.parameters;

import java.util.Arrays;

/** Hand-held Night sharpness rules: short per-frame exposures, more frames, blurred-frame rejection. */
public final class NightHandheldPolicy {
    public static final long CAP_START_NS = 1_000_000_000L / 15;
    public static final long CAP_END_NS = 1_000_000_000L / 8;
    public static final int MIN_HANDHELD_FRAMES = 12;
    public static final int MIN_FRAMES_FOR_REJECTION = 6;
    private static final float REJECT_FACTOR = 1.25f;

    private NightHandheldPolicy() {
    }

    /** Shorter exposures need more frames to collect the same light. */
    public static int frames(int computed, int configured, boolean tripod) {
        if (tripod) return computed;
        return Math.min(configured, Math.max(computed, MIN_HANDHELD_FRAMES));
    }

    /**
     * @param shakiness per-frame gyro shakiness (any order)
     * @return how many of the sharpest frames to keep; at least half of them
     */
    public static int keepCount(float[] shakiness) {
        int n = shakiness.length;
        if (n < MIN_FRAMES_FOR_REJECTION) return n;
        float[] s = shakiness.clone();
        Arrays.sort(s);
        float median = s[n / 2];
        int keep = 0;
        for (float v : s) if (v <= median * REJECT_FACTOR) keep++;
        return Math.max(keep, (n + 1) / 2);
    }
}
