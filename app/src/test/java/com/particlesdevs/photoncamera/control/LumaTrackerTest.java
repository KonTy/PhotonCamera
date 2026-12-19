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

    /** Patch of side n at (px,py) sampled from the same pattern, so it grows like a zooming object. */
    static byte[] scaled(int px, int py, int n) {
        byte[] f = frame(-1, 0, 3);
        for (int j = 0; j < n; j++) for (int i = 0; i < n; i++) {
            int ti = i * S / n, tj = j * S / n;
            f[(py + j) * W + px + i] = (byte) (((ti * 31 + tj * 17) * 3 + ti * tj * 3) % 200 + 30);
        }
        return f;
    }

    @Test public void boxGrowsWhenSubjectApproaches() {
        LumaTracker t = new LumaTracker();
        t.start(frame(40, 40, 3), W, H, 48, 48, S);
        for (int k = 1; k <= 40; k++) { t.update(scaled(40, 40, 16 + k / 5), W, H); }
        assertNotNull(t.box());
        assertTrue(t.box()[2] - t.box()[0] > S);
    }

    @Test public void followsFastObjectOverClutterForSixtyFrames() {
        final int w = 400, h = 240, n = 24;
        java.util.Random rnd = new java.util.Random(7);
        byte[] clutter = new byte[w * h];
        for (int i = 0; i < clutter.length; i++) clutter[i] = (byte) (70 + rnd.nextInt(60));
        byte[] obj = new byte[n * n];
        for (int i = 0; i < obj.length; i++) obj[i] = (byte) (rnd.nextInt(256));
        LumaTracker t = new LumaTracker();
        int x = 40, y = 100, dx = 20;
        byte[] f = clutter.clone();
        paste(f, w, obj, n, x, y);
        assertTrue(t.start(f, w, h, x + n / 2, y + n / 2, n));
        int good = 0;
        for (int k = 1; k <= 60; k++) {
            if (x + dx < 0 || x + dx + n > w) dx = -dx;
            x += dx;
            f = clutter.clone();
            paste(f, w, obj, n, x, y);
            t.update(f, w, h);
            float[] b = t.box();
            if (b != null && iou(b, x, y, n) > 0.5f) good++;
        }
        assertEquals(60, good);
    }

    private static void paste(byte[] f, int w, byte[] o, int n, int px, int py) {
        for (int j = 0; j < n; j++) System.arraycopy(o, j * n, f, (py + j) * w + px, n);
    }

    private static float iou(float[] b, int x, int y, int n) {
        float iw = Math.max(0, Math.min(b[2], x + n) - Math.max(b[0], x)), ih = Math.max(0, Math.min(b[3], y + n) - Math.max(b[1], y));
        float inter = iw * ih, uni = (b[2] - b[0]) * (b[3] - b[1]) + n * n - inter;
        return inter / uni;
    }

    @org.junit.Test
    public void doesNotDriftOntoFlatDarkRegion() {
        int w = 200, h = 120;
        byte[] f = new byte[w * h];
        java.util.Random r = new java.util.Random(1);
        for (int i = 0; i < f.length; i++) f[i] = (byte) (r.nextInt(200) + 20);
        LumaTracker t = new LumaTracker();
        org.junit.Assert.assertTrue(t.start(f, w, h, 100, 60, 24));
        byte[] dark = new byte[w * h];
        for (int i = 0; i < dark.length; i++) dark[i] = (byte) (8 + r.nextInt(2));
        for (int i = 0; i < 12; i++) t.update(dark, w, h);
        org.junit.Assert.assertEquals(LumaTracker.State.LOST, t.state());
    }

    /** Digest of every box and score over a zoom, move and loss sequence; unchanged by buffer reuse. */
    @Test public void traceDigestIsStable() {
        LumaTracker t = new LumaTracker();
        t.start(scaled(40, 40, 16), W, H, 48, 48, S);
        long h = 17;
        for (int k = 1; k <= 24; k++) {
            int n = k < 12 ? 16 + k : k < 18 ? 28 - (k - 12) * 2 : 16;
            t.update(k > 20 ? frame(-1, 0, 3) : scaled(40 + k, 40 + k / 2, n), W, H);
            float[] b = t.box();
            h = h * 31 + t.state().ordinal();
            h = h * 31 + Double.doubleToLongBits(t.score());
            if (b != null) for (float v : b) h = h * 31 + Float.floatToIntBits(v);
        }
        assertEquals(EXPECTED, h);
    }
    static final long EXPECTED = -7318799406006280464L;
}
