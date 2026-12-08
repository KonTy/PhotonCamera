package com.particlesdevs.photoncamera.processing.parameters;

import java.util.stream.IntStream;

/**
 * Local shadow lift for high-contrast night scenes (bright sky over crushed foreground). A smooth
 * per-region gain, derived from a coarse luma grid, raises dark regions toward a median target
 * while bright regions and the black floor stay put. Gain is multiplicative per pixel, so hue holds.
 */
final class NightShadowLift {
    static final double TARGET_MEDIAN = 30;
    static final double MAX_GAIN = 2.2;
    static final double TRIGGER_RATIO = 1.6;
    static final int CELL = 32;
    static final double FLOOR = 8, FLOOR_RAMP = 30;

    private NightShadowLift() {}

    /** Gain for a region of the given smoothed luma; 1 for bright areas. */
    static double regionGain(double local, double gmax) {
        return 1 + (gmax - 1) * (1 - NightOutputCleanup.smooth((local - 20) / 70.0));
    }

    /** Returns the maximum gain applied, 1 when the scene did not need it. */
    static double apply(int[] px, int w, int h) {
        return apply(px, w, h, MAX_GAIN);
    }

    static double apply(int[] px, int w, int h, double limit) {
        return apply(px, w, h, limit, null);
    }

    static double apply(int[] px, int w, int h, double limit, NightFloatTone tone) {
        int[] hist = new int[256];
        long n = 0;
        double sum = 0;
        for (int i = 0; i < px.length; i += 7, n++) {
            int l = NightOutputCleanup.luma(px[i]);
            hist[l]++;
            sum += l;
        }
        if (n == 0) return 1;
        long acc = 0;
        int median = 0;
        for (; median < 256; median++) {
            acc += hist[median];
            if (acc >= n / 2) break;
        }
        double mean = sum / n;
        if (median >= TARGET_MEDIAN || mean < median * TRIGGER_RATIO) return 1;
        if (limit < 1.05) return 1;
        final double gmax = Math.min(limit, TARGET_MEDIAN / Math.max(median, 6));

        final int gw = (w + CELL - 1) / CELL, gh = (h + CELL - 1) / CELL;
        double[] grid = new double[gw * gh];
        for (int gy = 0; gy < gh; gy++) {
            for (int gx = 0; gx < gw; gx++) {
                long s = 0;
                int c = 0;
                for (int y = gy * CELL; y < Math.min(h, (gy + 1) * CELL); y += 4) {
                    for (int x = gx * CELL; x < Math.min(w, (gx + 1) * CELL); x += 4, c++) {
                        s += NightOutputCleanup.luma(px[y * w + x]);
                    }
                }
                grid[gy * gw + gx] = c == 0 ? 0 : (double) s / c;
            }
        }
        double[] gain = new double[gw * gh];
        for (int gy = 0; gy < gh; gy++) {
            for (int gx = 0; gx < gw; gx++) {
                double a = 0, wsum = 0;
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dx = -1; dx <= 1; dx++) {
                        int yy = gy + dy, xx = gx + dx;
                        if (yy < 0 || xx < 0 || yy >= gh || xx >= gw) continue;
                        double wt = (dy == 0 ? 2 : 1) * (dx == 0 ? 2 : 1);
                        a += wt * grid[yy * gw + xx];
                        wsum += wt;
                    }
                }
                gain[gy * gw + gx] = regionGain(a / wsum, gmax);
            }
        }
        if (tone != null) {
            float[] g = new float[gain.length];
            for (int i = 0; i < g.length; i++) g[i] = (float) gain[i];
            tone.shadowGrid = g;
            tone.shadowGw = gw;
            tone.shadowGh = gh;
            tone.shadowGmax = gmax;
        }
        IntStream.range(0, h).parallel().forEach(y -> {
            double fy = (y + 0.5) / CELL - 0.5;
            int y0 = (int) Math.floor(fy);
            double ty = fy - y0;
            int ya = Math.max(0, Math.min(gh - 1, y0)), yb = Math.max(0, Math.min(gh - 1, y0 + 1));
            for (int x = 0; x < w; x++) {
                double fx = (x + 0.5) / CELL - 0.5;
                int x0 = (int) Math.floor(fx);
                double tx = fx - x0;
                int xa = Math.max(0, Math.min(gw - 1, x0)), xb = Math.max(0, Math.min(gw - 1, x0 + 1));
                double g = (gain[ya * gw + xa] * (1 - tx) + gain[ya * gw + xb] * tx) * (1 - ty)
                        + (gain[yb * gw + xa] * (1 - tx) + gain[yb * gw + xb] * tx) * ty;
                int i = y * w + x, p = px[i];
                int r = (p >> 16) & 255, gg = (p >> 8) & 255, b = p & 255;
                double l = NightOutputCleanup.luma(p);
                double wt = NightOutputCleanup.smooth((l - FLOOR) / FLOOR_RAMP);
                double k = 1 + (g - 1) * wt;
                px[i] = 0xFF000000 | (Math.min(255, (int) Math.round(r * k)) << 16)
                        | (Math.min(255, (int) Math.round(gg * k)) << 8) | Math.min(255, (int) Math.round(b * k));
            }
        });
        return gmax;
    }
}
