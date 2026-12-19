package com.particlesdevs.photoncamera.processing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.nio.ByteBuffer;
import java.util.Random;
import org.junit.Test;

public class FrameSharpnessPackedTest {
    static final int W = 256, H = 256, BITS = 10;

    static ByteBuffer pack(int[] v) {
        ByteBuffer b = ByteBuffer.allocate((W * H * BITS + 7) / 8 + 4);
        for (int i = 0; i < v.length; i++) {
            long bit = (long) i * BITS;
            int bi = (int) (bit >> 3), sh = (int) (bit & 7);
            int cur = 0;
            for (int k = 0; k < 3; k++) cur |= (b.get(bi + k) & 0xFF) << (8 * k);
            cur |= v[i] << sh;
            for (int k = 0; k < 3; k++) b.put(bi + k, (byte) (cur >> (8 * k)));
        }
        return b;
    }

    static int[] frame(int blur, long seed) {
        Random r = new Random(seed);
        int[] v = new int[W * H];
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            int s = ((x / 6 + y / 6) & 1) == 0 ? 300 : 500;
            v[y * W + x] = s;
        }
        for (int p = 0; p < blur; p++) {
            int[] o = v.clone();
            for (int y = 1; y < H - 1; y++) for (int x = 1; x < W - 1; x++)
                v[y * W + x] = (o[y * W + x - 1] + o[y * W + x] + o[y * W + x + 1]) / 3;
        }
        for (int i = 0; i < v.length; i++) v[i] = Math.max(0, Math.min(1023, v[i] + (int) (r.nextGaussian() * 15)));
        return v;
    }

    @Test
    public void packedScoreRanksBlurredFrameLowerAndDropsIt() {
        double sharp = FrameSharpness.gradientEnergyPacked(pack(frame(0, 1)), BITS, W, H);
        double blurred = FrameSharpness.gradientEnergyPacked(pack(frame(25, 2)), BITS, W, H);
        assertTrue(sharp + " vs " + blurred, blurred < sharp * FrameSharpness.NIGHT_DROP_RATIO);
        double[] scores = {sharp, sharp * 0.98, blurred, sharp * 0.95, sharp};
        boolean[] drop = FrameSharpness.blurredToDrop(scores, new boolean[5], FrameSharpness.NIGHT_DROP_RATIO, 3);
        assertTrue(drop[2]);
        assertEquals(1, java.util.stream.IntStream.range(0, 5).filter(i -> drop[i]).count());
    }
}
