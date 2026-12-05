package com.particlesdevs.photoncamera.processing.parameters;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.Random;
import org.junit.Test;

/** Host harness: synthetic shaken, noisy frames merged naively vs aligned with blurred-frame rejection. */
public class NightStackHarnessTest {
    private static final int N = 96;

    private static float[] scene() {
        float[] img = new float[N * N];
        for (int y = 0; y < N; y++)
            for (int x = 0; x < N; x++)
                img[y * N + x] = ((x / 12 + y / 12) % 2 == 0 ? 200f : 60f) + (x > 70 && y < 25 ? 0 : 0);
        return img;
    }

    private static float[] shake(float[] src, int dx, int dy, int blur, Random r, float noise) {
        float[] out = new float[N * N];
        for (int y = 0; y < N; y++)
            for (int x = 0; x < N; x++) {
                float acc = 0;
                for (int b = 0; b <= blur; b++) {
                    int sx = Math.min(N - 1, Math.max(0, x + dx + b));
                    int sy = Math.min(N - 1, Math.max(0, y + dy));
                    acc += src[sy * N + sx];
                }
                out[y * N + x] = acc / (blur + 1) + (float) r.nextGaussian() * noise;
            }
        return out;
    }

    private static double sharpness(float[] img) {
        double e = 0;
        for (int y = 8; y < N - 8; y++)
            for (int x = 8; x < N - 8; x++) {
                float g = img[y * N + x + 1] - img[y * N + x - 1];
                e += g * g;
            }
        return e;
    }

    private static double noise(float[] img) {
        // Flat interior of one checker cell.
        double s = 0, s2 = 0; int n = 0;
        for (int y = 14; y < 22; y++)
            for (int x = 38; x < 46; x++) {
                double v = img[y * N + x]; s += v; s2 += v * v; n++;
            }
        double m = s / n;
        return Math.sqrt(s2 / n - m * m);
    }

    private static int[] align(float[] ref, float[] f) {
        double best = Double.MAX_VALUE; int bx = 0, by = 0;
        for (int dy = -6; dy <= 6; dy++)
            for (int dx = -6; dx <= 6; dx++) {
                double d = 0;
                for (int y = 8; y < N - 8; y++)
                    for (int x = 8; x < N - 8; x++) {
                        float diff = ref[y * N + x] - f[(y + dy) * N + x + dx];
                        d += diff * diff;
                    }
                if (d < best) { best = d; bx = dx; by = dy; }
            }
        return new int[]{bx, by};
    }

    private static float[] merge(float[][] frames, boolean aligned) {
        float[] ref = frames[0];
        float[] acc = new float[N * N];
        for (float[] f : frames) {
            int[] sh = aligned ? align(ref, f) : new int[]{0, 0};
            for (int y = 8; y < N - 8; y++)
                for (int x = 8; x < N - 8; x++) acc[y * N + x] += f[(y + sh[1]) * N + x + sh[0]];
        }
        for (int i = 0; i < acc.length; i++) acc[i] /= frames.length;
        return acc;
    }

    @Test public void alignedMergeWithRejectionBeatsNaiveAverage() {
        Random r = new Random(7);
        float[] sc = scene();
        int n = 24;
        float[][] frames = new float[n][];
        float[] shakiness = new float[n];
        for (int i = 0; i < n; i++) {
            int blur = i % 6 == 0 ? 5 : 1;
            shakiness[i] = blur;
            frames[i] = shake(sc, r.nextInt(7) - 3, r.nextInt(7) - 3, blur, r, 12f);
        }
        // Sharpest frame first, blurred ones dropped per NightHandheldPolicy.
        int keep = NightHandheldPolicy.keepCount(shakiness);
        float[][] kept = new float[keep][];
        int k = 0;
        for (int pass = 0; pass < 2 && k < keep; pass++)
            for (int i = 0; i < n && k < keep; i++)
                if ((pass == 0) == (shakiness[i] <= 1)) kept[k++] = frames[i];
        float[] naive = merge(frames, false);
        float[] good = merge(kept, true);
        double sharpNaive = sharpness(naive), sharpGood = sharpness(good);
        double noiseSingle = noise(frames[1]), noiseGood = noise(good);
        System.out.println("night-harness sharpness naive=" + (long) sharpNaive + " aligned+reject="
                + (long) sharpGood + " noise single=" + noiseSingle + " merged=" + noiseGood
                + " kept=" + keep + "/" + n);
        assertTrue(sharpGood > sharpNaive * 1.1);
        assertTrue(noiseGood < noiseSingle / 2);
    }

