package com.particlesdevs.photoncamera.ui.camera.pull;

/** Shared response curve for pulls and rockers: ease-in and ease-out with independent strengths in 0..1. */
public final class EasingCurve {
    public final float easeIn;
    public final float easeOut;

    public EasingCurve(float easeIn, float easeOut) {
        this.easeIn = clamp(easeIn);
        this.easeOut = clamp(easeOut);
    }

    public static final EasingCurve LINEAR = new EasingCurve(0f, 0f);
    public static final EasingCurve IN_OUT = new EasingCurve(1f, 1f);

    private static float clamp(float v) { return v < 0f ? 0f : Math.min(v, 1f); }

    /** Maps progress t in 0..1 to eased progress; 0 and 1 are fixed, monotonic, symmetric when both strengths match. */
    public float apply(float t) {
        t = clamp(t);
        // Blend of linear with smootherstep-style halves: slow start by easeIn, slow end by easeOut.
        float inPart = t * t;
        float outPart = 1f - (1f - t) * (1f - t);
        float lin = t;
        float start = lin + (inPart - lin) * easeIn;
        float end = lin + (outPart - lin) * easeOut;
        return start + (end - start) * t;
    }
}
