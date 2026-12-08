package com.particlesdevs.photoncamera.processing.encoder;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class StillHeic10BitTest {
    @Test
    public void lumaAndChromaScaleTo10Bit() {
        assertEquals(0, StillHeicEncoder.p010Y(0, 0, 0));
        assertEquals(1023, StillHeicEncoder.p010Y(255, 255, 255));
        int[] grey = StillHeicEncoder.p010UV(128, 128, 128);
        assertEquals(514, grey[0], 1);
        assertEquals(514, grey[1], 1);
        assertEquals(1023, StillHeicEncoder.p010UV(255, 0, 0)[1], 1);
    }

    @Test
    public void injectExifWritesRequestedPixiDepth() {
        byte[] p = UltraHdrHeicContainer.buildPixiBody(10, 10, 10);
        assertEquals(10, p[1]);
    }
}
