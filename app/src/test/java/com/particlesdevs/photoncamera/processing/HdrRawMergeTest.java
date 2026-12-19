package com.particlesdevs.photoncamera.processing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.ByteBuffer;
import java.nio.ShortBuffer;
import java.util.Random;

import org.junit.Test;

public class HdrRawMergeTest {
    private static final int BLACK = 64, WHITE = 1023, W = 64, H = 48;
    private static final double[] PLAN = {1, 0.25, 4};

    @Test public void hatIsSmoothAndZeroAtEnds() {
        assertEquals(0, HdrRawMerge.hat(0f), 0);
        assertEquals(0, HdrRawMerge.hat(0.95f), 0);
        assertEquals(1, HdrRawMerge.hat(0.4f), 0);
        assertTrue(HdrRawMerge.hat(0.8f) > 0 && HdrRawMerge.hat(0.8f) < 1);
        assertTrue(HdrRawMerge.hat(0.01f) > 0 && HdrRawMerge.hat(0.01f) < 1);
    }

    @Test public void weightsFollowExposureAndFitSevenBits() {
        HdrRawMerge.Plan plan = new HdrRawMerge.Plan(BLACK, WHITE, PLAN);
        int total = plan.weight(1, 1) + plan.weight(1, 0.25) + plan.weight(1, 4);
        assertTrue(total <= 127);
        assertTrue(plan.weight(1, 4) > plan.weight(1, 1));
        assertTrue(plan.weight(1, 1) > plan.weight(1, 0.25));
        assertTrue(plan.weight(0.001f, 0.25) >= 1);
    }

    /** Scene level in DN above black at the metered exposure, with a bright patch at the right. */
    private static double scene(int x, int y) {
        return x >= 40 && y >= 20 && y < 30 ? 2000 : 80 + (x & 1) * 30 + (y & 1) * 15;
    }

