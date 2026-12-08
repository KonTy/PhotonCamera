package com.particlesdevs.photoncamera.ui.camera.views.viewfinder;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PreviewBlurStateTest {
    @Test public void noBlurBeforeFirstFrame() {
        assertEquals(-1, new PreviewBlurState().begin());
    }

    @Test public void snapshotThenFrameFadesOut() {
        PreviewBlurState s = new PreviewBlurState();
        s.frameObserved();
        int gen = s.begin();
        assertTrue(gen >= 0);
        assertEquals(-1, s.begin());
        assertTrue(s.snapshotReady(gen));
        assertTrue(s.end());
        assertFalse(s.isActive());
    }

    @Test public void frameBeforeSnapshotDropsStaleSnapshot() {
        PreviewBlurState s = new PreviewBlurState();
        s.frameObserved();
        int gen = s.begin();
        assertFalse(s.end());
        assertFalse(s.snapshotReady(gen));
        assertTrue(s.begin() > gen);
    }

    @Test public void resetRequiresNewFrame() {
        PreviewBlurState s = new PreviewBlurState();
        s.frameObserved();
        s.begin();
        s.reset();
        assertFalse(s.isActive());
        assertEquals(-1, s.begin());
    }

    @Test public void staleFrameIsHeldUntilMinimumBlurTime() {
        assertEquals(PreviewBlurState.MIN_HOLD_MS, PreviewBlurState.holdRemaining(1000, 1000));
        assertEquals(120, PreviewBlurState.holdRemaining(1000, 1100));
        assertEquals(0, PreviewBlurState.holdRemaining(1000, 1500));
    }

    @Test public void laterDeadlineAlwaysWins() {
        assertEquals(2500, PreviewBlurState.extendDeadline(2500, 1000, 450));
        assertEquals(1450, PreviewBlurState.extendDeadline(0, 1000, 450));
        assertEquals(2500, PreviewBlurState.extendDeadline(1450, 1000, 1500));
    }
}
