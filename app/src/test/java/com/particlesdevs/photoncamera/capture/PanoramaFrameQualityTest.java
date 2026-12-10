package com.particlesdevs.photoncamera.capture;

import static org.junit.Assert.*;

import org.junit.Test;

public class PanoramaFrameQualityTest {
    private static byte[] checker(int size, int cell) {
        byte[] luma = new byte[size * size];
        for (int y = 0; y < size; y++)
            for (int x = 0; x < size; x++)
                luma[y * size + x] = (byte) (((x / cell + y / cell) & 1) == 0 ? 20 : 220);
        return luma;
    }

    private static byte[] boxBlur(byte[] src, int size) {
        byte[] out = new byte[src.length];
        for (int y = 1; y < size - 1; y++)
            for (int x = 1; x < size - 1; x++) {
                int sum = 0;
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) sum += src[(y + dy) * size + x + dx] & 0xFF;
                out[y * size + x] = (byte) (sum / 9);
            }
        return out;
    }

    @Test public void blurredFrameScoresLowerAndIsRejectedAgainstSweepMedian() {
        byte[] sharp = checker(64, 2);
        double sharpScore = PanoramaFrameQuality.sharpness(sharp, 64, 64);
        double blurScore = PanoramaFrameQuality.sharpness(boxBlur(sharp, 64), 64, 64);
        assertTrue(blurScore < sharpScore * 0.45);
        PanoramaFrameQuality quality = new PanoramaFrameQuality();
        assertNull(quality.check(sharpScore, 0d));
        quality.accepted(sharpScore);
        quality.accepted(sharpScore * 0.9);
        assertEquals("blurred", quality.check(blurScore, 0d));
        assertNull(quality.check(sharpScore * 0.8, 0.5d));
    }

    @Test public void lowTextureSweepIsNotRejectedWhenAllFramesAreSimilar() {
        PanoramaFrameQuality quality = new PanoramaFrameQuality();
        quality.accepted(30d);
        quality.accepted(28d);
        assertNull(quality.check(26d, 0d));
    }

    @Test public void yawDriftDuringExposureIsRejected() {
        assertEquals("moved_during_capture", new PanoramaFrameQuality().check(500d, 3d));
        assertEquals("moved_during_capture", new PanoramaFrameQuality().check(500d, -3d));
    }
}
