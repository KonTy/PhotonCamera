package com.particlesdevs.photoncamera.api;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.*;

public class CaptureModeIdsTest {
    @Test public void everyRequestedModeHasOneStableBackendFamily() {
        assertEquals(CameraMode.PHOTO, CaptureModeIds.baseMode(CaptureModeIds.TIMELAPSE));
        assertEquals(CameraMode.PANORAMA, CaptureModeIds.baseMode(CaptureModeIds.PANORAMA));
        assertEquals(CameraMode.NIGHT, CaptureModeIds.baseMode(CaptureModeIds.NIGHT_TIMELAPSE));
        assertEquals(CameraMode.VIDEO, CaptureModeIds.baseMode(CaptureModeIds.HYPERLAPSE));
        assertEquals(CameraMode.VIDEO, CaptureModeIds.baseMode(CaptureModeIds.SUPER_STEADY));
        assertEquals(CameraMode.VIDEO, CaptureModeIds.baseMode(CaptureModeIds.SLOW_MOTION));
        assertEquals(CameraMode.VIDEO, CaptureModeIds.baseMode(CaptureModeIds.SCREEN_OFF_RECORDING));
    }

    @Test public void requestedIdsAreDistinctAndMoreIsNeverPinnable() {
        Set<String> ids = new HashSet<>(Set.of(
                CaptureModeIds.PHOTO, CaptureModeIds.VIDEO, CaptureModeIds.NIGHT,
                CaptureModeIds.PANORAMA,
                CaptureModeIds.TIMELAPSE, CaptureModeIds.NIGHT_TIMELAPSE,
                CaptureModeIds.HYPERLAPSE, CaptureModeIds.SUPER_STEADY, CaptureModeIds.SLOW_MOTION,
                CaptureModeIds.SCREEN_OFF_RECORDING, CaptureModeIds.MORE));
        assertEquals(11, ids.size());
        assertTrue(CaptureModeIds.supportsHorizontalBar(CaptureModeIds.PANORAMA));
        assertFalse(CaptureModeIds.supportsHorizontalBar(CaptureModeIds.MORE));
        assertThrows(IllegalArgumentException.class,
                () -> CaptureModeIds.baseMode(CaptureModeIds.MORE));
    }
}
