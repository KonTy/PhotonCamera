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
}
