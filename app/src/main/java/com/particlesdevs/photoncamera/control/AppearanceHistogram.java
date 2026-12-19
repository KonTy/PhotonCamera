package com.particlesdevs.photoncamera.control;

/** Compact HSV histogram of a face rect plus the torso region below it, for person re-identification. */
public final class AppearanceHistogram {
    public static final int HUE = 8, SAT = 3, VAL = 3, BINS = HUE * SAT * VAL;

    private AppearanceHistogram() {}

    /** Face {l,t,r,b} in bitmap pixels; torso is the band of 1.5 face heights below it. Result length 2*BINS. */
    public static float[] compute(int[] argb, int width, int height, float[] face) {
        if (argb == null || face == null || width <= 0 || height <= 0) return null;
        float fh = face[3] - face[1];
        float[] torso = {face[0] - (face[2] - face[0]) * 0.25f, face[3], face[2] + (face[2] - face[0]) * 0.25f,
                face[3] + fh * 1.5f};
        float[] out = new float[2 * BINS];
        int a = accumulate(argb, width, height, face, out, 0);
        int b = accumulate(argb, width, height, torso, out, BINS);
        if (a == 0 && b == 0) return null;
        for (int i = 0; i < BINS; i++) {
            if (a > 0) out[i] /= a;
            if (b > 0) out[BINS + i] /= b;
        }
        return out;
    }

    private static int accumulate(int[] px, int w, int h, float[] r, float[] out, int offset) {
        int l = Math.max(0, (int) r[0]), t = Math.max(0, (int) r[1]);
        int rr = Math.min(w, (int) r[2]), bb = Math.min(h, (int) r[3]);
        float[] hsv = new float[3];
        int n = 0;
        for (int y = t; y < bb; y++) for (int x = l; x < rr; x++) {
            int c = px[y * w + x];
            android.graphics.Color.RGBToHSV((c >> 16) & 255, (c >> 8) & 255, c & 255, hsv);
            int hb = Math.min(HUE - 1, (int) (hsv[0] / 360f * HUE));
            int sb = Math.min(SAT - 1, (int) (hsv[1] * SAT));
            int vb = Math.min(VAL - 1, (int) (hsv[2] * VAL));
            out[offset + (hb * SAT + sb) * VAL + vb]++;
            n++;
        }
        return n;
    }

    /** Histogram intersection averaged over face and torso halves, 0..1. */
    public static double similarity(float[] a, float[] b) {
        if (a == null || b == null || a.length != b.length) return -1;
        double sum = 0;
        for (int half = 0; half < 2; half++) {
            double overlap = 0, total = 0;
            for (int i = half * BINS; i < (half + 1) * BINS; i++) { overlap += Math.min(a[i], b[i]); total += a[i]; }
            sum += total > 0 ? overlap / total : 0;
        }
        return sum / 2;
    }
}
