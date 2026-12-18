package com.particlesdevs.photoncamera.processing;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.nio.ShortBuffer;

import org.junit.Test;

public class MultiCellCfaTest {
    private static final int BLACK = 64, WHITE = 1023;

    /** Native 16-cell frame of a flat colour field with an optional 2x2 sub-pattern gain. */
    private static ShortBuffer field(int w, int h, int stride, int cell, int[] level, float subGain) {
        ShortBuffer b = ShortBuffer.allocate(stride * h);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int c = MultiCellCfa.color(x, y, cell);
            float g = ((x & 1) == 0 && (y & 1) == 0) ? subGain : 1f;
            b.put(y * stride + x, (short) Math.round(BLACK + level[c] * g));
        }
        return b;
    }

    @Test public void cfaPhaseOf16CellAndQuadAndBayer() {
        assertEquals(MultiCellCfa.R, MultiCellCfa.color(3, 3, 4));
        assertEquals(MultiCellCfa.G, MultiCellCfa.color(4, 0, 4));
        assertEquals(MultiCellCfa.G, MultiCellCfa.color(0, 7, 4));
        assertEquals(MultiCellCfa.B, MultiCellCfa.color(7, 4, 4));
        assertEquals(MultiCellCfa.R, MultiCellCfa.color(8, 8, 4));
        assertEquals(MultiCellCfa.B, MultiCellCfa.color(3, 2, 2));
        assertEquals(MultiCellCfa.R, MultiCellCfa.bayer(0, 0));
        assertEquals(MultiCellCfa.G, MultiCellCfa.bayer(1, 0));
        assertEquals(MultiCellCfa.B, MultiCellCfa.bayer(1, 1));
        byte[] p = MultiCellCfa.pattern(4);
        assertEquals(64, p.length);
        assertEquals(0, p[0]);
        assertEquals(1, p[4]);
        assertEquals(1, p[4 * 8]);
        assertEquals(2, p[7 * 8 + 7]);
        assertArrayEquals(new byte[]{0, 1, 1, 2}, MultiCellCfa.pattern(1));
    }

    @Test public void colorCountMatchesBruteForce() {
        for (int c = 0; c < 3; c++) {
            long n = 0;
            for (int y = 3; y < 17; y++) for (int x = 5; x < 22; x++) if (MultiCellCfa.color(x, y, 4) == c) n++;
            assertEquals(n, MultiCellCfa.colorCount(5, 22, 3, 17, 4, c));
        }
    }

    @Test public void measureFlattensSubPattern() {
        int[] level = {36, 94, 59};
        ShortBuffer in = field(64, 64, 64, 4, level, 1.1f);
        MultiCellCfa.Stats s = MultiCellCfa.measure(in, 64, 64, 64, 4, BLACK, WHITE);
        // Gained samples equal within each colour.
        for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x++) {
            int c = MultiCellCfa.color(x, y, 4);
            float v = ((in.get(y * 64 + x) & 0xFFFF) - BLACK) * s.gains[y * 8 + x];
            assertEquals(s.colorMean[c], v, 0.6f);
        }
        assertTrue(s.colorMean[MultiCellCfa.G] > s.colorMean[MultiCellCfa.B]);
    }

    @Test public void binAveragesSubBlocksIntoQuadBayer() {
        int w = 16, h = 16, stride = 20;
        ShortBuffer in = ShortBuffer.allocate(stride * h);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) in.put(y * stride + x, (short) (BLACK + x + 10 * y));
        ShortBuffer out = ShortBuffer.allocate(64);
        MultiCellCfa.binCells(in, w, h, stride, MultiCellCfa.uniform(4, 1, 1, 1), BLACK, WHITE, out);
        // (x, y) of the output averages input (2x..2x+1, 2y..2y+1).
        assertEquals(BLACK + Math.round(0.5f + 5f), out.get(0));
        assertEquals(BLACK + Math.round(2 * 3 + 0.5f + 10 * (2 * 2 + 0.5f)), out.get(2 * 8 + 3));
        for (int y = 0; y < 8; y++) for (int x = 0; x < 8; x++)
            assertEquals(MultiCellCfa.color(2 * x, 2 * y, 4), MultiCellCfa.color(x, y, 2));
    }

    /** Flat-fielding pulls every position to its colour mean, which includes the sub-pattern average. */
    private static void assertFlatBayer(ShortBuffer out, int w, int h, int[] level, float subGain, float tol) {
        float mean = 1f + (subGain - 1f) / 4f;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int t = MultiCellCfa.bayer(x, y);
            assertEquals("at " + x + "," + y, BLACK + level[t] * mean, out.get(y * w + x) & 0xFFFF, tol);
        }
    }

    @Test public void remosaicFlatColourFieldIsExactRggb() {
        int[] level = {36, 94, 59};
        int w = 40, h = 32;
        ShortBuffer in = field(w, h, w + 3, 4, level, 1.1f);
        MultiCellCfa.Stats s = MultiCellCfa.measure(in, w, h, w + 3, 4, BLACK, WHITE);
        ShortBuffer out = ShortBuffer.allocate(w * h);
        MultiCellCfa.remosaic(in, w, h, w + 3, s, BLACK, WHITE, out);
        assertFlatBayer(out, w, h, level, 1.1f, 1.01f);
    }

    @Test public void binnedThenRemosaicYieldsFlatBayer() {
        int[] level = {44, 118, 72};
        int w = 32, h = 32;
        ShortBuffer in = field(w, h, w, 4, level, 0.9f);
        MultiCellCfa.Stats s = MultiCellCfa.measure(in, w, h, w, 4, BLACK, WHITE);
        ShortBuffer quad = ShortBuffer.allocate(16 * 16);
        MultiCellCfa.binCells(in, w, h, w, s, BLACK, WHITE, quad);
        ShortBuffer out = ShortBuffer.allocate(16 * 16);
        MultiCellCfa.remosaic(quad, 16, 16, 16, MultiCellCfa.binned(s), BLACK, WHITE, out);
        assertFlatBayer(out, 16, 16, level, 0.9f, 1.01f);
    }

    @Test public void remosaicKeepsVerticalEdgeSharpAndColourCorrect() {
        // Neutral-ish scene: dark left half, bright right half, edge at x = 32 (block aligned).
        int w = 64, h = 32;
        int[] colour = {40, 100, 60};
        ShortBuffer in = ShortBuffer.allocate(w * h);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            int c = MultiCellCfa.color(x, y, 4);
            int scale = x < 32 ? 1 : 4;
            in.put(y * w + x, (short) (BLACK + colour[c] * scale));
        }
        MultiCellCfa.Stats s = MultiCellCfa.uniform(4, 100, 250, 150);
        ShortBuffer out = ShortBuffer.allocate(w * h);
        MultiCellCfa.remosaic(in, w, h, w, s, BLACK, WHITE, out);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
            if (Math.abs(x - 32) < 8 || x < 2 || x > w - 3) continue; // edge band and borders
            int t = MultiCellCfa.bayer(x, y);
            int expect = BLACK + colour[t] * (x < 32 ? 1 : 4);
            assertEquals("at " + x + "," + y, expect, out.get(y * w + x) & 0xFFFF, 2f);
        }
        // Right next to the edge, each side keeps its own brightness (no smear across).
        assertTrue((out.get(5 * w + 31) & 0xFFFF) < BLACK + 200);
        assertTrue((out.get(5 * w + 32) & 0xFFFF) > BLACK + 120);
    }

    @Test public void remosaicClampsToWhite() {
        int w = 16, h = 16;
        ShortBuffer in = field(w, h, w, 4, new int[]{900, 959, 900}, 1f);
        ShortBuffer out = ShortBuffer.allocate(w * h);
        MultiCellCfa.remosaic(in, w, h, w, MultiCellCfa.uniform(4, 900, 400, 900), BLACK, WHITE, out);
        for (int i = 0; i < w * h; i++) assertTrue((out.get(i) & 0xFFFF) <= WHITE);
    }
}
