package com.particlesdevs.photoncamera.processing.encoder;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class StillHeic10BitTest {
    @Test
    public void lumaAndChromaScaleTo10Bit() {
        assertEquals(0, StillHeicEncoder.p010Y(0, 0, 0));
        assertEquals(1023, StillHeicEncoder.p010Y(1023, 1023, 1023));
        int[] grey = StillHeicEncoder.p010UV(512, 512, 512);
        assertEquals(512, grey[0], 1);
        assertEquals(512, grey[1], 1);
        assertEquals(1023, StillHeicEncoder.p010UV(1023, 0, 0)[1], 1);
    }

    @Test
    public void injectExifWritesRequestedPixiDepth() {
        byte[] p = UltraHdrHeicContainer.buildPixiBody(10, 10, 10);
        assertEquals(10, p[1]);
    }

    @Test
    public void tenBitLumaMatches8BitWithinOneLsb() {
        for (int v = 0; v < 256; v++) {
            int y8 = (int) Math.round(0.2126 * v + 0.7152 * v + 0.0722 * v);
            int y10 = StillHeicEncoder.p010Y(v * 1023 / 255, v * 1023 / 255, v * 1023 / 255);
            org.junit.Assert.assertTrue(Math.abs((y10 >> 2) - y8) <= 1);
        }
    }
}
