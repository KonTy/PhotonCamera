package com.particlesdevs.photoncamera.capture;

import static org.junit.Assert.*;

import com.particlesdevs.photoncamera.api.CameraMode;
import org.junit.Test;

public class PreviewFpsPolicyTest {
    @Test public void stillModesUseAutoRange() {
        assertTrue(PreviewFpsPolicy.useAutoRange(CameraMode.PHOTO, false));
        assertTrue(PreviewFpsPolicy.useAutoRange(CameraMode.NIGHT, false));
    }

    @Test public void videoModesAndRecordingKeepSelectedRange() {
        assertFalse(PreviewFpsPolicy.useAutoRange(CameraMode.VIDEO, false));
        assertFalse(PreviewFpsPolicy.useAutoRange(CameraMode.RAWVIDEO, false));
        assertFalse(PreviewFpsPolicy.useAutoRange(CameraMode.PHOTO, true));
    }
}
