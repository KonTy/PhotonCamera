package com.particlesdevs.photoncamera.ui.camera.views.viewfinder;

import static org.junit.Assert.*;

import org.junit.Test;

public class PreviewBlackoutStateTest {
    @Test public void beginIsIdempotentUntilEnd() {
        PreviewBlackoutState s = new PreviewBlackoutState();
        assertTrue(s.begin());
        assertFalse(s.begin());
        assertTrue(s.end());
        assertFalse(s.end());
        assertTrue(s.begin());
    }

    @Test public void holdAndDeadlines() {
        assertEquals(PreviewBlackoutState.MIN_HOLD_MS, PreviewBlackoutState.holdRemaining(1000, 1000));
        assertEquals(0, PreviewBlackoutState.holdRemaining(1000, 1100));
        assertEquals(2500, PreviewBlackoutState.extendDeadline(2500, 1000, 450));
        assertEquals(1450, PreviewBlackoutState.extendDeadline(0, 1000, 450));
    }

    @Test public void slowCopyFallsBackToOpaqueCover() {
        assertFalse(PreviewBlackoutState.copyOverdue(1000, 1049, false));
        assertTrue(PreviewBlackoutState.copyOverdue(1000, 1050, false));
        assertFalse(PreviewBlackoutState.copyOverdue(1000, 2000, true));
    }
}