    private static ShortBuffer frame(double mult, Random r) {
        ShortBuffer b = ShortBuffer.allocate(W * H);
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            double signal = scene(x, y) * mult;
            double noisy = signal + r.nextGaussian() * Math.sqrt(4 * signal + 25);
            b.put(y * W + x, (short) Math.max(0, Math.min(WHITE, Math.round(BLACK + noisy))));
        }
        return b;
    }

    private static double[] merge(ShortBuffer[] frames) {
        HdrRawMerge.Plan plan = new HdrRawMerge.Plan(BLACK, WHITE, PLAN);
        ShortBuffer ref = ShortBuffer.allocate(W * H);
        ref.put(frames[0].duplicate());
        ByteBuffer weights = ByteBuffer.allocate(W * H);
        HdrRawMerge.initReference(plan, ref, weights, W, H);
        for (int f = 1; f < frames.length; f++) {
            HdrRawMerge.merge(plan, ref, weights, frames[f], BLACK, WHITE, PLAN[f], W, H);
        }
        double[] out = new double[W * H];
        for (int i = 0; i < out.length; i++) out[i] = plan.decode(ref.get(i) & 0xffff);
        return out;
    }

    private static double relativeNoise(double[] v, int x0, int x1) {
        // Same-colour sites only (even, even), flat area left of the patch.
        double sum = 0, sq = 0;
        int n = 0;
        for (int y = 0; y < 20; y += 2) for (int x = x0; x < x1; x += 2) {
            double d = v[y * W + x] - scene(x, y);
            sum += v[y * W + x];
            sq += d * d;
            n++;
        }
        return Math.sqrt(sq / n) / (sum / n);
    }

    @Test public void mergedNoiseIsBelowTheMeteredFrame() {
        Random r = new Random(7);
        ShortBuffer[] frames = {frame(1, r), frame(0.25, r), frame(4, r)};
        double[] metered = new double[W * H];
        for (int i = 0; i < metered.length; i++) metered[i] = (frames[0].get(i) & 0xffff) - BLACK;
        double[] merged = merge(frames);
        double before = relativeNoise(metered, 0, 40);
        double after = relativeNoise(merged, 0, 40);
        assertTrue("merged " + after + " vs metered " + before, after < before * 0.75);
    }

    @Test public void clippedPatchComesFromTheDarkFrameWithConsistentQuads() {
        Random r = new Random(3);
        double[] merged = merge(new ShortBuffer[]{frame(1, r), frame(0.25, r), frame(4, r)});
        for (int y = 20; y < 30; y++) for (int x = 40; x < W; x++) {
            assertEquals("at " + x + "," + y, 2000, merged[y * W + x], 2000 * 0.4);
        }
    }

    @Test public void noStripAtTheRightEdge() {
        Random r = new Random(11);
        double[] merged = merge(new ShortBuffer[]{frame(1, r), frame(0.25, r), frame(4, r)});
        double edge = 0, inner = 0;
        for (int y = 0; y < 20; y++) {
            for (int x = 36; x < 40; x++) inner += merged[y * W + x];
            for (int x = 32; x < 36; x++) edge += merged[y * W + x];
        }
        assertEquals(inner, edge, inner * 0.05);
        double[] last = merge(new ShortBuffer[]{frame(1, new Random(1)), frame(0.25, new Random(2)),
                frame(4, new Random(4))});
        double right = 0, left = 0;
        for (int y = 30; y < H; y++) {
            right += last[y * W + W - 1] + last[y * W + W - 2];
            left += last[y * W + W - 3] + last[y * W + W - 4];
        }
        assertEquals(left, right, left * 0.1);
    }

    @Test public void clippedEverywhereDevelopsAsFullScaleQuad() {
        HdrRawMerge.Plan plan = new HdrRawMerge.Plan(BLACK, WHITE, PLAN);
        ShortBuffer[] frames = new ShortBuffer[3];
        for (int f = 0; f < 3; f++) {
            frames[f] = ShortBuffer.allocate(4);
            for (int i = 0; i < 4; i++) frames[f].put(i, (short) (i == 1 ? 600 : WHITE));
        }
        ShortBuffer ref = ShortBuffer.allocate(4);
        ref.put(frames[0].duplicate());
        ByteBuffer weights = ByteBuffer.allocate(4);
        HdrRawMerge.initReference(plan, ref, weights, 2, 2);
        HdrRawMerge.merge(plan, ref, weights, frames[1], BLACK, WHITE, 0.25, 2, 2);
        HdrRawMerge.merge(plan, ref, weights, frames[2], BLACK, WHITE, 4, 2, 2);
        for (int i = 0; i < 4; i++) assertEquals(plan.encode(plan.range), ref.get(i) & 0xffff);
    }

    @Test public void ghostTestOnlyWithNoiseModel() {
        HdrRawMerge.Plan plan = new HdrRawMerge.Plan(BLACK, WHITE, PLAN);
        assertFalse(HdrRawMerge.ghost(plan, 100, 500, 1));
        plan.withNoise(4, 25);
        assertTrue(HdrRawMerge.ghost(plan, 100, 500, 1));
        assertFalse(HdrRawMerge.ghost(plan, 100, 110, 1));
    }

    @Test public void encodingRoundTripsAndKeepsBlack() {
        HdrRawMerge.Plan plan = new HdrRawMerge.Plan(BLACK, WHITE, PLAN);
        assertEquals(Math.round(BLACK * plan.scale), plan.outBlack);
        assertEquals(123.0, plan.decode(plan.encode(123.0)), 1 / plan.scale);
        assertEquals(65535, plan.encode(plan.range));
    }

    @Test public void edgeMeansSeesAStrip() {
        ShortBuffer s = ShortBuffer.allocate(W * H);
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) s.put(y * W + x, (short) (x >= W - 8 ? 600 : 100));
        double[] m = HdrRawMerge.edgeMeans(s, W, H, 8);
        assertEquals(600, m[0], 0);
        assertEquals(100, m[1], 0);
    }

    @Test public void noiseProfileBecomesDnModel() {
        double[] m = HdrRawMerge.noiseModelDn(new double[]{0.004, 0.00001, 0.006, 0.00003}, 64, 1064);
        assertEquals(0.005 * 1000, m[0], 1e-9);
        assertEquals(0.00002 * 1000 * 1000, m[1], 1e-9);
        assertEquals(null, HdrRawMerge.noiseModelDn(null, 64, 1023));
    }
}
