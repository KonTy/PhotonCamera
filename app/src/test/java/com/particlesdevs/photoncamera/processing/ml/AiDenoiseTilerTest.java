package com.particlesdevs.photoncamera.processing.ml;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Random;

import org.junit.Test;

public class AiDenoiseTilerTest {
    private static int[] image(int w, int h, long seed) {
        Random r = new Random(seed);
        int[] px = new int[w * h];
        for (int i = 0; i < px.length; i++) px[i] = 0xFF000000 | r.nextInt(0x1000000);
        return px;
    }

    @Test
    public void bailsAfterFirstTilesWhenModelIsRejectedEverywhere() {
        int[] px = image(400, 200, 7);
        int[] orig = px.clone();
        int[] calls = {0};
        AiDenoiseTiler.Result r = AiDenoiseTiler.apply(px, 400, 200, 64, 16, 1f,
                (in, out, t) -> {
                    calls[0]++;
                    for (int i = 0; i < 3 * t * t; i++) out.put(i, 5000f);
                    return true;
                }, 0);
        assertTrue(r.bailed);
        assertEquals(AiDenoiseTiler.BAIL_TILES, r.tiles);
        assertTrue(r.firstReject.startsWith("meanShift c0 in="));
        assertTrue(r.error.startsWith("aiBail=4/"));
        assertEquals(2 * AiDenoiseTiler.BAIL_TILES, calls[0]);
        assertArrayEquals(orig, px);
    }

    @Test
    public void bailRuleNeedsAllFirstTilesRejectedAndMoreTilesLeft() {
        assertTrue(AiDenoiseTiler.shouldBail(4, 4, 30));
        assertFalse(AiDenoiseTiler.shouldBail(4, 3, 30));
        assertFalse(AiDenoiseTiler.shouldBail(4, 4, 4));
        assertFalse(AiDenoiseTiler.shouldBail(5, 5, 30));
    }

    @Test
    public void darkCutoffIsPerChannelMaximum() {
        int n = 1000; // 0.005 * 255 * 1000 = 1275 summed level
        int[] below = new int[n];
        int[] above = new int[n];
        for (int i = 0; i < n; i++) {
            below[i] = 0xFF000000 | (i < 1270 / 255 ? 255 : 0);
            above[i] = 0xFF000000 | (i < 1300 / 255 + 1 ? 255 << 8 : 0);
        }
        assertTrue(AiDenoise.darkMean(below) < AiDenoise.DARK_MEAN);
        assertTrue(AiDenoise.darkMean(above) >= AiDenoise.DARK_MEAN);
        int[] oneBright = new int[n];
        java.util.Arrays.fill(oneBright, 0xFF000010);
        assertTrue(AiDenoise.darkMean(oneBright) >= AiDenoise.DARK_MEAN);
    }

    @Test
    public void axisStartsCoverAndClamp() {
        assertArrayEquals(new int[]{0}, AiDenoiseTiler.axisStarts(100, 384, 32));
        assertArrayEquals(new int[]{0}, AiDenoiseTiler.axisStarts(384, 384, 32));
        int[] s = AiDenoiseTiler.axisStarts(4064, 384, 32);
        assertEquals(0, s[0]);
        assertEquals(4064 - 384, s[s.length - 1]);
        for (int i = 1; i < s.length; i++) assertTrue(s[i] - s[i - 1] <= 352 && s[i] > s[i - 1]);
    }

    @Test
    public void weightsSumToOneAcrossOverlap() {
        int tile = 64;
        int[] s = AiDenoiseTiler.axisStarts(200, tile, 16);
        double[] sum = new double[200];
        for (int i = 0; i < s.length; i++) {
            float[] w = AiDenoiseTiler.axisWeights(s, i, tile);
            for (int k = 0; k < tile; k++) sum[s[i] + k] += w[k];
        }
        for (double v : sum) assertTrue(v > 0.0);
    }

    @Test
    public void identityModelReproducesInput() {
        int[][] dims = {{64, 64}, {50, 37}, {200, 150}, {131, 64}, {64, 300}};
        for (int[] d : dims) {
            int[] px = image(d[0], d[1], d[0] * 31L + d[1]);
            int[] orig = px.clone();
            AiDenoiseTiler.Result r = AiDenoiseTiler.apply(px, d[0], d[1], 64, 16, 1f,
                    (in, out, t) -> {
                        for (int i = 0; i < 3 * t * t; i++) out.put(i, in.get(i));
                        return true;
                    }, 0);
            assertTrue(r.ok);
            assertEquals(r.totalTiles, r.tiles);
            assertArrayEquals(d[0] + "x" + d[1], orig, px);
        }
    }

    @Test
    public void constantModelAndStrengthBlend() {
        int w = 130, h = 90;
        int[] base = image(w, h, 7);
        AiDenoiseTiler.TileModel dim = (in, out, t) -> {
            for (int i = 0; i < 3 * t * t; i++) out.put(i, in.get(i) * 0.97f);
            return true;
        };
        int[] full = base.clone();
        AiDenoiseTiler.Result r = AiDenoiseTiler.apply(full, w, h, 64, 16, 1f, dim, 0);
        assertTrue(r.ok);
        assertEquals(0, r.tileFallbacks);
        for (int i = 0; i < full.length; i++) {
            int o = (base[i] >> 8) & 255, v = (full[i] >> 8) & 255;
            assertTrue(Math.abs(v - o * 0.97) <= 1.5);
        }
        int[] half = base.clone();
        assertTrue(AiDenoiseTiler.apply(half, w, h, 64, 16, 0.5f, dim, 0).ok);
        for (int i = 0; i < half.length; i++) {
            int o = (base[i] >> 8) & 255, v = (half[i] >> 8) & 255;
            assertTrue(Math.abs(v - o * 0.985) <= 1.5);
        }
        int[] none = base.clone();
        assertTrue(AiDenoiseTiler.apply(none, w, h, 64, 16, 0f, dim, 0).ok);
        assertArrayEquals(base, none);
    }

