package com.particlesdevs.photoncamera.ui.camera.views;

import static org.junit.Assert.assertEquals;
import org.junit.Test;

public class LensStopOrderTest {
    @Test public void maxStopIsAboveTopLensVerticallyAndAfterItHorizontally() {
        assertEquals(0, LensStopOrder.maxStopIndex(true, 3));
        assertEquals(1, LensStopOrder.maxStopIndex(false, 3));
    }
}
