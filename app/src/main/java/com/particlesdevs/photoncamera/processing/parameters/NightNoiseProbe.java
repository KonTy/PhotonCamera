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

    /** CFA channel (0=R,1=G,2=B) of the photosite at (x, y) for cfaPattern 0..3 (RGGB, GRBG, GBRG, BGGR); -1 if unsupported. */
    static int channelAt(int cfa, int x, int y) {
        int fx = x & 1, fy = y & 1;
        switch (cfa) {
            case 0: return (fx + fy == 1) ? 1 : (fx == 0 ? 0 : 2);
            case 1: return (fx + fy == 0 || fx + fy == 2) ? 1 : (fx == 1 ? 0 : 2);
            case 2: return (fx + fy == 0 || fx + fy == 2) ? 1 : (fx == 0 ? 2 : 0);
            case 3: return (fx + fy == 1) ? 1 : (fx == 0 ? 2 : 0);
            default: return -1;
        }
    }

    /**
     * Per-CFA-channel dark pedestal (normalized, pre-white-balance) of a merged frame: the mean of the
     * darkest 2% of 16x16 block means per channel, so the estimate is noise-averaged. Null when the
     * pattern is unsupported. (xOff, yOff) is the crop origin parity relative to the sensor pattern.
     */
    public static float[] darkPedestal(ByteBuffer f16, int width, int height, int cfa, int xOff, int yOff) {
        if (channelAt(cfa, 0, 0) < 0) return null;
        ByteBuffer b = f16.duplicate().order(ByteOrder.nativeOrder());
        int bw = width / 16, bh = height / 16;
        if (bw < 8 || bh < 8) return null;
        double[][] means = new double[3][bw * bh];
        for (int by = 0; by < bh; by++) {
            for (int bx = 0; bx < bw; bx++) {
                double[] sum = new double[3];
                int[] cnt = new int[3];
                for (int y = by * 16; y < by * 16 + 16; y++) {
                    for (int x = bx * 16; x < bx * 16 + 16; x++) {
                        int c = channelAt(cfa, x + xOff, y + yOff);
                        sum[c] += half(b.getShort((y * width + x) * 2));
                        cnt[c]++;
                    }
                }
                for (int c = 0; c < 3; c++) means[c][by * bw + bx] = sum[c] / Math.max(1, cnt[c]);
            }
        }
        float[] out = new float[3];
        int k = Math.max(4, bw * bh / 50);
        for (int c = 0; c < 3; c++) {
            Arrays.sort(means[c]);
            double a = 0;
            for (int i = 0; i < k; i++) a += means[c][i];
            out[c] = (float) Math.max(0, a / k);
        }
        return out;
    }
}