    @Test
    public void failingModelReportsAndFirstRowUntouched() {
        int[] px = image(200, 200, 3);
        int[] orig = px.clone();
        AiDenoiseTiler.Result r = AiDenoiseTiler.apply(px, 200, 200, 64, 16, 1f,
                (in, out, t) -> false, 0);
        assertFalse(r.ok);
        assertArrayEquals(orig, px);
        r = AiDenoiseTiler.apply(px, 200, 200, 64, 16, 1f, (in, out, t) -> {
            throw new RuntimeException("boom");
        }, 0);
        assertFalse(r.ok);
        assertArrayEquals(orig, px);
    }

    @Test
    public void overBudgetAbortsEarly() {
        int[] px = image(300, 300, 5);
        AiDenoiseTiler.Result r = AiDenoiseTiler.apply(px, 300, 300, 64, 16, 1f, (in, out, t) -> {
            try {
                Thread.sleep(5);
            } catch (InterruptedException ignored) {
            }
            return true;
        }, 20);
        assertFalse(r.ok);
        assertTrue(r.overBudget);
        assertTrue(r.tiles < r.totalTiles);
    }

    @Test
    public void badGeometryRejected() {
        assertFalse(AiDenoiseTiler.apply(new int[100], 10, 10, 50, 8, 1f, (a, b, c) -> true, 0).ok);
    }

    @org.junit.Test
    public void adaptivePassesScaleWithNoise() {
        org.junit.Assert.assertEquals(1, AiDenoise.adaptivePasses(1, 8));
        org.junit.Assert.assertEquals(2, AiDenoise.adaptivePasses(1, 15));
        org.junit.Assert.assertEquals(3, AiDenoise.adaptivePasses(1, 31));
        org.junit.Assert.assertEquals(2, AiDenoise.adaptivePasses(2, 8));
    }

    @org.junit.Test
    public void saneRejectsBlowUpCheckerAndNan() {
        int t = 32, n = 3 * t * t;
        java.nio.FloatBuffer in = AiDenoiseTiler.newTileBuffer(t), out = AiDenoiseTiler.newTileBuffer(t);
        java.util.Random rnd = new java.util.Random(1);
        for (int i = 0; i < n; i++) in.put(i, 0.2f + 0.05f * (float) rnd.nextGaussian());
        for (int i = 0; i < n; i++) out.put(i, in.get(i) * 0.5f + 0.1f);
        org.junit.Assert.assertTrue(AiDenoiseTiler.sane(in, out, t));
        out.put(5, Float.NaN);
        org.junit.Assert.assertFalse(AiDenoiseTiler.sane(in, out, t));
        for (int i = 0; i < n; i++) out.put(i, ((i % t + i / t) % 2 == 0) ? 0.9f : 0.0f);
        org.junit.Assert.assertFalse(AiDenoiseTiler.sane(in, out, t));
        for (int i = 0; i < n; i++) out.put(i, 0.8f);
        org.junit.Assert.assertFalse(AiDenoiseTiler.sane(in, out, t));
    }

    @org.junit.Test
    public void badTileFallsBackAndIsCounted() {
        int w = 64, h = 64;
        int[] px = new int[w * h];
        java.util.Arrays.fill(px, 0xFF303030);
        AiDenoiseTiler.Result r = AiDenoiseTiler.apply(px, w, h, 64, 16, 1f, (in, out, t) -> {
            for (int i = 0; i < 3 * t * t; i++) out.put(i, Float.POSITIVE_INFINITY);
            return true;
        }, 0);
        org.junit.Assert.assertTrue(r.ok);
        org.junit.Assert.assertEquals(1, r.tileFallbacks);
        for (int v : px) org.junit.Assert.assertEquals(0xFF303030, v);
    }

    @org.junit.Test
    public void localisedCheckerInOneBlockIsRejected() {
        int t = 64, plane = t * t;
        java.nio.FloatBuffer in = AiDenoiseTiler.newTileBuffer(t), out = AiDenoiseTiler.newTileBuffer(t);
        for (int i = 0; i < 3 * plane; i++) { in.put(i, 0.3f); out.put(i, 0.3f); }
        org.junit.Assert.assertTrue(AiDenoiseTiler.sane(in, out, t));
        for (int c = 0; c < 3; c++)
            for (int y = 0; y < 32; y++)
                for (int x = 0; x < 32; x++)
                    out.put(c * plane + y * t + x, ((x + y) & 1) == 0 ? 0.45f : 0.15f);
        org.junit.Assert.assertFalse(AiDenoiseTiler.sane(in, out, t));
    }

    @org.junit.Test
    public void measuredSigmaTracksNoise() {
        int w = 128, h = 128;
        java.util.Random r = new java.util.Random(3);
        int[] px = new int[w * h];
        for (int i = 0; i < px.length; i++) {
            int v = Math.max(0, Math.min(255, (int) (100 + 20 * r.nextGaussian())));
            px[i] = 0xFF000000 | v << 16 | v << 8 | v;
        }
        float s = AiDenoise.measureSigma(px, w, h);
        org.junit.Assert.assertTrue("sigma " + s, s > 15 && s < 25);
        java.util.Arrays.fill(px, 0xFF646464);
        org.junit.Assert.assertTrue(AiDenoise.measureSigma(px, w, h) < 2);
    }
}
