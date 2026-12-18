package com.particlesdevs.photoncamera.processing;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.particlesdevs.photoncamera.processing.parameters.EvBracket;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.nio.ShortBuffer;

public class HdrRawMergeTest {
    private static final int BLACK = 64, WHITE = 1023;
    private static final double[] LADDER3 = {1, 0.25, 4};

    private static ShortBuffer frame(int... values) {
        ShortBuffer b = ShortBuffer.allocate(values.length);
        for (int i = 0; i < values.length; i++) b.put(i, (short) values[i]);
        return b;
    }

    private static double merged(HdrRawMerge.Plan plan, ShortBuffer ref, int i) {
        return plan.decode(ref.get(i) & 0xffff);
    }

    @Test public void hatRejectsClippedAndNearBlack() {
        assertEquals(0, HdrRawMerge.hat(0f), 0);
        assertEquals(0, HdrRawMerge.hat(0.001f), 0);
        assertEquals(1, HdrRawMerge.hat(0.5f), 0);
        assertEquals(0, HdrRawMerge.hat(0.9f), 0);
        assertEquals(0, HdrRawMerge.hat(1f), 0);
        assertTrue(HdrRawMerge.hat(0.85f) > 0 && HdrRawMerge.hat(0.85f) < 1);
        assertTrue(HdrRawMerge.hat(0.01f) > 0 && HdrRawMerge.hat(0.01f) < 1);
        assertEquals(0, HdrRawMerge.weight(WHITE, BLACK, WHITE, 1));
        assertTrue(HdrRawMerge.weight(500, BLACK, WHITE, 4) > HdrRawMerge.weight(500, BLACK, WHITE, 1));
        assertTrue(HdrRawMerge.weight(500, BLACK, WHITE, 0.25) >= 1);
    }

    @Test public void outputScalingFitsDarkestFrameWhite() {
        HdrRawMerge.Plan plan = new HdrRawMerge.Plan(BLACK, WHITE, LADDER3);
        assertEquals((WHITE - BLACK) * 4.0, plan.range, 1e-9);
        assertEquals(65535, plan.outWhite);
        assertEquals(65535, plan.encode(plan.range));
        assertEquals(65535, plan.encode(plan.range * 2));
        assertEquals(plan.outBlack, plan.encode(0));
        assertEquals(Math.round(BLACK * plan.scale), plan.outBlack);
        assertEquals(300, plan.decode(plan.encode(300)), 0.5 / plan.scale + 1e-9);
    }

    @Test public void exposureNormalisationAveragesConsistentFrames() {
        HdrRawMerge.Plan plan = new HdrRawMerge.Plan(BLACK, WHITE, LADDER3);
        ShortBuffer ref = frame(BLACK + 400);
        ByteBuffer w = ByteBuffer.allocate(1);
        HdrRawMerge.initReference(plan, ref, w, 1);
        assertEquals(400, merged(plan, ref, 0), 0.1);
        HdrRawMerge.merge(plan, ref, w, frame(BLACK + 100), BLACK, WHITE, 0.25, 1);
        assertEquals(400, merged(plan, ref, 0), 0.1);
        // +2 EV frame clips at 1600 > 0.9 range: ignored.
        HdrRawMerge.merge(plan, ref, w, frame(WHITE), BLACK, WHITE, 4, 1);
        assertEquals(400, merged(plan, ref, 0), 0.1);
    }

    @Test public void brightFrameDominatesShadows() {
        HdrRawMerge.Plan plan = new HdrRawMerge.Plan(BLACK, WHITE, LADDER3);
        ShortBuffer ref = frame(BLACK + 20);
        ByteBuffer w = ByteBuffer.allocate(1);
        HdrRawMerge.initReference(plan, ref, w, 1);
        HdrRawMerge.merge(plan, ref, w, frame(BLACK + 88), BLACK, WHITE, 4, 1);
        double v = merged(plan, ref, 0);
        assertTrue(v > 20 && v < 22);
    }

    @Test public void clippedHighlightRecoveredFromDarkerFrame() {
        HdrRawMerge.Plan plan = new HdrRawMerge.Plan(BLACK, WHITE, LADDER3);
        ShortBuffer ref = frame(WHITE);
        ByteBuffer w = ByteBuffer.allocate(1);
        HdrRawMerge.initReference(plan, ref, w, 1);
        assertTrue((w.get(0) & 0x80) != 0);
        HdrRawMerge.merge(plan, ref, w, frame(BLACK + 600), BLACK, WHITE, 0.25, 1);
        assertEquals(2400, merged(plan, ref, 0), 0.2);
        HdrRawMerge.merge(plan, ref, w, frame(WHITE), BLACK, WHITE, 4, 1);
        assertEquals(2400, merged(plan, ref, 0), 0.2);
    }

    @Test public void clippedEverywhereKeepsLargestBound() {
        HdrRawMerge.Plan plan = new HdrRawMerge.Plan(BLACK, WHITE, LADDER3);
        ShortBuffer ref = frame(WHITE);
        ByteBuffer w = ByteBuffer.allocate(1);
        HdrRawMerge.initReference(plan, ref, w, 1);
        HdrRawMerge.merge(plan, ref, w, frame(WHITE), BLACK, WHITE, 0.25, 1);
        assertEquals(65535, ref.get(0) & 0xffff);
    }

    @Test public void ghostIsRejected() {
        assertTrue(HdrRawMerge.ghost(400, 100, 4));
        assertFalse(HdrRawMerge.ghost(400, 402, 4));
        assertFalse(HdrRawMerge.ghost(400, 420, 0.25));
        HdrRawMerge.Plan plan = new HdrRawMerge.Plan(BLACK, WHITE, LADDER3);
        ShortBuffer ref = frame(BLACK + 100);
        ByteBuffer w = ByteBuffer.allocate(1);
        HdrRawMerge.initReference(plan, ref, w, 1);
        // Something moved in the +2 EV frame: reads 50 instead of 100 after normalisation.
        HdrRawMerge.merge(plan, ref, w, frame(BLACK + 200), BLACK, WHITE, 4, 1);
        assertEquals(100, merged(plan, ref, 0), 3);
    }

    @Test public void ladderAppliedForThreeToFiveFrames() {
        assertEquals(3, EvBracket.hiResFrames(0));
        assertEquals(3, EvBracket.hiResFrames(1));
        assertEquals(4, EvBracket.hiResFrames(4));
        assertEquals(5, EvBracket.hiResFrames(12));
        long range = 1_000_000_000L;
        long[][] three = EvBracket.plan(3, 10_000_000L, 100, 1000, range, 50, 3200);
        assertArrayEquals(new long[]{10_000_000L, 100}, three[0]);
        assertArrayEquals(new long[]{2_500_000L, 100}, three[1]);
        assertArrayEquals(new long[]{40_000_000L, 100}, three[2]);
        long[][] five = EvBracket.plan(5, 10_000_000L, 100, 1000, 20_000_000L, 50, 3200);
        assertEquals(5, five.length);
        assertArrayEquals(new long[]{5_000_000L, 100}, five[1]);
        assertArrayEquals(new long[]{20_000_000L, 100}, five[2]);
        assertArrayEquals(new long[]{20_000_000L, 200}, five[4]);
        long[][] four = EvBracket.plan(4, 10_000_000L, 100, 1000, range, 50, 3200);
        assertArrayEquals(new long[]{5_000_000L, 100}, four[1]);
        assertArrayEquals(new long[]{2_500_000L, 100}, four[3]);
    }
}
