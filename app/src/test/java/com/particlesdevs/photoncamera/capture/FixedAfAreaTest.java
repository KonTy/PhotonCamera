package com.particlesdevs.photoncamera.capture;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class FixedAfAreaTest {
    @Test public void fixedPoliciesHaveAnArea() {
        assertEquals(0.1f, CaptureController.fixedAfAreaFraction("spot"), 0f);
        assertEquals(0.5f, CaptureController.fixedAfAreaFraction("wide"), 0f);
        assertEquals(0.2f, CaptureController.fixedAfAreaFraction("center"), 0f);
    }

    @Test public void trackingPoliciesHaveNoFixedArea() {
        assertEquals(0f, CaptureController.fixedAfAreaFraction("auto"), 0f);
        assertEquals(0f, CaptureController.fixedAfAreaFraction("legacy"), 0f);
        assertEquals(0f, CaptureController.fixedAfAreaFraction("person"), 0f);
        assertEquals(0f, CaptureController.fixedAfAreaFraction(null), 0f);
    }
}
