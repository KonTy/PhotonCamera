package com.particlesdevs.photoncamera.processing.eis;

/** Hard guarantee that a stabilising rotation never shows area outside the source frame. */
public final class CropGuard {
    /** Margin kept on every side to absorb rolling-shutter row differences (fraction of frame size). */
    public static final double MARGIN = 0.015;
    private static final double CAP = 4.0;

    private final WarpModel model;

    public CropGuard(WarpModel model) {
        this.model = model;
    }

    /**
     * Largest k in [0, CAP] such that the rotation exp(k * v) keeps the output inside the
     * source. A result below 1 means v itself is too large.
     */
    public double maxScale(double[] v) {
        if (fits(v, CAP)) return CAP;
        double lo = 0, hi = CAP;
        for (int i = 0; i < 24; i++) {
            double mid = 0.5 * (lo + hi);
            if (fits(v, mid)) lo = mid;
            else hi = mid;
        }
        return lo;
    }

    private boolean fits(double[] v, double k) {
        return model.coversOutput(Quat.exp(v[0] * k, v[1] * k, v[2] * k).matrix(), MARGIN);
    }
}
