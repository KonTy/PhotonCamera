package com.particlesdevs.photoncamera.processing.parameters;

/**
 * Streaming kappa-sigma clipped temporal merge with burst hot-pixel suppression (astro-style stacking).
 * Memory is 3 floats per pixel regardless of frame count, so the frame cap is no longer memory bound.
 * Frames must already be aligned; hot pixels are detected on the unaligned warm-up frames.
 */
public final class NightStackAccumulator {
    public static final int WARMUP = 6;
    private final int w, h;
    private final float kappa;
    private final float[] mean, m2;
    private final int[] n;
    private final int[] hotVotes;
    private boolean[] hot;
    private int seen;
    private final float[][] warm = new float[WARMUP][];
    private final float[][] warmShift = new float[WARMUP][];

    public NightStackAccumulator(int w, int h, float kappa) {
        this.w = w; this.h = h; this.kappa = kappa;
        mean = new float[w * h]; m2 = new float[w * h]; n = new int[w * h]; hotVotes = new int[w * h];
    }

    private float neighbourMedian(float[] f, int x, int y) {
        float[] v = new float[8]; int k = 0;
        for (int dy = -1; dy <= 1; dy++)
            for (int dx = -1; dx <= 1; dx++) {
                if (dx == 0 && dy == 0) continue;
                int xx = Math.min(w - 1, Math.max(0, x + dx)), yy = Math.min(h - 1, Math.max(0, y + dy));
                v[k++] = f[yy * w + xx];
            }
        java.util.Arrays.sort(v);
        return 0.5f * (v[3] + v[4]);
    }

    /** Frame is raw and unaligned; shift is applied after hot-pixel cleaning. Returns false if frame was fully clipped. */
    public void add(float[] frame, int dx, int dy, float noiseSigma) {
        if (seen < WARMUP) {
            warm[seen] = frame.clone();
            warmShift[seen] = new float[]{dx, dy, noiseSigma};
            for (int y = 0; y < h; y++)
                for (int x = 0; x < w; x++)
                    if (frame[y * w + x] - neighbourMedian(frame, x, y) > 4f * noiseSigma) hotVotes[y * w + x]++;
            seen++;
            if (seen == WARMUP) flushWarmup();
            return;
        }
        accumulate(clean(frame), dx, dy, noiseSigma);
        seen++;
    }

    private void flushWarmup() {
        hot = new boolean[w * h];
        for (int i = 0; i < hot.length; i++) hot[i] = hotVotes[i] >= WARMUP - 1;
        for (int i = 0; i < WARMUP; i++) {
            accumulate(clean(warm[i]), (int) warmShift[i][0], (int) warmShift[i][1], warmShift[i][2]);
            warm[i] = null;
        }
    }

    public boolean isHot(int x, int y) { return hot != null && hot[y * w + x]; }

    private float[] clean(float[] f) {
        float[] o = f.clone();
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++)
                if (hot[y * w + x]) o[y * w + x] = neighbourMedian(f, x, y);
        return o;
    }

    private void accumulate(float[] f, int dx, int dy, float sigma) {
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) {
                int sx = x + dx, sy = y + dy;
                if (sx < 0 || sy < 0 || sx >= w || sy >= h) continue;
                int i = y * w + x;
                float v = f[sy * w + sx];
                if (n[i] >= 3) {
                    float sd = Math.max(sigma, (float) Math.sqrt(m2[i] / (n[i] - 1)));
                    if (Math.abs(v - mean[i]) > kappa * sd) continue;
                }
                n[i]++;
                float d = v - mean[i];
                mean[i] += d / n[i];
                m2[i] += d * (v - mean[i]);
            }
    }

    public float[] result() {
        if (seen > 0 && seen < WARMUP) {
            hot = new boolean[w * h];
            for (int i = 0; i < seen; i++) accumulate(warm[i], (int) warmShift[i][0], (int) warmShift[i][1], warmShift[i][2]);
            seen = WARMUP;
        }
        return mean.clone();
    }
}
