package com.particlesdevs.photoncamera.capture;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.particlesdevs.photoncamera.api.CameraMode;

import java.util.Arrays;
import java.util.Collections;

import org.junit.Test;

public class StillCaptureOptionsTest {
    private static final int[][] JPEG_R = {{4080, 3064}, {4080, 2296}, {1920, 1080}};

    @Test public void steadyChoices() {
        assertTrue(PhotoStabilization.opticalOn("on", true, true));
        assertFalse(PhotoStabilization.opticalOn("off", false, false));
        assertTrue(PhotoStabilization.opticalOn("auto", false, false));
        assertFalse(PhotoStabilization.opticalOn("auto", true, false));
        assertFalse(PhotoStabilization.opticalOn("auto", false, true));
        assertEquals("on", PhotoStabilization.normalize(null));
        assertEquals(0, PhotoStabilization.legacyCode("on"));
        assertEquals(1, PhotoStabilization.legacyCode("auto"));
        assertEquals(2, PhotoStabilization.legacyCode("off"));
        assertEquals(0, PhotoStabilization.oplusValue(true));
        assertEquals(1, PhotoStabilization.oplusValue(false));
        assertEquals(0x811900fc, PhotoStabilization.OPLUS_OIS_CONTROL_MODE_TAG);
    }

    @Test public void frameChoicesPerMode() {
        assertArrayEquals(new int[]{1, 3, 6, 9, 12}, StillFrameOptions.counts(CameraMode.PHOTO));
        assertArrayEquals(new int[]{6, 12, 20, 30, 45}, StillFrameOptions.counts(CameraMode.NIGHT));
        assertTrue(StillFrameOptions.supports(CameraMode.NIGHT));
        assertFalse(StillFrameOptions.supports(CameraMode.VIDEO));
        assertEquals(0, StillFrameOptions.parse("auto"));
        assertEquals(0, StillFrameOptions.parse("x"));
        assertEquals(12, StillFrameOptions.parse("12"));
    }

    @Test public void softCapsByResolution() {
        assertEquals(30, StillFrameOptions.softCap(4080L * 3064));
        assertEquals(10, StillFrameOptions.softCap(8160L * 6128));
        assertEquals(5, StillFrameOptions.softCap(16320L * 12256));
        assertFalse(StillFrameOptions.exceedsCap(30, 4080L * 3064));
        assertTrue(StillFrameOptions.exceedsCap(45, 4080L * 3064));
        assertTrue(StillFrameOptions.exceedsCap(12, 8160L * 6128));
        assertTrue(StillFrameOptions.exceedsCap(6, 16320L * 12256));
    }

    @Test public void captureTimeEstimate() {
        assertEquals(12 * 33_000_000L, StillFrameOptions.estimateNanos(12, 33_000_000L, 10_000_000L));
        assertEquals(6 * 250_000_000L, StillFrameOptions.estimateNanos(6, 33_000_000L, 250_000_000L));
        assertEquals(0, StillFrameOptions.estimateNanos(6, 0, 0));
        assertEquals("~0.4s", StillFrameOptions.formatEstimate(12 * 33_000_000L));
        assertEquals("~45s", StillFrameOptions.formatEstimate(45_000_000_000L));
        assertEquals("~1m30s", StillFrameOptions.formatEstimate(90_000_000_000L));
        assertEquals("", StillFrameOptions.formatEstimate(0));
    }

    @Test public void ultraHdrConflictResolution() {
        assertTrue(UltraHdrOutput.compatible("native", JPEG_R));
        assertTrue(UltraHdrOutput.compatible("4080x3064", JPEG_R));
        assertFalse(UltraHdrOutput.compatible("max:8160x6128", JPEG_R));
        assertFalse(UltraHdrOutput.compatible("maxraw:16320x12256", JPEG_R));
        assertFalse(UltraHdrOutput.compatible("2040x1532", JPEG_R));
        assertFalse(UltraHdrOutput.compatible("native", new int[0][]));
        assertEquals("4080x3064", UltraHdrOutput.compatibleResolution("max:8160x6128", JPEG_R,
                Arrays.asList("native", "4080x3064", "max:8160x6128")));
        assertEquals("native", UltraHdrOutput.compatibleResolution("maxraw:16320x12256", JPEG_R,
                Collections.singletonList("native")));
        assertEquals("4080x2296", UltraHdrOutput.compatibleResolution("4080x2296", JPEG_R, null));
        assertArrayEquals(new int[]{4080, 3064}, UltraHdrOutput.largest(JPEG_R));
        assertNull(UltraHdrOutput.largest(null));
        assertArrayEquals(new int[]{4080, 3064}, UltraHdrOutput.readerSize("native", JPEG_R, 4080, 3064));
        assertArrayEquals(new int[]{1920, 1080}, UltraHdrOutput.readerSize("1920x1080", JPEG_R, 4080, 3064));
        assertArrayEquals(new int[]{4080, 3064}, UltraHdrOutput.readerSize("native", JPEG_R, 4000, 3000));
    }
}
