package com.particlesdevs.photoncamera.processing.parameters;

import java.util.Arrays;

/** Luma-only, gradient-gated re-injection of detail the AI denoiser removed (Night Experimental). */
final class NightAiReinject {
    static final double MAX_W = 0.85;
    double sigmaR, meanW, p95W;

    private NightAiReinject() {}

    static double median(float[] a, int n) {
        float[] c = Arrays.copyOf(a, n);
        Arrays.sort(c);
        return c[n / 2];
    }

    /** Modifies ai in place using the pre-AI pixels in. */
    static NightAiReinject apply(int[] in, int[] ai, int w, int h) {
        NightAiReinject res = new NightAiReinject();
        int n = w * h;
        float[] yi = new float[n], ya = new float[n], r = new float[n];
        for (int i = 0; i < n; i++) {
            yi[i] = luma(in[i]);
            ya[i] = luma(ai[i]);
            r[i] = yi[i] - ya[i];
        }
        // sigma of the residual's high-pass, from a sparse sample
        int step = Math.max(1, (int) Math.sqrt(n / 20000.0));
        float[] samp = new float[n / (step * step) + w];
        int m = 0;
        for (int y = 1; y < h - 1; y += step)
            for (int x = 1; x < w - 1; x += step) {
                int i = y * w + x;
                float[] t = new float[9];
                int k = 0;
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) t[k++] = r[i + dy * w + dx];
                Arrays.sort(t);
                samp[m++] = Math.abs(r[i] - t[4]);
            }
        if (m == 0) return res;
        res.sigmaR = 1.4826 * median(samp, m);
        double lo = 2 * res.sigmaR, hi = 6 * res.sigmaR;
        if (hi <= 0) return res;
        float[] g = blur(ya, w, h);
        float[] gm = new float[n];
        for (int y = 1; y < h - 1; y++)
            for (int x = 1; x < w - 1; x++) {
                int i = y * w + x;
                double gx = (g[i - w + 1] + 2 * g[i + 1] + g[i + w + 1] - g[i - w - 1] - 2 * g[i - 1] - g[i + w - 1]) / 2;
                double gy = (g[i + w - 1] + 2 * g[i + w] + g[i + w + 1] - g[i - w - 1] - 2 * g[i - w] - g[i - w + 1]) / 2;
                gm[i] = (float) Math.hypot(gx, gy);
            }
        int[] hist = new int[101];
        double sumW = 0;
        for (int y = 2; y < h - 2; y++)
            for (int x = 2; x < w - 2; x++) {
                int i = y * w + x;
                // 3x3 max so the centre of a thin line, where the gradient is zero, is gated open too
                float gv = 0;
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) gv = Math.max(gv, gm[i + dy * w + dx]);
                double t = Math.min(1, Math.max(0, (gv - lo) / (hi - lo)));
                double wt = MAX_W * t * t * (3 - 2 * t);
                sumW += wt;
                hist[(int) Math.round(wt / MAX_W * 100)]++;
                if (wt <= 0) continue;
                int add = (int) Math.round(wt * r[i]);
                if (add == 0) continue;
                int p = ai[i];
                ai[i] = (p & 0xFF000000) | c(((p >> 16) & 0xFF) + add) << 16
                        | c(((p >> 8) & 0xFF) + add) << 8 | c((p & 0xFF) + add);
            }
        res.meanW = sumW / n;
        long cum = 0, tot = (long) (w - 4) * (h - 4);
        for (int b = 0; b <= 100; b++) {
            cum += hist[b];
            if (cum >= 0.95 * tot) { res.p95W = MAX_W * b / 100.0; break; }
        }
        return res;
    }

    private static float[] blur(float[] a, int w, int h) {
        float[] t = new float[a.length], o = new float[a.length];
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                t[i] = (a[x > 0 ? i - 1 : i] + 2 * a[i] + a[x < w - 1 ? i + 1 : i]) / 4;
            }
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) {
                int i = y * w + x;
                o[i] = (t[y > 0 ? i - w : i] + 2 * t[i] + t[y < h - 1 ? i + w : i]) / 4;
            }
        return o;
    }

    private static int c(int v) { return v < 0 ? 0 : Math.min(v, 255); }

    private static float luma(int p) {
        return 0.299f * ((p >> 16) & 0xFF) + 0.587f * ((p >> 8) & 0xFF) + 0.114f * (p & 0xFF);
    }
}
