package com.particlesdevs.photoncamera.capture;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class PanoramaFrameGeometryTest {
    @Test public void landscapeContentKeepsTheLongSideHorizontal() {
        double[] fov = PanoramaFrameGeometry.fieldsOfView(76d, 1920, 1440);
        assertEquals(76d, fov[0], 1e-9);
        assertEquals(60.74d, fov[1], 0.05d);
    }

    @Test public void portraitContentSwapsTheAxes() {
        double[] fov = PanoramaFrameGeometry.fieldsOfView(76d, 1440, 1920);
        assertEquals(60.74d, fov[0], 0.05d);
        assertEquals(76d, fov[1], 1e-9);
    }

    @Test public void wideCropNarrowsOnlyTheShortSide() {
        double[] fov = PanoramaFrameGeometry.fieldsOfView(76d, 1920, 1080);
        assertEquals(76d, fov[0], 1e-9);
        assertEquals(47.45d, fov[1], 0.05d);
    }

    @Test public void portraitHoldUnderLandscapeUiTurnsClockwise() {
        // Device sweep 20261218_144539: gravity -0.4,9.7 (portrait), display rotation 1; the
        // copied frames had world-up on the left and needed 90 degrees clockwise.
        int held = PanoramaFrameGeometry.heldRotation(-0.4f, 9.7f);
        assertEquals(0, held);
        assertEquals(90, PanoramaFrameGeometry.uprightRotation(held, 1));
    }

    @Test public void holdMatchingTheUiNeedsNoTurn() {
        assertEquals(0, PanoramaFrameGeometry.uprightRotation(
                PanoramaFrameGeometry.heldRotation(9.7f, 0.3f), 1));
        assertEquals(180, PanoramaFrameGeometry.uprightRotation(
                PanoramaFrameGeometry.heldRotation(-9.7f, 0.3f), 1));
        assertEquals(-1, PanoramaFrameGeometry.heldRotation(0.5f, 0.5f));
    }
}
