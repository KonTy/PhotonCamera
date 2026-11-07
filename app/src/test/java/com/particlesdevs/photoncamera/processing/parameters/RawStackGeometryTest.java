package com.particlesdevs.photoncamera.processing.parameters;

import java.nio.ByteBuffer;
import org.junit.Test;
import static org.junit.Assert.*;

public class RawStackGeometryTest {
    @Test public void topLeftSmallerCropDoesNotRestoreFullFrame() {
        var roi = new CommonRawCrop.Roi(0, 0, 144, 108);
        var geometry = RawStackGeometry.create(roi, 160, 120, 0, 0, 160, 120, false);
        assertEquals(144, geometry.outputWidth());
        assertEquals(108, geometry.outputHeight());
        assertArrayEquals(new float[]{0, 0, .9f, .9f}, geometry.gainRegion(), 1e-6f);
    }

    @Test public void composesDigitalZoomAndKernelCoordinates() {
        var roi = new CommonRawCrop.Roi(8, 4, 144, 108);
        var geometry = RawStackGeometry.create(roi, 160, 120, 80, 60, 320, 240, true);
        assertEquals(88, geometry.sensorLeft());
        assertEquals(64, geometry.sensorTop());
        assertEquals(288, geometry.outputWidth());
        assertEquals(216, geometry.outputHeight());
        assertArrayEquals(new float[]{88f/320, 64f/240, 144f/320, 108f/240}, geometry.gainRegion(), 0);
        assertArrayEquals(new float[]{.05f, 4f/120, .9f, .9f}, geometry.kernelRegion(40, 30), 1e-6f);
    }

    @Test public void rejectsCfaUnsafeAndOversizedCrops() {
        assertThrows(IllegalArgumentException.class, () -> RawStackGeometry.create(
                new CommonRawCrop.Roi(1, 0, 144, 108), 160, 120, 0, 0, 160, 120, false));
        assertThrows(IllegalArgumentException.class, () -> RawStackGeometry.create(
                new CommonRawCrop.Roi(20, 0, 144, 108), 160, 120, 0, 0, 160, 120, false));
    }

    @Test public void fractionalZoomKeepsExactAspectAfterFourSiteOutputSnap() {
        for (int[] aspect : new int[][]{{4,3}, {16,9}, {3,4}, {9,16}}) {
            var roi = new CommonRawCrop.Roi(0, 0, aspect[0]*12, aspect[1]*12);
            var geometry = RawStackGeometry.create(roi, aspect[0]*16, aspect[1]*16,
                    0, 0, aspect[0]*23, aspect[1]*23, true);
            assertEquals(geometry.outputWidth()*aspect[1], geometry.outputHeight()*aspect[0]);
            assertEquals(0, (geometry.outputWidth() | geometry.outputHeight()) & 3);
            assertTrue(geometry.outputWidth() <= roi.width()*23.0/16);
            assertTrue(geometry.outputHeight() <= roi.height()*23.0/16);
        }
    }

    @Test public void allRejectedFallbackKeepsSelectedAspectAndOriginalReferenceDomain() {
        for (int cfa = 0; cfa < 4; cfa++) for (boolean wide : new boolean[]{false, true}) {
            for (boolean portrait : new boolean[]{false, true}) {
                int w = portrait ? 240 : 320, h = portrait ? 320 : 240;
                int ax = wide ? 16 : 4, ay = wide ? 9 : 3;
                if (portrait) { int swap = ax; ax = ay; ay = swap; }
                var crop = new CommonRawCrop(w, h, cfa, ax, ay, 63);
                int pw = w / 2 + (cfa == 1 ? 1 : 0), ph = h / 2 + (cfa == 2 ? 1 : 0);
                assertFalse(crop.prepare(ByteBuffer.allocate(pw * ph * 4)));
                assertEquals(crop.original, crop.retained());
                for (boolean zoom : new boolean[]{false, true}) {
                    var geometry = RawStackGeometry.create(crop.retained(), w, h,
                            zoom ? 2 : 0, zoom ? 2 : 0, zoom ? w * 2 : w, zoom ? h * 2 : h, zoom);
                    assertEquals(geometry.roi().width() * ay, geometry.roi().height() * ax);
                    assertEquals(geometry.outputWidth() * ay, geometry.outputHeight() * ax);
                    assertEquals(crop.original.left() + (zoom ? 2 : 0), geometry.sensorLeft());
                    assertEquals(crop.original.top() + (zoom ? 2 : 0), geometry.sensorTop());
                }
            }
        }
    }
}
