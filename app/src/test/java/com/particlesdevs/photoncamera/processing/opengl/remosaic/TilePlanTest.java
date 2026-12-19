package com.particlesdevs.photoncamera.processing.opengl.remosaic;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

public class TilePlanTest {
    @Test
    public void tilesCoverFrameExactlyOnce() {
        int w = 16320, h = 12256;
        int margin = 8 + 3, p = 8;
        int max = 4096;
        int tw = TilePlan.coreSize(2048, max, 2 * margin + p);
        int th = TilePlan.coreSize(1024, max, 2 * margin);
        int[] hits = new int[w * 4];
        List<int[]> tiles = TilePlan.tiles(w, h, tw, th);
        long area = 0;
        for (int[] t : tiles) {
            assertEquals(0, t[0] & 1);
            assertTrue(t[2] - t[0] + 2 * margin + p <= max);
            assertTrue(t[3] - t[1] + 2 * margin <= max);
            area += (long) (t[2] - t[0]) * (t[3] - t[1]);
            if (t[1] == 0) for (int x = t[0]; x < t[2]; x++) hits[x]++;
        }
        assertEquals((long) w * h, area);
        for (int x = 0; x < w; x++) assertEquals(1, hits[x]);
    }

    @Test
    public void coreSizeRespectsSmallLimits() {
        assertEquals(2048 - 30, TilePlan.coreSize(4096, 2048, 30));
        assertEquals(1000, TilePlan.coreSize(1001, 8192, 0));
    }

    @Test(expected = IllegalArgumentException.class)
    public void coreSizeRejectsTinyLimit() {
        TilePlan.coreSize(2048, 20, 19);
    }

    @Test
    public void oddFrameEdges() {
        List<int[]> tiles = TilePlan.tiles(7, 5, 4, 3);
        assertEquals(4, tiles.size());
        int[] last = tiles.get(3);
        assertEquals(4, last[0]);
        assertEquals(3, last[1]);
        assertEquals(7, last[2]);
        assertEquals(5, last[3]);
    }
}
