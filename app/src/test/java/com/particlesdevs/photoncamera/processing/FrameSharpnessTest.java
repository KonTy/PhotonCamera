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
}