    @Test public void extendWhenIsoSaturatedRestoresBrightnessWithinCeiling() {
        long sec = 1_000_000_000L;
        IsoExpoSelector.ExpoPair p = new IsoExpoSelector.ExpoPair(sec / 124, 100_000L, sec, 16000, 100, 16000, 100);
        double wanted = (double) (sec / 31) * 16000;
        p.extendWhenIsoSaturated(wanted, sec / 30);
        assertTrue(p.exposure > sec / 124);
        assertTrue(p.exposure <= sec / 30);
        IsoExpoSelector.ExpoPair low = new IsoExpoSelector.ExpoPair(sec / 124, 100_000L, sec, 800, 100, 16000, 100);
        low.extendWhenIsoSaturated(wanted, sec / 30);
        assertEquals(sec / 124, low.exposure);
    }

    private static double rmse(float[] a, float[] truth) {
        double e = 0; int c = 0;
        for (int y = 10; y < N - 10; y++)
            for (int x = 10; x < N - 10; x++) { double d = a[y * N + x] - truth[y * N + x]; e += d * d; c++; }
        return Math.sqrt(e / c);
    }

    @Test public void kappaSigmaStreamingWithHotPixelsBeatsPlainMean() {
        Random r = new Random(11);
        float[] sc = scene();
        int frames = 48;
        int[] hotIdx = new int[12];
        for (int i = 0; i < hotIdx.length; i++) hotIdx[i] = (20 + r.nextInt(N - 40)) * N + 20 + r.nextInt(N - 40);
        NightStackAccumulator acc = new NightStackAccumulator(N, N, 2.5f);
        float[] plain = new float[N * N];
        for (int k = 0; k < frames; k++) {
            int sx = r.nextInt(7) - 3, sy = r.nextInt(7) - 3;
            float[] f = shake(sc, sx, sy, 0, r, 12f);
            for (int i = 0; i < N * N; i++) if (r.nextInt(40) == 0) f[i] += 300f; // transient outliers
            for (int h : hotIdx) f[h] += 400f; // fixed sensor hot pixels
            acc.add(f, -sx, -sy, 12f);
            for (int y = 10; y < N - 10; y++)
                for (int x = 10; x < N - 10; x++) plain[y * N + x] += f[(y - sy) * N + x - sx] / frames;
        }
        float[] clipped = acc.result();
        double ePlain = rmse(plain, sc), eClip = rmse(clipped, sc);
        System.out.println("night-harness streaming kappa-sigma rmse=" + eClip + " plain-mean rmse=" + ePlain
                + " frames=" + frames + " stateFloatsPerPixel=3");
        assertTrue(eClip < ePlain * 0.5);
        int found = 0;
        for (int h : hotIdx) if (acc.isHot(h % N, h / N)) found++;
        assertTrue("hot pixels found " + found, found >= hotIdx.length - 1);
    }

    @Test public void stackedGainCeilingRaisesBrightnessLimitWithFrames() {
        assertEquals(3f, NightHandheldPolicy.stackedGainCeiling(3f, 9f, 1), 1e-4);
        float g = NightHandheldPolicy.stackedGainCeiling(3f, 9f, 24);
        assertTrue(g > 9f && g <= NightHandheldPolicy.NIGHT_GAIN_MAX);
    }
}
