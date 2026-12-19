package com.particlesdevs.photoncamera.processing.hyperlapse;

import java.nio.ByteBuffer;

import org.junit.Test;

import static org.junit.Assert.*;

public class YuvFrameConverterTest {
    private static int[] convert(int rotation, int w, int h, int outW, int outH) {
        byte[] y = new byte[w * h];
        for (int i = 0; i < y.length; i++) y[i] = (byte) (i % w < w / 2 ? 235 : 16); // left white, right black
        byte[] c = new byte[(w / 2) * (h / 2)];
        java.util.Arrays.fill(c, (byte) 128);
        return YuvFrameConverter.toArgb(ByteBuffer.wrap(y), w, 1, ByteBuffer.wrap(c), ByteBuffer.wrap(c),
                w / 2, 1, w, h, rotation, YuvFrameConverter.STANDARD_BT709, false, outW, outH);
    }

    @Test public void limitedRangeWhiteAndBlackMapToFullRange() {
        int[] px = convert(0, 8, 4, 8, 4);
        assertEquals(0xffffffff, px[0]);
        assertEquals(0xff000000, px[7]);
    }

    @Test public void rotation90MovesTheLeftHalfToTheTop() {
        int[] px = convert(90, 8, 4, 4, 8);
        assertEquals(0xffffffff, px[0]);          // top row white
        assertEquals(0xff000000, px[7 * 4]);      // bottom row black
    }

    @Test public void downscaleAveragesInsteadOfAliasing() {
        int[] px = convert(0, 8, 4, 1, 1);
        int g = (px[0] >> 8) & 0xff;
        assertTrue(g > 100 && g < 156);
    }
}
