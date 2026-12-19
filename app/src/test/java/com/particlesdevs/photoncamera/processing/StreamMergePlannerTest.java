package com.particlesdevs.photoncamera.processing;

import static org.junit.Assert.*;

import java.util.List;
import org.junit.Test;

public class StreamMergePlannerTest {
    private static StreamMergePlanner run(double[] scores, int window) {
        StreamMergePlanner p = new StreamMergePlanner(window, FrameSharpness.DROP_RATIO,
                FrameSharpness.MIN_KEEP, StreamMergePlanner.DEFAULT_FALLBACK_MARGIN);
        for (double s : scores) p.add(s, true, false);
        return p;
    }

    @Test public void referenceAndRejectionMatchBatch() {
        double[] s = {10, 12, 11, 30, 29, 28, 5, 27, 26, 28, 29, 30, 27, 29, 28};
        // sharpest is index 3 and 11 (30); window 5 sees index 3 first.
        StreamMergePlanner p = run(s, 5);
        assertTrue(p.finish());
        assertEquals(3, p.reference());
        List<StreamMergePlanner.Action> a = p.actions();
        assertEquals(StreamMergePlanner.Action.REJECT, a.get(0)); // 10 < 0.5 * 30 (batch best)
        assertEquals(StreamMergePlanner.Action.REJECT, a.get(6));
        assertEquals(StreamMergePlanner.Action.MERGE, a.get(5));
        boolean[] drop = FrameSharpness.blurredToDrop(s, new boolean[s.length], FrameSharpness.DROP_RATIO, FrameSharpness.MIN_KEEP);
        for (int i = 0; i < s.length; i++)
            assertEquals("frame " + i, drop[i], a.get(i) == StreamMergePlanner.Action.REJECT);
    }

    @Test public void laterSharperFrameFallsBackToBatch() {
        double[] s = {20, 21, 22, 20, 21, 40, 21};
        StreamMergePlanner p = run(s, 4);
        assertFalse(p.finish());
        assertTrue(p.fellBack());
        assertTrue(p.fallbackReason().contains("beats"));
    }

    @Test public void streamKeepsFrameBatchWouldDropFallsBack() {
        // early best is low, so the stream keeps 12; a late 40 makes the batch drop it.
        double[] s = {20, 22, 21, 23, 12, 40};
        StreamMergePlanner p = run(s, 3);
        assertFalse(p.finish());
    }

    @Test public void everyFrameGetsExactlyOneFinalAction() {
        double[] s = {15, 16, 15, 16, 15, 16, 15, 16};
        StreamMergePlanner p = run(s, 4);
        assertTrue(p.finish());
        List<StreamMergePlanner.Action> a = p.actions();
        assertEquals(s.length, a.size());
        int refs = 0;
        for (StreamMergePlanner.Action x : a) {
            assertNotEquals(StreamMergePlanner.Action.HOLD, x);
            if (x == StreamMergePlanner.Action.REFERENCE) refs++;
        }
        assertEquals(1, refs);
    }

    @Test public void shortBurstFlushesWithoutLosingFrames() {
        StreamMergePlanner p = run(new double[]{10, 9}, 5);
        assertTrue(p.finish());
        assertEquals(2, p.actions().size());
        assertNotEquals(StreamMergePlanner.Action.HOLD, p.actions().get(0));
        assertNotEquals(StreamMergePlanner.Action.HOLD, p.actions().get(1));
    }

    @Test public void flagDefaultsOffAndLogFormat() {
        assertFalse(StreamMergePlanner.flagEnabled(null));
        assertFalse(StreamMergePlanner.flagEnabled("0"));
        assertTrue(StreamMergePlanner.flagEnabled(" ON\n"));
        assertEquals("mergeMode=batch overlapMs=0", StreamMergePlanner.log(false, 0));
    }

    @Test public void shadowReportsMatchAndFallback() {
        double[] ok = {15, 16, 15, 16, 15, 16};
        boolean[] t = {true, true, true, true, true, true};
        boolean[] f = new boolean[6];
        assertTrue(StreamMergePlanner.shadow(ok, t, f, 3, 0.5, 3).contains("streamShadow=match"));
        double[] late = {20, 21, 20, 21, 20, 40};
        String r = StreamMergePlanner.shadow(late, t, f, 3, 0.5, 3);
        assertTrue(r, r.contains("streamShadow=fallback") && r.contains("fallbackReason"));
    }
}
