package com.particlesdevs.photoncamera.control;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TouchFocusHoldTest {
    @Test
    public void releasesAfterHold() {
        TouchFocusHold h = new TouchFocusHold();
        h.arm(0);
        assertFalse(h.onFrame(1000, 10_000_000L, 100));
        assertTrue(h.onFrame(TouchFocusHold.HOLD_MS, 10_000_000L, 100));
        assertFalse(h.isArmed());
    }

    @Test
    public void releasesOnSustainedSceneChange() {
        TouchFocusHold h = new TouchFocusHold();
        h.arm(0);
        h.onFrame(1000, 10_000_000L, 100);
        boolean released = false;
        for (int i = 0; i < TouchFocusHold.SCENE_CHANGE_FRAMES; i++)
            released = h.onFrame(2000 + i * 33, 40_000_000L, 400);
        assertTrue(released);
    }

    @Test
    public void ignoresSingleFrameSpikeAndSettlingDrift() {
        TouchFocusHold h = new TouchFocusHold();
        h.arm(0);
        assertFalse(h.onFrame(100, 1_000_000L, 100));
        assertFalse(h.onFrame(500, 40_000_000L, 800));
        assertFalse(h.onFrame(2000, 40_000_000L, 800));
        assertFalse(h.onFrame(2033, 1_000_000L, 100));
        assertFalse(h.onFrame(2066, 40_000_000L, 800));
        assertTrue(h.isArmed());
    }

    @Test
    public void disarmedNeverReleases() {
        TouchFocusHold h = new TouchFocusHold();
        assertFalse(h.onFrame(99999, 1L, 1));
    }

    @Test
    public void subjectLeavingFrameReleasesToContinuousAf() {
        TouchFocusHold h = new TouchFocusHold();
        h.arm(0);
        boolean released = false;
        for (int i = 0; i < TouchFocusHold.UNFOCUSED_FRAMES; i++)
            released = h.onFrame(1000 + i * 33, 10_000_000L, 100, TouchFocusHold.AF_NOT_FOCUSED_LOCKED);
        assertTrue(released);
        assertTrue(h.wasLost());
        assertFalse(h.isArmed());
    }

    @Test
    public void focusedFramesNeverCountAsLoss() {
        TouchFocusHold h = new TouchFocusHold();
        h.arm(0);
        for (int i = 0; i < 100; i++)
            assertFalse(h.onFrame(1000 + i * 33, 10_000_000L, 100, 4));
        assertFalse(h.wasLost());
    }
}
