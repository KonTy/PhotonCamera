package com.particlesdevs.photoncamera.processing.parameters;

import java.util.stream.IntStream;

/**
 * Removes low-frequency chroma blotches (coloured patches tens to hundreds of pixels wide) from
 * shadows and midtones at high ISO, before the AI denoise sees them. Chroma is averaged on an 8 px
 * cell grid over a ~64 px radius, weighted by luma similarity (edges) and chroma similarity (real
 * colours survive). Only the low-frequency offset is removed; luma and fine chroma are untouched.
 */
final class NightLowFreqChroma {
    static final int CELL = 8;
    static final int RADIUS = 8;
    static final double MIN_SIGMA = 8, FULL_SIGMA = 14;
    static final double LUMA_FULL = 90, LUMA_ZERO = 150;

    private NightLowFreqChroma() {}

    /** 0 below MIN_SIGMA, ramping to 1 at FULL_SIGMA. */
    static double strength(double noiseSigma) {
        return Math.max(0, Math.min(1, (noiseSigma - MIN_SIGMA) / (FULL_SIGMA - MIN_SIGMA)));
    }

    static double lumaWeight(double y) {
        return 1 - NightOutputCleanup.smooth((y - LUMA_FULL) / (LUMA_ZERO - LUMA_FULL));
    }

    /** Returns the strength applied (0 when skipped). */
    static double apply(int[] px, int w, int h, double noiseSigma) {
        final double str = strength(noiseSigma);
        if (str <= 0 || w < CELL * 4 || h < CELL * 4) return 0;
        final int gw = (w + CELL - 1) / CELL, gh = (h + CELL - 1) / CELL;
        final float[] gy = new float[gw * gh], gb = new float[gw * gh], gr = new float[gw * gh];
        IntStream.range(0, gh).parallel().forEach(cy -> {
            for (int cx = 0; cx < gw; cx++) {
                double sy = 0, sb = 0, sr = 0;
                int n = 0;
                for (int y = cy * CELL; y < Math.min(h, (cy + 1) * CELL); y++) {
                    for (int x = cx * CELL; x < Math.min(w, (cx + 1) * CELL); x++, n++) {
                        int p = px[y * w + x];
                        int r = (p >> 16) & 255, g = (p >> 8) & 255, b = p & 255;
                        double l = NightOutputCleanup.luma(p);
                        sy += l;
                        sb += b - l;
                        sr += r - l;
                    }
                }
                int i = cy * gw + cx;
                gy[i] = (float) (sy / n);
                gb[i] = (float) (sb / n);
                gr[i] = (float) (sr / n);
            }
        });
        final double sigY = Math.max(12, 1.5 * noiseSigma);
        final double sigC = Math.max(14, 1.5 * noiseSigma);
        final float[] db = new float[gw * gh], dr = new float[gw * gh];
        IntStream.range(0, gh).parallel().forEach(cy -> {
            for (int cx = 0; cx < gw; cx++) {
                int i = cy * gw + cx;
                double ws = 0, ab = 0, ar = 0;
                for (int dy = -RADIUS; dy <= RADIUS; dy += 2) {
                    int yy = cy + dy;
                    if (yy < 0 || yy >= gh) continue;
                    for (int dx = -RADIUS; dx <= RADIUS; dx += 2) {
                        int xx = cx + dx;
                        if (xx < 0 || xx >= gw) continue;
                        int j = yy * gw + xx;
                        double dl = (gy[j] - gy[i]) / sigY;
                        double dbb = (gb[j] - gb[i]) / sigC, drr = (gr[j] - gr[i]) / sigC;
                        double e = (dx * dx + dy * dy) / (double) (RADIUS * RADIUS) + dl * dl + dbb * dbb + drr * drr;
                        double wt = Math.exp(-e);
                        ws += wt;
                        ab += wt * gb[j];
                        ar += wt * gr[j];
                    }
                }
                db[i] = (float) (ab / ws - gb[i]);
                dr[i] = (float) (ar / ws - gr[i]);
            }
        });
        IntStream.range(0, h).parallel().forEach(y -> {
            float fy = Math.max(0f, Math.min(gh - 1f, (y + 0.5f) / CELL - 0.5f));
            int y0 = Math.min((int) fy, gh - 1), y1 = Math.min(y0 + 1, gh - 1);
            float ty = fy - y0;
            for (int x = 0; x < w; x++) {
                int p = px[y * w + x];
                double l = NightOutputCleanup.luma(p);
                double k = str * lumaWeight(l);
                if (k <= 0) continue;
                float fx = Math.max(0f, Math.min(gw - 1f, (x + 0.5f) / CELL - 0.5f));
                int x0 = Math.min((int) fx, gw - 1), x1 = Math.min(x0 + 1, gw - 1);
                float tx = fx - x0;
                float ob = (db[y0 * gw + x0] * (1 - tx) + db[y0 * gw + x1] * tx) * (1 - ty)
                        + (db[y1 * gw + x0] * (1 - tx) + db[y1 * gw + x1] * tx) * ty;
                float or = (dr[y0 * gw + x0] * (1 - tx) + dr[y0 * gw + x1] * tx) * (1 - ty)
                        + (dr[y1 * gw + x0] * (1 - tx) + dr[y1 * gw + x1] * tx) * ty;
                double nr = ((p >> 16) & 255) + k * or, nb = (p & 255) + k * ob;
                double ng = (l - 0.299 * nr - 0.114 * nb) / 0.587;
                px[y * w + x] = 0xFF000000 | (cl(nr) << 16) | (cl(ng) << 8) | cl(nb);
            }
        });
        return str;
    }

    private static int cl(double v) {
        return v <= 0 ? 0 : v >= 255 ? 255 : (int) (v + 0.5);
    }
}
