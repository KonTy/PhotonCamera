package com.particlesdevs.photoncamera.ui.camera;

import static org.junit.Assert.*;

import org.junit.Test;

public class DebugFocusOverrideTest {
    @Test public void setsInfinityAndRestoresPriorOnce() {
        double[] focus = {-1.0};
        DebugFocusOverride o = new DebugFocusOverride();
        o.begin(() -> focus[0], v -> focus[0] = v);
        assertEquals(0.0, focus[0], 0);
        o.begin(() -> focus[0], v -> focus[0] = v);
        assertTrue(o.restore());
        assertEquals(-1.0, focus[0], 0);
        assertFalse(o.restore());
    }

    @Test public void nightskyIsGatedLikeTimelapse() {
        DebugLapseCommand.Mode n = DebugLapseCommand.Mode.NIGHTSKY;
        assertNull(DebugLapseCommand.startRejection(n, false, true));
        assertNotNull(DebugLapseCommand.startRejection(n, false, false));
        assertNotNull(DebugLapseCommand.startRejection(n, true, true));
        assertNull(DebugLapseCommand.pathMismatch(n, "timelapse"));
        assertNotNull(DebugLapseCommand.pathMismatch(n, "video"));
    }
}
