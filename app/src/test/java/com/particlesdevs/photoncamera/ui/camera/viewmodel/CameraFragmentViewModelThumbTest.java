package com.particlesdevs.photoncamera.ui.camera.viewmodel;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class CameraFragmentViewModelThumbTest {
    @Test public void hugeDngKeepsTheQuickThumb() {
        assertTrue(CameraFragmentViewModel.keepsQuickThumb("/DCIM/IMG_1.dng", 400_041_218L));
        assertTrue(CameraFragmentViewModel.keepsQuickThumb("/DCIM/IMG_1.DNG", 100L << 20));
        assertFalse(CameraFragmentViewModel.keepsQuickThumb("/DCIM/IMG_1.dng", 25L << 20));
        assertFalse(CameraFragmentViewModel.keepsQuickThumb("/DCIM/IMG_1.jpg", 400_000_000L));
        assertFalse(CameraFragmentViewModel.keepsQuickThumb(null, 400_000_000L));
    }
}
