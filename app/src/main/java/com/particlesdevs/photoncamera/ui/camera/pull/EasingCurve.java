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

    /** Named curve choices shown in the pull dialog dropdowns for ease-in and ease-out. */
    public enum Preset {
        LINEAR("Linear", 0f),
        SMOOTH("Smooth", 0.5f),
        SOFT("Soft", 0.8f),
        CINEMA("Cinema", 1.0f);

        public final String label;
        public final float strength;

        Preset(String label, float strength) {
            this.label = label;
            this.strength = strength;
        }

        public static Preset nearest(float strength) {
            Preset best = LINEAR;
            float bestDist = Float.MAX_VALUE;
            for (Preset p : values()) {
                float d = Math.abs(p.strength - strength);
                if (d < bestDist) {
                    bestDist = d;
                    best = p;
                }
            }
            return best;
        }

        public static String[] labels() {
            Preset[] all = values();
            String[] out = new String[all.length];
            for (int i = 0; i < all.length; i++) out[i] = all[i].label;
            return out;
        }
    }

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
