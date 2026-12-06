package com.particlesdevs.photoncamera.processing.parameters;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.Test;

public class TemporalSpikeScrubTest {
    static final int W = 64, H = 64, N = 12;

    static List<ByteBuffer> frames(int[][] spikes, int[] star) {
        Random r = new Random(3);
        List<ByteBuffer> l = new ArrayList<>();
        for (int f = 0; f < N; f++) {
            ByteBuffer b = ByteBuffer.allocate(W * H * 2).order(ByteOrder.LITTLE_ENDIAN);
            for (int i = 0; i < W * H; i++) b.putShort(i * 2, (short) (64 + (int) (r.nextGaussian() * 3)));
            for (int[] s : spikes) if (s[0] == f) b.putShort(s[1] * 2, (short) 400);
            if (star != null) b.putShort(star[0] * 2, (short) 500);
            l.add(b);
        }
        return l;
    }

    @Test
    public void randomSpikesReplacedAndConsistentStarKept() {
        int a = 30 * W + 30, b = 40 * W + 20, star = 20 * W + 50;
        List<ByteBuffer> f = frames(new int[][]{{0, a}, {5, b}}, new int[]{star});
        int n = RawHotPixelScrub.scrubTemporalSpikes(f, 0, W, H, 5f);
        assertTrue(n >= 2 && n < 20);
        assertTrue((f.get(0).getShort(a * 2) & 0xFFFF) < 100);
        assertTrue((f.get(5).getShort(b * 2) & 0xFFFF) < 100);
        assertEquals(500, f.get(3).getShort(star * 2) & 0xFFFF);
    }
}
