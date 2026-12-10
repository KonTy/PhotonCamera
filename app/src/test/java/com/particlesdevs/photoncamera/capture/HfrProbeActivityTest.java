package com.particlesdevs.photoncamera.capture;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;

public class HfrProbeActivityTest {
    @Test
    public void findsHfrModeIndexesInVendorTable() {
        int[] table = {4, 3, 16320, 12256, 10, 4080, 2552, 60, 3840, 2160, 120, 3840, 2160, 30};
        assertEquals(Arrays.asList(2), HfrProbeActivity.modesFor(table, 3840, 2160, 120));
        assertTrue(HfrProbeActivity.modesFor(new int[]{1}, 3840, 2160, 120).isEmpty());
        assertTrue(HfrProbeActivity.modesFor(null, 3840, 2160, 120).isEmpty());
    }

    @Test
    public void fpsComesFromSensorTimestamps() {
        assertEquals(120.0, HfrProbeActivity.fpsOf(Arrays.asList(0L, 8_333_333L, 16_666_666L, 24_999_999L)), 0.1);
        assertEquals(0.0, HfrProbeActivity.fpsOf(Arrays.asList(5L)), 0.0);
    }
}
