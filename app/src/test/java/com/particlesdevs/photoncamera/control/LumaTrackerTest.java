package com.particlesdevs.photoncamera.control;

import static org.junit.Assert.*;
import org.junit.Test;

public class LumaTrackerTest {
    static final int W = 160, H = 120, S = 16;

    /** Textured patch with a unique pattern per seed on a mildly noisy background. */
    static byte[] frame(int px, int py, int seed) {
        byte[] f = new byte[W * H];
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) f[y * W + x] = (byte) (60 + ((x * 7 + y * 13) % 9));
        if (px >= 0) for (int j = 0; j < S; j++) for (int i = 0; i < S; i++)
            f[(py + j) * W + px + i] = (byte) (((i * 31 + j * 17) * seed + i * j * seed) % 200 + 30);
        return f;
    }

    @Test public void followsMovingPatch() {
        LumaTracker t = new LumaTracker();
        assertTrue(t.start(frame(40, 40, 3), W, H, 48, 48, S));
        for (int k = 1; k <= 10; k++) {
            t.update(frame(40 + k * 5, 40 + k * 3, 3), W, H);
            float[] b = t.box();
            assertNotNull(b);
            assertEquals(40 + k * 5, b[0], 2);
            assertEquals(40 + k * 3, b[1], 2);
        }
    }

    @Test public void hidesOnExitAndReacquiresOnReentry() {
        LumaTracker t = new LumaTracker();
        t.start(frame(40, 40, 3), W, H, 48, 48, S);
        for (int k = 0; k < LumaTracker.LOST_AFTER; k++) t.update(frame(-1, 0, 3), W, H);
        assertEquals(LumaTracker.State.LOST, t.state());
        assertNull(t.box());
        t.update(frame(100, 70, 3), W, H);
        assertNotNull(t.box());
        assertEquals(100, t.box()[0], 2);
    }

    @Test public void decoyIsNotTaken() {
        LumaTracker t = new LumaTracker();
        t.start(frame(40, 40, 3), W, H, 48, 48, S);
        for (int k = 0; k < LumaTracker.LOST_AFTER; k++) t.update(frame(-1, 0, 3), W, H);
        t.update(frame(100, 70, 5), W, H);
        assertNull(t.box());
        assertEquals(LumaTracker.State.LOST, t.state());
    }
}
