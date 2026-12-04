package com.particlesdevs.photoncamera.ui.camera.views.viewfinder;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class PreviewRotationTest {
    @Test public void previewRotationMatchesJpegOrientationForEveryDisplayRotation() {
        int[] jpeg = {90, 0, 270, 180}; // CaptureController.ORIENTATIONS for sensor 90
        for (int rotation = 0; rotation < 4; rotation++) {
            assertEquals("back rotation " + rotation, (jpeg[rotation] + 90) % 360,
                    MainRenderer.previewRotationForDisplay(90, rotation));
            assertEquals("front rotation " + rotation, new int[]{0, 270, 180, 90}[rotation],
                    MainRenderer.previewRotationForDisplay(270, rotation));
        }
    }
}
