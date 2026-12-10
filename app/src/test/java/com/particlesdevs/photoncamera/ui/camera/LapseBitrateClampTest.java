package com.particlesdevs.photoncamera.ui.camera;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class LapseBitrateClampTest {
    @Test
    public void autoVideoBitrateAboveLapseCapIsClamped() {
        assertEquals(200_000_000, CameraUIController.lapseBitrateBps(300));
    }

    @Test
    public void normalBitratePassesThrough() {
        assertEquals(50_000_000, CameraUIController.lapseBitrateBps(50));
    }
}
