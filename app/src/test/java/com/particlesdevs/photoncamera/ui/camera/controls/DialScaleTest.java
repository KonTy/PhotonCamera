package com.particlesdevs.photoncamera.ui.camera.controls;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class DialScaleTest {
    @Test public void evUsesThirdStops() {
        DialScale s = DialScale.of(-4f, 4f, 1f / 3f);
        assertEquals(-4f, s.value(0), 1e-4);
        assertEquals(4f, s.value(s.size() - 1), 1e-3);
        assertEquals(1f / 3f, s.value(s.nearest(0f) + 1), 1e-3);
        assertEquals(0f, s.value(s.nearest(0.1f)), 1e-3);
    }

    @Test public void isoAndShutterAreGeometricThirdStops() {
        DialScale iso = DialScale.of(50f, 6400f, 1f);
        float ratio = iso.value(1) / iso.value(0);
        assertEquals(Math.pow(2, 1.0 / 3), ratio, 1e-3);
        assertEquals(50f, iso.value(0), 1e-3);
        assertEquals(6400f, iso.value(iso.size() - 1), 6400f * 0.02f);
    }

    @Test public void clampAndMajorTicks() {
        DialScale s = DialScale.of(2000f, 10000f, 100f);
        assertEquals(0, s.clamp(-5));
        assertEquals(s.size() - 1, s.clamp(10_000));
        assertTrue(s.isMajor(0));
        assertTrue(s.isMajor(DialScale.MAJOR_EVERY));
        assertFalse(s.isMajor(1));
    }

    @Test public void hapticGating() {
        assertFalse(DialScale.shouldTick(false, 1000, 0, 35));
        assertFalse(DialScale.shouldTick(true, 1010, 1000, 35));
        assertTrue(DialScale.shouldTick(true, 1100, 1000, 35));
    }
}
