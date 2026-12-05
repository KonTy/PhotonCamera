package com.particlesdevs.photoncamera.processing.parameters;

import static org.junit.Assert.assertTrue;

import java.util.Random;
import org.junit.Test;

public class NightChromaDenoiseTest {
    @Test
    public void shadowChromaNoiseDropsWhileLumaAndBrightKept() {
        int w = 128, h = 64;
        int[] px = new int[w * h];
        Random r = new Random(1);
        for (int i = 0; i < px.length; i++) {
            int x = i % w;
            if (x < 64) { // dark grey with strong purple chroma noise
                int n = (int) (r.nextGaussian() * 14);
                px[i] = 0xFF000000 | (clamp(20 + n) << 16) | (clamp(20 - n / 2) << 8) | clamp(20 + n);
            } else {
                px[i] = 0xFFC8C8C8;
            }
        }
        double before = chromaVar(px, w, h, 0, 64);
        int[] ref = px.clone();
        NightChromaDenoise d = new NightChromaDenoise(w, h);
        d.accumulate(px, 0, h);
        d.finish();
        d.apply(px, 0, h);
        double after = chromaVar(px, w, h, 0, 64);
        assertTrue("before=" + before + " after=" + after, after < before * 0.1);
        for (int y = 0; y < h; y++)
            for (int x = 64; x < w; x++) assertTrue(px[y * w + x] == ref[y * w + x]);
    }

    private static int clamp(int v) { return Math.max(0, Math.min(255, v)); }

    private static double chromaVar(int[] px, int w, int h, int x0, int x1) {
        double s = 0, s2 = 0; int n = 0;
        for (int y = 0; y < h; y++)
            for (int x = x0; x < x1; x++) {
                int p = px[y * w + x];
                double d = ((p >> 16) & 255) - (p & 255) + 0.0;
                double g = ((p >> 8) & 255) - ((p & 255) + ((p >> 16) & 255)) / 2.0;
                double v = d + g; s += v; s2 += v * v; n++;
            }
        double m = s / n; return s2 / n - m * m;
    }
}
