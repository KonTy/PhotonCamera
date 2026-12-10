package com.particlesdevs.photoncamera.capture;

import static org.junit.Assert.*;

import org.junit.Test;

public class LapseDiskBudgetTest {
    @Test public void estimateScalesWithFramesAndClip() {
        long frame = LapseDiskBudget.estimateFrameBytes(7680, 4320);
        assertEquals(7680L * 4320, frame);
        long run = LapseDiskBudget.estimateRunBytes(frame, 300, 100_000_000L, 30);
        assertEquals(frame * 300 + 12_500_000L * 10, run);
        assertEquals(1L << 20, LapseDiskBudget.estimateFrameBytes(10, 10));
    }

    @Test public void warnsOnlyWhenRunPlusFloorExceedsFree() {
        long run = 4L << 30;
        assertFalse(LapseDiskBudget.shouldWarn(run + LapseDiskBudget.FLOOR_BYTES, run));
        assertTrue(LapseDiskBudget.shouldWarn(run + LapseDiskBudget.FLOOR_BYTES - 1, run));
    }

    @Test public void stopsAtFloorButUnknownSpaceNeverStops() {
        long frame = 33L << 20;
        assertFalse(LapseDiskBudget.mustStop(LapseDiskBudget.FLOOR_BYTES + frame, frame));
        assertTrue(LapseDiskBudget.mustStop(LapseDiskBudget.FLOOR_BYTES + frame - 1, frame));
        assertFalse(LapseDiskBudget.mustStop(-1, frame));
    }

    @Test(expected = IllegalArgumentException.class) public void rejectsBadInput() {
        LapseDiskBudget.estimateRunBytes(0, 10, 1, 30);
    }
}
