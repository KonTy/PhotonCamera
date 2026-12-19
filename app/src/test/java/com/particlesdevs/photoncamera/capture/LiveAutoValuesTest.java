package com.particlesdevs.photoncamera.capture;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class LiveAutoValuesTest {
    @Test
    public void warmLightReadsLowKelvinAndDaylightNearD65() {
        int tungsten = CaptureController.estimateCct(1.3f, 3.0f);
        int daylight = CaptureController.estimateCct(2.0f, 1.6f);
        assertTrue(tungsten > 2500 && tungsten < 3500);
        assertTrue(daylight > 6000 && daylight < 7000);
        assertEquals(0, CaptureController.estimateCct(0f, 1f));
    }
}
