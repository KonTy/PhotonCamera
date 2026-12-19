package com.particlesdevs.photoncamera.capture;

import static org.junit.Assert.*;

import org.junit.Test;

public class PanoramaFrameQualityTest {
    @Test public void nativePlanePrefersSharpEdgesOverBlurAndIgnoresPadding() {
        int width = 256, height = 192, stride = 544;
        java.nio.ByteBuffer sharp = java.nio.ByteBuffer.allocateDirect(stride * height + 5);
        java.nio.ByteBuffer blurred = java.nio.ByteBuffer.allocateDirect(sharp.capacity());
        sharp.position(5);
        blurred.position(5);
        for (int y = 0; y < height; y++) for (int x = 0; x < width; x++) {
            int offset = 5 + y * stride + 2 * x;
            int sum = 0;
            for (int k = -3; k <= 3; k++) sum += ((x+k) & 16) == 0 ? 25 : 225;
            sharp.put(offset, (byte) ((x & 16) == 0 ? 25 : 225));
            blurred.put(offset, (byte) (sum / 7));
        }
        double crisp = PanoramaFrameQuality.detail(sharp, width, height, stride, 2);
        double soft = PanoramaFrameQuality.detail(blurred, width, height, stride, 2);
        assertTrue(soft > 0 && crisp > 2 * soft);
        assertEquals(5, sharp.position());
        assertEquals(0, PanoramaFrameQuality.detail(java.nio.ByteBuffer.allocate(stride*height),
                width, height, stride, 2), 0);
    }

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
        assertNull(quality.hint(sharpScore, 40d));
        quality.accepted(sharpScore);
        quality.accepted(sharpScore * 0.9);
        assertEquals("blurred", quality.hint(blurScore, 40d));
    }

    @Test public void lowTextureSweepIsNotRejectedWhenAllFramesAreSimilar() {
        PanoramaFrameQuality quality = new PanoramaFrameQuality();
        quality.accepted(30d);
        quality.accepted(28d);
        assertNull(quality.hint(26d, 40d));
    }

    @Test public void undecodableFramesNeverPoisonTheMedianOrTriggerHints() {
        PanoramaFrameQuality quality = new PanoramaFrameQuality();
        quality.accepted(100d);
        quality.accepted(110d);
        quality.accepted(Double.NaN);
        quality.accepted(Double.MAX_VALUE * 2);
        assertNull(quality.hint(Double.NaN, 40d));
        assertEquals("blurred", quality.hint(10d, 40d));
        assertNull(quality.hint(90d, 40d));
    }

    @Test public void blurHintNeverBlocksAdmissionAndLateMotionDoesNotMatter() throws Exception {
        PanoramaCaptureSession session = new PanoramaCaptureSession(PanoramaCaptureSpec.phoneSweep(70d));
        java.nio.file.Path a = java.nio.file.Files.createTempFile("pano", ".jpg");
        java.nio.file.Path b = java.nio.file.Files.createTempFile("pano", ".jpg");
        try {
            PanoramaFrameQuality quality = new PanoramaFrameQuality();
            quality.accepted(100d);
            quality.accepted(100d);
            assertTrue(session.accept(a, new PanoramaMotion(1_000, 0d, 0d, 0d, 1d)));
            // Shutter-time pose is what is admitted; the phone has since panned 40 degrees while the
            // frame was saved, which is normal sweep motion and must not retry the frame.
            PanoramaMotion shutterPose = new PanoramaMotion(2_000, 22.4d, 0d, 0d, 1d);
            assertEquals("blurred", quality.hint(5d, 40d));
            assertTrue(session.accept(b, shutterPose));
            // Distinct retry path: guidance (not save-time motion) refuses a frame that is too close.
            assertFalse(session.accept(a, new PanoramaMotion(3_000, 23.4d, 0d, 0d, 1d)));
            assertEquals(2, session.frames().size());
        } finally {
            java.nio.file.Files.deleteIfExists(a);
            java.nio.file.Files.deleteIfExists(b);
        }
    }

    @Test public void slowSweepNeverHintsBlurEvenOnAFlatFrame() {
        PanoramaFrameQuality quality = new PanoramaFrameQuality();
        quality.accepted(400d);
        quality.accepted(380d);
        assertNull(quality.hint(16d, 7d));
        assertEquals("blurred", quality.hint(16d, 40d));
    }
}
