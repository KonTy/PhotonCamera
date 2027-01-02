package com.particlesdevs.photoncamera.capture;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;

import org.junit.Test;

public class ZoomRampTest {
    @Test public void equalZoomFactorsTakeEqualTime() {
        assertEquals(CaptureController.zoomRampMillis(1f, 2f), CaptureController.zoomRampMillis(4f, 8f));
        assertEquals(CaptureController.zoomRampMillis(2f, 1f), CaptureController.zoomRampMillis(1f, 2f));
        assertEquals(300L, CaptureController.zoomRampMillis(1f, 1.05f));
        assertEquals(2_200L, CaptureController.zoomRampMillis(0.6f, 20f));
    }

    @Test public void lensRatiosJustShortOfTheHandoverAreRoundedUp() {
        assertEquals(3f, ZoomController.handoverRatio(2.9625f), 0f);
        assertEquals(10f, ZoomController.handoverRatio(9.81f), 0f);
        assertEquals(0.6f, ZoomController.handoverRatio(0.6f), 0f);
        assertEquals(1f, ZoomController.handoverRatio(1f), 0f);
        assertEquals(4.5f, ZoomController.handoverRatio(4.5f), 0f);
    }

    @Test public void aCombinedLensIsTheSameLensAsItsSavedId() {
        org.junit.Assert.assertTrue(CaptureController.isSameLens("4", "0#4"));
        org.junit.Assert.assertTrue(CaptureController.isSameLens("4", "4"));
        org.junit.Assert.assertFalse(CaptureController.isSameLens("4", "0#2"));
    }

    @Test public void anchoringSelectsTheLensAndKeepsZoomAlreadyOnIt() {
        ZoomController zoom = new ZoomController();
        zoom.setLenses(Arrays.asList(new ZoomController.LensEntry("0#2", 1f, 3f),
                new ZoomController.LensEntry("0#4", 3f, 3f)));
        zoom.anchorTo("0#4");
        assertEquals(3f, zoom.getZoomRatio(), 1e-4f);
        zoom.setTargetZoom(4f, .5f, .5f, false);
        zoom.anchorTo("0#4");
        assertEquals(4f, zoom.getZoomRatio(), 1e-4f);
        zoom.anchorTo("0#2");
        assertEquals(1f, zoom.getZoomRatio(), 1e-4f);
    }
}
