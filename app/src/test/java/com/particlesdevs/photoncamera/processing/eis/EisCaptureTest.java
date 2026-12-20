package com.particlesdevs.photoncamera.processing.eis;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class EisCaptureTest {
    @Test
    public void calibrationScalesToCentredStream() {
        double[] k = EisCapture.intrinsics(4080, 3064, 3840, 2160,
                new float[]{2760.71f, 2760.71f, 2040f, 1532f, 0f}, 0, 0);
        double scale = 3840.0 / 4080;
        assertEquals(2760.71 * scale, k[0], 1e-3);
        assertEquals(1920.0, k[2], 1e-6);
        assertEquals(1080.0, k[3], 1e-6);
    }

    @Test
    public void focalLengthFallbackAndUnusable() {
        double[] k = EisCapture.intrinsics(4000, 3000, 4000, 3000, new float[]{0, 0, 0, 0, 0}, 5.0, 8.0);
        assertEquals(2500.0, k[0], 1e-6);
        assertEquals(1500.0, k[3], 1e-6);
        assertNull(EisCapture.intrinsics(4000, 3000, 4000, 3000, null, 0, 0));
    }

    @Test
    public void lookaheadRespectsMemoryBudget() {
        int eightK = EisGlRenderer.lookaheadFor(7680, 4320, 60, 256L << 20);
        int fourK = EisGlRenderer.lookaheadFor(3840, 2160, 30, 256L << 20);
        int hd = EisGlRenderer.lookaheadFor(1920, 1080, 30, 256L << 20);
        assertEquals(0, eightK);
        assertTrue(fourK >= 2 && fourK <= 9);
        assertTrue(hd >= fourK);
    }
}
