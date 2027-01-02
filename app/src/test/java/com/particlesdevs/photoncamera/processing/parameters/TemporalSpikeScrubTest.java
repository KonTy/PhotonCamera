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

    static ByteBuffer pack(ByteBuffer plain, int bits) {
        ByteBuffer out = ByteBuffer.allocate((W * H * bits + 7) / 8 + 4);
        long acc = 0;
        int nb = 0, pos = 0;
        for (int i = 0; i < W * H; i++) {
            acc |= (long) (plain.getShort(i * 2) & ((1 << bits) - 1)) << nb;
            nb += bits;
            while (nb >= 8) { out.put(pos++, (byte) acc); acc >>>= 8; nb -= 8; }
        }
        if (nb > 0) out.put(pos, (byte) acc);
        return out;
    }

    @Test
    public void packedRowReadMatchesSampleReadAndPlainResult() {
        for (int bits : new int[]{10, 12, 14}) {
            List<ByteBuffer> plain = frames(new int[][]{{0, 30 * W + 30}, {5, 40 * W + 20}}, new int[]{20 * W + 50});
            List<ByteBuffer> packed = new ArrayList<>();
            for (ByteBuffer b : plain) packed.add(pack(b, bits));
            RawHotPixelScrub.Px px = RawHotPixelScrub.packed(packed.get(0), bits);
            int[] row = new int[W];
            for (int y : new int[]{0, 7, H - 1}) {
                px.getRow(y * W, row, W);
                for (int x = 0; x < W; x++) assertEquals(px.get(y * W + x), row[x]);
            }
            int[] mp = RawHotPixelScrub.buildMap(plain, 0, W, H, 64, 1023);
            assertTrue(java.util.Arrays.binarySearch(mp, 20 * W + 50) >= 0);
            assertTrue(java.util.Arrays.equals(mp, RawHotPixelScrub.buildMap(packed, bits, W, H, 64, 1023)));
            int a = RawHotPixelScrub.scrubTemporalSpikes(plain, 0, W, H, 5f);
            int b = RawHotPixelScrub.scrubTemporalSpikes(packed, bits, W, H, 5f);
            assertEquals(a, b);
            for (int f = 0; f < N; f++) {
                RawHotPixelScrub.Px q = RawHotPixelScrub.packed(packed.get(f), bits);
                for (int i = 0; i < W * H; i++) assertEquals(plain.get(f).getShort(i * 2) & 0xFFFF, q.get(i));
            }
        }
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

    /** A point source as a lens renders it: a peak with weaker light on the four neighbours. */
    static void star(ByteBuffer b, int i) {
        b.putShort(i * 2, (short) 500);
        for (int j : new int[]{i - 1, i + 1, i - W, i + W}) b.putShort(j * 2, (short) 200);
    }

    @Test
    public void starsSurviveBothScrubsWhereverTheyDrift() {
        int still = 20 * W + 20, hot = 40 * W + 40;
        List<ByteBuffer> f = frames(new int[0][], null);
        for (int n = 0; n < N; n++) {
            star(f.get(n), still);
            star(f.get(n), 10 * W + 4 + 4 * n); // moving: a different place in every frame
            f.get(n).putShort(hot * 2, (short) 500);
        }
        int[] map = RawHotPixelScrub.buildMap(f, 0, W, H, 64, 1023);
        assertTrue(java.util.Arrays.binarySearch(map, hot) >= 0);
        assertTrue(java.util.Arrays.binarySearch(map, still) < 0);
        RawHotPixelScrub.scrubTemporalSpikes(f, 0, W, H, 5f);
        for (int n = 0; n < N; n++) {
            assertEquals(500, f.get(n).getShort(still * 2) & 0xFFFF);
            assertEquals(500, f.get(n).getShort((10 * W + 4 + 4 * n) * 2) & 0xFFFF);
        }
    }
}
