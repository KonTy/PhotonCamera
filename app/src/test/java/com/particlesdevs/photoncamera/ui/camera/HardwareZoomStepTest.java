package com.particlesdevs.photoncamera.ui.camera;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class HardwareZoomStepTest {
    private static final float[] LENSES = {0.6f, 1f, 3f, 10f};

    private static float step(float from, int direction) {
        return HardwareZoomStep.next(from, direction, LENSES, 0.6f, 60f);
    }

    @Test
    public void stepsByRatio() {
        assertEquals(1.5f * HardwareZoomStep.FACTOR, step(1.5f, 1), 1e-4f);
        assertEquals(1.5f / HardwareZoomStep.FACTOR, step(1.5f, -1), 1e-4f);
    }

    @Test
    public void stopsOnALensAndThenLeavesIt() {
        assertEquals(3f, step(2.9f, 1), 0f);
        assertEquals(3f, step(3.1f, -1), 0f);
        assertEquals(3f * HardwareZoomStep.FACTOR, step(3f, 1), 1e-4f);
    }

    @Test
    public void staysInRange() {
        assertEquals(0.6f, step(0.6f, -1), 0f);
        assertEquals(60f, step(59f, 1), 0f);
    }
}
