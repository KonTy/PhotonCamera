package com.particlesdevs.photoncamera.ui.camera;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ViewfinderBrightnessPolicyTest {
    private static final float EPS = 1e-4f;

    @Test
    public void darkRoomNeverGoesBelowFloor() {
        ViewfinderBrightnessPolicy p = new ViewfinderBrightnessPolicy("steady");
        assertEquals(ViewfinderBrightnessPolicy.FLOOR, p.onLux(0f, 0), EPS);
        assertEquals(ViewfinderBrightnessPolicy.FLOOR, p.onLux(0.14f, 1000), EPS);
    }

    @Test
    public void brightensImmediately() {
        ViewfinderBrightnessPolicy p = new ViewfinderBrightnessPolicy("steady");
        float dim = p.onLux(20f, 0);
        float bright = p.onLux(2000f, 1000);
        assertTrue(bright > dim);
        assertEquals(1f, bright, EPS);
    }

    @Test
    public void suddenDarkDoesNotDimUntilSustained() {
        ViewfinderBrightnessPolicy p = new ViewfinderBrightnessPolicy("steady");
        p.onLux(2000f, 0);
        assertEquals(1f, p.onLux(0.1f, 1000), EPS);
        assertEquals(1f, p.onLux(0.1f, ViewfinderBrightnessPolicy.DROP_AFTER_MS), EPS);
        assertEquals(ViewfinderBrightnessPolicy.FLOOR,
                p.onLux(0.1f, 1000 + ViewfinderBrightnessPolicy.DROP_AFTER_MS), EPS);
    }

    @Test
    public void brightReadingResetsDropWindowAndDropUsesPeak() {
        ViewfinderBrightnessPolicy p = new ViewfinderBrightnessPolicy("steady");
        p.onLux(2000f, 0);
        p.onLux(100f, 1000);
        p.onLux(300f, 30_000);
        float held = p.onLux(100f, 1000 + ViewfinderBrightnessPolicy.DROP_AFTER_MS);
        assertEquals(ViewfinderBrightnessPolicy.targetFor(300f), held, EPS);
        p.onLux(2000f, 70_000);
        assertEquals(1f, p.onLux(50f, 80_000), EPS);
    }

    @Test
    public void systemModeLeavesBrightnessAlone() {
        ViewfinderBrightnessPolicy p = new ViewfinderBrightnessPolicy("system");
        assertEquals(ViewfinderBrightnessPolicy.NO_OVERRIDE, p.initial(), EPS);
        assertEquals(ViewfinderBrightnessPolicy.NO_OVERRIDE, p.onLux(0f, 0), EPS);
    }

    @Test
    public void maxModeIsFullBrightness() {
        ViewfinderBrightnessPolicy p = new ViewfinderBrightnessPolicy("max");
        assertEquals(1f, p.initial(), EPS);
        assertEquals(1f, p.onLux(0f, 0), EPS);
    }

    @Test
    public void keepModeFreezesCurrentBrightness() {
        ViewfinderBrightnessPolicy p = new ViewfinderBrightnessPolicy("keep", 0.3f);
        assertEquals(0.3f, p.initial(), EPS);
        assertEquals(0.3f, p.onLux(5000f, 0), EPS);
        assertEquals(0.3f, p.onLux(0f, 10_000_000L), EPS);
    }
}
