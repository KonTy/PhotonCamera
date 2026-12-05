package com.particlesdevs.photoncamera.processing.parameters;

import android.graphics.Bitmap;

import java.util.Arrays;
import java.util.Locale;
import java.util.stream.IntStream;

/**
 * Post-render clean-up for stacked Night output, in display (sRGB) space:
 * <ol>
 * <li>per-channel black point, so the white-balance-amplified pedestal does not tint shadows;</li>
 * <li>isolated impulse (hot pixel / RTS) removal against the local median, only above k*sigma;</li>
 * <li>edge-preserving luma/RGB bilateral denoise whose strength follows the measured noise.</li>
 * </ol>
 * The noise level is measured from the image itself, so strength tracks the applied gain.
 */
public final class NightOutputCleanup {
    static final int MAX_BLACK_OFFSET = 40;
    static final float BLACK_PERCENTILE = 0.005f;
    static final int BLACK_BRIGHT_GUARD = 60;

    public static final class Stats {
        public final int[] blackOffsets = new int[3];
        public boolean blackApplied;
        public double noiseSigma;
        public double rangeSigma;
        public int impulses;
        public long elapsedMs;

        @Override
        public String toString() {
            return String.format(Locale.US,
                    "blackOffsetsRGB=%d/%d/%d blackApplied=%b noiseSigma=%.2f denoiseStrength=%.1f impulsesFiltered=%d cleanupMs=%d",
                    blackOffsets[0], blackOffsets[1], blackOffsets[2], blackApplied, noiseSigma, rangeSigma,
                    impulses, elapsedMs);
        }
    }

    private NightOutputCleanup() {}

