package com.particlesdevs.photoncamera.processing.parameters;

/**
 * EV ladder for bracketed (HDR) bursts: N frames centred on the metered exposure. Up to three
 * frames step 2 EV (0, -2, +2); longer bursts step 1 EV, extending one stop further down than up
 * when N is even (N = 6: 0, -1, +1, -2, +2, -3). Exposure time changes first, ISO absorbs what the time limits
 * cannot.
 */
public final class EvBracket {
    private EvBracket() {
    }

    /** Longest EV ladder: 0, -1, +1, -2, +2. */
    public static final int MAX_FRAMES = 5;

    /** Capture order: the metered frame first (merge reference), then alternating -1, +1, -2, ... */
    public static double[] ladder(int frames) {
        if (frames <= 1) return new double[]{0};
        if (frames == 2) return new double[]{0, -2};
        if (frames == 3) return new double[]{0, -2, 2};
        double[] out = new double[frames];
        int low = -(frames / 2), high = frames - 1 + low;
        int i = 1;
        out[0] = 0;
        for (int k = 1; i < frames; k++) {
            if (-k >= low) out[i++] = -k;
            if (i < frames && k <= high) out[i++] = k;
        }
        return out;
    }

    /**
     * Per-frame exposure multipliers for the merge. A bracket normalises to frame 0 (metered), so
     * the merged output keeps the metered exposure; a plain burst normalises to its darkest frame.
     */
    public static double[] layerMultipliers(double[] exposureProducts, boolean bracketed) {
        double base = exposureProducts[0];
        if (!bracketed) for (double e : exposureProducts) base = Math.min(base, e);
        double[] out = new double[exposureProducts.length];
        for (int i = 0; i < out.length; i++) out[i] = exposureProducts[i] / base;
        return out;
    }

    /** EV of burst step {@code step}; steps beyond the ladder repeat the metered exposure. */
    public static double ev(int step, int frames) {
        double[] l = ladder(frames);
        return step >= 0 && step < l.length ? l[step] : 0;
    }

    /** Hi-res (50/200 MP) bracket length: the fixed FRAMES count clamped to 3..5, 3 for Auto. */
    public static int hiResFrames(int fixedFrames) {
        return fixedFrames <= 0 ? 3 : Math.max(3, Math.min(5, fixedFrames));
    }

    /** {exposureNs, iso} per frame in ladder (capture) order around the metered exposure. */
    public static long[][] plan(int frames, long exposureNs, long iso, long minExposureNs, long maxExposureNs,
                                long minIso, long maxIso) {
        double[] l = ladder(frames);
        long[][] out = new long[l.length][];
        for (int i = 0; i < l.length; i++) {
            out[i] = apply(exposureNs, iso, l[i], minExposureNs, maxExposureNs, minIso, maxIso);
        }
        return out;
    }

    /**
     * @return {exposureNs, iso} giving 2^ev times the metered exposure where the ranges allow
     */
    public static long[] apply(long exposureNs, long iso, double ev, long minExposureNs, long maxExposureNs,
                               long minIso, long maxIso) {
        double factor = Math.pow(2, ev);
        double wantedExposure = exposureNs * factor;
        long exposure = Math.max(minExposureNs, Math.min(maxExposureNs, Math.round(wantedExposure)));
        double remaining = wantedExposure / Math.max(1, exposure);
        long newIso = Math.max(minIso, Math.min(maxIso, Math.round(iso * remaining)));
        return new long[]{exposure, newIso};
    }
}
