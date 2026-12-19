package com.particlesdevs.photoncamera.processing.parameters;

import static org.junit.Assert.assertTrue;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;

import org.junit.Test;

public class NightFloatToneTest {
    static final int W = 640, H = 480;

    /** Dark smooth gradient with mild noise; source values are float (sub-8-bit). */
    static float[] source(boolean exact8) {
        return source(exact8, 4, 40f);
    }

    static float[] source(boolean exact8, float lo, float span) {
        Random r = new Random(7);
        float[] f = new float[W * H * 3];
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                float base = lo + span * x / W + 6f * y / H;
                for (int c = 0; c < 3; c++) {
                    float v = base * (c == 0 ? 1.1f : c == 2 ? 0.9f : 1f) + (float) r.nextGaussian() * 0.8f;
                    v = Math.max(0, Math.min(255, v));
                    f[(y * W + x) * 3 + c] = exact8 ? Math.round(v) : v;
                }
            }
        }
        return f;
    }

    static int[] to10(float[] f) {
        int[] w = new int[W * H];
        for (int i = 0; i < w.length; i++) {
            int p = 3 << 30;
            for (int c = 0; c < 3; c++) p |= Math.round(f[i * 3 + c] * 1023f / 255f) << (10 * c);
            w[i] = p;
        }
        return w;
    }

    static int ch(int code10, int c) { return (code10 >> (10 * c)) & 1023; }

    @Test
    public void tenBitMatchesEightBitPathWithinOneLsbOnExactSource() {
        float[] f = NightFloatTone.unpack10(to10(source(true, 70, 120f)), W * H);
        int[] px = NightFloatTone.quantize8(f, W * H);
        int[] ref = px.clone();
        NightOutputCleanup.apply(ref, W, H, null, null);
        NightFloatTone tone = new NightFloatTone();
        NightOutputCleanup.Stats s = NightOutputCleanup.apply(px, W, H, null, tone);
        int[] codes = tone.compose(f, s.pre8, px, W, H);
        int worst = 0;
        for (int i = 0; i < codes.length; i++) {
            for (int c = 0; c < 3; c++) {
                int a = Math.round(ch(codes[i], c) * 255f / 1023f);
                int b = (ref[i] >> (16 - 8 * c)) & 255;
                // the 8-bit reference adds +-1 shadow dither below level 48; the float path skips it
                worst = Math.max(worst, Math.abs(a - b));
            }
        }
        assertTrue("worst diff " + worst, worst <= 1);
    }

    @Test
    public void floatSourceKeepsMoreShadowCodesThanEightBit() {
        float[] f = NightFloatTone.unpack10(to10(source(false)), W * H);
        int[] px = NightFloatTone.quantize8(f, W * H);
        NightFloatTone tone = new NightFloatTone();
        NightOutputCleanup.Stats s = NightOutputCleanup.apply(px, W, H, null, tone);
        assertTrue(tone.lutApplied);
        int[] codes = tone.compose(f, s.pre8, px, W, H);
        Set<Integer> d10 = new HashSet<>(), d8 = new HashSet<>();
        for (int i = 0; i < codes.length; i++) {
            d10.add(ch(codes[i], 1));
            d8.add((px[i] >> 8) & 255);
        }
        assertTrue("10-bit " + d10.size() + " vs 8-bit " + d8.size(), d10.size() >= 2 * d8.size());
    }

    @Test
    public void eightBitPathIsUnchangedWithoutTone() {
        int[] a = NightOutputCleanupTest.synthetic(3, 20);
        int[] b = a.clone();
        NightOutputCleanup.apply(a, NightOutputCleanupTest.W, NightOutputCleanupTest.H);
        NightOutputCleanup.apply(b, NightOutputCleanupTest.W, NightOutputCleanupTest.H, null, null);
        assertTrue(java.util.Arrays.equals(a, b));
    }
}