    public static Stats apply(Bitmap bmp) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        int[] px = new int[w * h];
        bmp.getPixels(px, 0, w, 0, 0, w, h);
        Stats s = apply(px, w, h);
        bmp.setPixels(px, 0, w, 0, 0, w, h);
        return s;
    }

    public static Stats apply(int[] px, int w, int h) {
        long t0 = System.currentTimeMillis();
        Stats s = new Stats();
        blackPoint(px, s);
        int[] y = lumaPlane(px, w, h);
        s.noiseSigma = estimateNoise(y, w, h);
        s.impulses = removeImpulses(px, y, w, h, s.noiseSigma);
        s.rangeSigma = Math.max(0, Math.min(28, 2.2 * s.noiseSigma));
        if (s.rangeSigma >= 3) bilateral(px, w, h, s.rangeSigma);
        s.elapsedMs = System.currentTimeMillis() - t0;
        return s;
    }

    static int[] lumaPlane(int[] px, int w, int h) {
        int[] y = new int[w * h];
        IntStream.range(0, h).parallel().forEach(r -> {
            for (int i = r * w, e = i + w; i < e; i++) y[i] = luma(px[i]);
        });
        return y;
    }

    static int luma(int p) {
        return (77 * ((p >> 16) & 255) + 150 * ((p >> 8) & 255) + 29 * (p & 255)) >> 8;
    }

    /** Subtracts each channel's 0.5th percentile (capped) unless the scene has no real blacks. */
    static void blackPoint(int[] px, Stats s) {
        int[][] hist = new int[3][256];
        int n = 0;
        for (int i = 0; i < px.length; i += 3, n++) {
            int p = px[i];
            hist[0][(p >> 16) & 255]++;
            hist[1][(p >> 8) & 255]++;
            hist[2][p & 255]++;
        }
        int target = Math.max(1, (int) (n * BLACK_PERCENTILE));
        int[] off = new int[3];
        int maxP = 0;
        for (int c = 0; c < 3; c++) {
            int acc = 0, v = 0;
            while (v < 255 && (acc += hist[c][v]) < target) v++;
            maxP = Math.max(maxP, v);
            off[c] = Math.min(v, MAX_BLACK_OFFSET);
        }
        if (maxP > BLACK_BRIGHT_GUARD) return;
        s.blackOffsets[0] = off[0];
        s.blackOffsets[1] = off[1];
        s.blackOffsets[2] = off[2];
        if (off[0] + off[1] + off[2] == 0) return;
        s.blackApplied = true;
        int[][] lut = new int[3][256];
        for (int c = 0; c < 3; c++) {
            for (int v = 0; v < 256; v++) {
                lut[c][v] = Math.max(0, Math.min(255, Math.round((v - off[c]) * 255f / (255 - off[c]))));
            }
        }
        IntStream.range(0, px.length / 1024 + 1).parallel().forEach(b -> {
            for (int i = b * 1024, e = Math.min(px.length, i + 1024); i < e; i++) {
                int p = px[i];
                px[i] = 0xFF000000 | (lut[0][(p >> 16) & 255] << 16) | (lut[1][(p >> 8) & 255] << 8)
                        | lut[2][p & 255];
            }
        });
    }

    /** Robust luma noise std (levels) from the 3x3 residual of dark/mid pixels (MAD). */
    static double estimateNoise(int[] y, int w, int h) {
        int[] hist = new int[256];
        int count = 0;
        for (int r = 2; r < h - 2; r += 3) {
            for (int x = 2; x < w - 2; x += 3) {
                int i = r * w + x;
                if (y[i] > 140) continue;
                int sum = y[i - w - 1] + y[i - w] + y[i - w + 1] + y[i - 1] + y[i + 1]
                        + y[i + w - 1] + y[i + w] + y[i + w + 1];
                int d = Math.abs(y[i] * 8 - sum) / 8;
                hist[Math.min(d, 255)]++;
                count++;
            }
        }
        if (count < 100) return 0;
        int acc = 0, med = 0;
        while (med < 255 && (acc += hist[med]) < count / 2) med++;
        // residual std = sigma*sqrt(1+1/8); MAD of |N(0,s)| median = 0.6745 s
        return (med + 0.5) / 0.6745 / Math.sqrt(1.125);
    }

    /** Replaces pixels more than k*sigma from the 5x5 median; returns how many were replaced. */
    static int removeImpulses(int[] px, int[] y, int w, int h, double sigma) {
        final int thr = (int) Math.max(10, Math.round(4.0 * sigma));
        final int pre = thr * 6 / 10;
        int[] out = px.clone();
        int[] counts = new int[h];
        IntStream.range(2, h - 2).parallel().forEach(r -> {
            int[] win = new int[24];
            int c = 0;
            for (int x = 2; x < w - 2; x++) {
                int i = r * w + x, v = y[i], sum = 0, k = 0;
                for (int dy = -2; dy <= 2; dy++) {
                    int o = i + dy * w;
                    for (int dx = -2; dx <= 2; dx++) {
                        if ((dy | dx) == 0) continue;
                        int n = y[o + dx];
                        win[k++] = n;
                        sum += n;
                    }
                }
                int mean = sum / 24;
                if (Math.abs(v - mean) <= pre) continue;
                Arrays.sort(win);
                int med = (win[11] + win[12]) >> 1;
                if (Math.abs(v - med) <= thr) continue;
                int d = med - v, p = px[i];
                out[i] = 0xFF000000 | (cl(((p >> 16) & 255) + d) << 16) | (cl(((p >> 8) & 255) + d) << 8)
                        | cl((p & 255) + d);
                c++;
            }
            counts[r] = c;
        });
        System.arraycopy(out, 0, px, 0, px.length);
        int total = 0;
        for (int c : counts) total += c;
        return total;
    }

    private static int cl(int v) {
        return v < 0 ? 0 : Math.min(v, 255);
    }

    /** 5x5 (corner-less) bilateral on RGB, range weights from luma differences. */
    static void bilateral(int[] px, int w, int h, double sigmaR) {
        int[] y = lumaPlane(px, w, h);
        float[] rw = new float[256];
        for (int d = 0; d < 256; d++) rw[d] = (float) Math.exp(-0.5 * d * d / (sigmaR * sigmaR));
        final float[] sw = {1f, 0.8f, 0.45f};
        int[] out = px.clone();
        IntStream.range(2, h - 2).parallel().forEach(r -> {
            for (int x = 2; x < w - 2; x++) {
                int i = r * w + x, v = y[i];
                if (v > 200) continue;
                float wr = 0, wg = 0, wb = 0, ws = 0;
                for (int dy = -2; dy <= 2; dy++) {
                    int ady = Math.abs(dy);
                    for (int dx = -2; dx <= 2; dx++) {
                        int adx = Math.abs(dx);
                        if (adx + ady > 3) continue;
                        int j = i + dy * w + dx;
                        float wt = sw[Math.max(adx, ady)] * rw[Math.abs(y[j] - v)];
                        int p = px[j];
                        wr += wt * ((p >> 16) & 255);
                        wg += wt * ((p >> 8) & 255);
                        wb += wt * (p & 255);
                        ws += wt;
                    }
                }
                out[i] = 0xFF000000 | ((int) (wr / ws + 0.5f) << 16) | ((int) (wg / ws + 0.5f) << 8)
                        | (int) (wb / ws + 0.5f);
            }
        });
        System.arraycopy(out, 0, px, 0, px.length);
    }
}
