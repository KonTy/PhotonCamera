package com.particlesdevs.photoncamera.capture;

import android.hardware.camera2.CameraDevice;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class CameraProviderProbeTest {
    @Test public void variantsAreClosedAndOneShot() {
        CameraProviderProbe preview =
                CameraProviderProbe.fromValue("bare-preview");
        CameraProviderProbe record =
                CameraProviderProbe.fromValue("af-off-record");
        CameraProviderProbe simulated =
                CameraProviderProbe.fromValue("simulated-black-recovery");

        assertNotNull(preview);
        assertNotNull(record);
        assertEquals(CameraDevice.TEMPLATE_PREVIEW, preview.requestTemplate());
        assertEquals(CameraDevice.TEMPLATE_RECORD, record.requestTemplate());
        assertNotNull(simulated);
        assertEquals("3", simulated.cameraId());
        assertFalse(simulated.physicalTwoRequestProbe());
        assertTrue(simulated.consumeBlackSimulation());
        assertFalse(simulated.consumeBlackSimulation());
        assertTrue(preview.admitsKnownRoute("2"));
        assertFalse(preview.admitsKnownRoute("2"));
        preview.fail();
        assertFalse(preview.active());
    }

    @Test public void invalidAndMissingVariantsStayDisabled() {
        assertNull(CameraProviderProbe.fromValue(null));
        assertNull(CameraProviderProbe.fromValue(""));
        assertNull(CameraProviderProbe.fromValue("freeform-main"));
    }
}
