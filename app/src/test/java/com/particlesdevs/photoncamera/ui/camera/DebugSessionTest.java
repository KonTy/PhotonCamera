package com.particlesdevs.photoncamera.ui.camera;

import static org.junit.Assert.*;

import org.junit.Test;

public class DebugSessionTest {
    @Test
    public void failedStartReleasesFocusAndPrefsWithoutLaterStop() {
        DebugSession session = new DebugSession();
        double[] focus = {0.5};
        int[] period = {20};
        session.focus.begin(() -> focus[0], v -> focus[0] = v);
        session.overrides.remember("tlPeriod", () -> period[0], v -> period[0] = v);
        period[0] = 8;
        assertEquals(0.0, focus[0], 0);
        assertEquals(1, session.release());
        assertEquals(0.5, focus[0], 0);
        assertEquals(20, period[0]);
        assertEquals(0, session.release());
    }
}
