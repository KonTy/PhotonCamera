package com.particlesdevs.photoncamera.processing.parameters;

/**
 * EV ladder for bracketed (HDR) bursts: N frames centred on the metered exposure. Up to three
 * frames step 2 EV (-2, 0, +2); longer bursts step 1 EV, extending one stop further down than up
 * when N is even (N = 6: -3..+2). Exposure time changes first, ISO absorbs what the time limits
 * cannot.
 */
public final class EvBracket {
    private EvBracket() {
    }

    public static double[] ladder(int frames) {
        if (frames <= 1) return new double[]{0};
        if (frames == 2) return new double[]{-2, 0};
        if (frames == 3) return new double[]{-2, 0, 2};
        double[] out = new double[frames];
        int low = -(frames / 2);
        for (int i = 0; i < frames; i++) out[i] = low + i;
        return out;
    }

    /** EV of burst step {@code step}; steps beyond the ladder repeat the metered exposure. */
    public static double ev(int step, int frames) {
        double[] l = ladder(frames);
        return step >= 0 && step < l.length ? l[step] : 0;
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
