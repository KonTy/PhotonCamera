package com.particlesdevs.photoncamera.processing.parameters;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/** Host-side flat-region noise measurement of a merged normalized fp16 Bayer frame. */
public final class NightNoiseProbe {
    public static final class Result {
        public final double sigma, mean, predictedSingle, ratio;
        Result(double sigma, double mean, double predictedSingle) {
            this.sigma = sigma; this.mean = mean; this.predictedSingle = predictedSingle;
            this.ratio = sigma > 0 ? predictedSingle / sigma : 0;
        }
        @Override public String toString() {
            return String.format(java.util.Locale.US, "mergeNoiseRatio=%.2f mergedSigma=%.5f singleSigma=%.5f flatMean=%.4f",
                    ratio, sigma, predictedSingle, mean);
        }
    }

    private static final int PATCH = 32, GRID = 12;

    private NightNoiseProbe() {}

    static float half(short h) {
        int s = (h >> 15) & 1, e = (h >> 10) & 0x1f, m = h & 0x3ff;
        float v = e == 0 ? m * (float) Math.pow(2, -24) : e == 31 ? Float.NaN : (1 + m / 1024f) * (float) Math.pow(2, e - 15);
        return s == 1 ? -v : v;
    }

    /**
     * Measures the quietest patches (flat regions) with a same-colour second-difference
     * residual, and compares with the single-frame sigma predicted by the shot/read model.
     */
    public static Result measure(ByteBuffer f16, int width, int height, double shot, double read) {
        ByteBuffer b = f16.duplicate().order(ByteOrder.nativeOrder());
        double[] sig = new double[GRID * GRID], mean = new double[GRID * GRID];
        int n = 0;
        for (int gy = 0; gy < GRID; gy++) {
            for (int gx = 0; gx < GRID; gx++) {
                int x0 = (int) ((long) (width - PATCH - 4) * (gx + 1) / (GRID + 1)) & ~1;
                int y0 = (int) ((long) (height - PATCH - 4) * (gy + 1) / (GRID + 1)) & ~1;
                double s = 0, s2 = 0, m = 0;
                int c = 0;
                for (int y = y0; y < y0 + PATCH; y++) {
                    for (int x = x0 + 2; x < x0 + PATCH - 2; x++) {
                        float v = half(b.getShort((y * width + x) * 2));
                        float r = v - 0.5f * (half(b.getShort((y * width + x - 2) * 2)) + half(b.getShort((y * width + x + 2) * 2)));
                        s += r; s2 += (double) r * r; m += v; c++;
                    }
                }
                double var = (s2 - s * s / c) / c / 1.5;
                sig[n] = Math.sqrt(Math.max(var, 0)); mean[n] = m / c; n++;
            }
        }
        Integer[] idx = new Integer[n];
        for (int i = 0; i < n; i++) idx[i] = i;
        Arrays.sort(idx, (p, q) -> Double.compare(sig[p], sig[q]));
        int k = Math.max(1, n / 8);
        double[] ss = new double[k], mm = new double[k];
        for (int i = 0; i < k; i++) { ss[i] = sig[idx[i]]; mm[i] = mean[idx[i]]; }
        Arrays.sort(ss); Arrays.sort(mm);
        double sg = ss[k / 2], mu = mm[k / 2];
        return new Result(sg, mu, Math.sqrt(Math.max(shot * mu + read, 0)));
    }
}
