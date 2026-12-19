package com.particlesdevs.photoncamera.processing;

import static org.junit.Assert.*;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.Test;

public class FrameSharpnessTest {
    private static ByteBuffer frame(int w, int h, boolean sharp) {
        ByteBuffer b = ByteBuffer.allocateDirect(w * h * 2).order(ByteOrder.nativeOrder());
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++)
                b.putShort((short) (sharp ? ((x / 2 + y / 2) % 2) * 1000 : 500));
        b.rewind();
        return b;
    }

    @Test public void sharpFrameScoresHigher() {
        assertTrue(FrameSharpness.gradientEnergy(frame(64, 64, true), 64, 64)
                > FrameSharpness.gradientEnergy(frame(64, 64, false), 64, 64));
    }

    @Test public void sharpestPicksMaxEligible() {
        assertEquals(2, FrameSharpness.sharpest(new double[]{1, 9, 5}, new boolean[]{true, false, true}));
        assertEquals(-1, FrameSharpness.sharpest(new double[]{1}, new boolean[]{false}));
    }

    @Test public void dropsBlurredButKeepsMinimum() {
        double[] s = {100, 10, 20, 90, 5};
        boolean[] none = new boolean[5];
        boolean[] d = FrameSharpness.blurredToDrop(s, none, 0.5, 3);
        assertFalse(d[0]); assertFalse(d[3]);
        assertTrue(d[4]); assertTrue(d[1]);
        assertFalse(d[2]);
        boolean[] d2 = FrameSharpness.blurredToDrop(new double[]{100, 1, 1}, none, 0.5, 3);
        for (boolean x : d2) assertFalse(x);
    }

    @Test public void nearEqualExposuresStayEligibleSoReferenceIsTrueArgmax() {
        float[] mpy = {1.02f, 1.0f, 1.0f, 1.0f, 1.01f, 1.0f, 1.0f, 1.0f};
        double[] sc = {10, 20, 39.17, 5, 6, 7, 42.66, 8};
        boolean[] el = new boolean[8];
        for (int i = 0; i < 8; i++) el[i] = FrameSharpness.exposureComparable(mpy[i], 1.0f);
        assertEquals(FrameSharpness.argmax(sc), FrameSharpness.sharpest(sc, el));
        assertEquals(6, FrameSharpness.argmax(sc));
        assertFalse(FrameSharpness.exposureComparable(2.0f, 1.0f));
    }

    @Test
    public void nightGateKeepsSixtyPercentAndIgnoresNoisyOutlier() {
        double[] s = new double[24];
        java.util.Arrays.fill(s, 14);
        s[1] = 27.7;
        boolean[] d = FrameSharpness.nightBlurredToDrop(s, new boolean[24], FrameSharpness.NIGHT_DROP_RATIO);
        int dropped = 0;
        for (boolean b : d) if (b) dropped++;
        assertEquals(0, dropped);
        double[] t = new double[20];
        for (int i = 0; i < 20; i++) t[i] = 1 + i;
        boolean[] d2 = FrameSharpness.nightBlurredToDrop(t, new boolean[20], FrameSharpness.NIGHT_DROP_RATIO);
        int kept = 0;
        for (boolean b : d2) if (!b) kept++;
        assertTrue(kept >= 12);
    }

    @Test
    public void steadyDropsOnlyFarBelowMedianAndKeepsFloor() {
        double[] sc = {8.7, 40.8, 30, 25, 22, 20, 18, 15, 12, 10.5, 9, 9.5};
        boolean[] prot = new boolean[sc.length];
        boolean[] d = FrameSharpness.steadyToDrop(sc, prot, FrameSharpness.STEADY_DROP_RATIO, 10);
        int dropped = 0;
        for (boolean b : d) if (b) dropped++;
        assertEquals(0, dropped);
        double[] bad = {1, 1, 20, 20, 20, 20, 20, 20, 20, 20, 20, 20};
        d = FrameSharpness.steadyToDrop(bad, new boolean[12], FrameSharpness.STEADY_DROP_RATIO, 10);
        dropped = 0;
        for (boolean b : d) if (b) dropped++;
        assertEquals(2, dropped);
        double[] worse = {1, 1, 1, 1, 20, 20, 20, 20, 20, 20, 20, 20};
        d = FrameSharpness.steadyToDrop(worse, new boolean[12], FrameSharpness.STEADY_DROP_RATIO, 10);
        dropped = 0;
        for (boolean b : d) if (b) dropped++;
        assertEquals(2, dropped);
        assertEquals(10, com.particlesdevs.photoncamera.processing.parameters.NightHandheldPolicy.steadyKeepFloor(12));
    }

    @Test
    public void parallelScoresKeepFrameOrder() {
        double[] r = FrameSharpness.scoreParallel(16, i -> i * 1.5);
        assertEquals(16, r.length);
        for (int i = 0; i < r.length; i++) assertEquals(i * 1.5, r[i], 0);
    }
}
