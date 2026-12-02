package com.particlesdevs.photoncamera.settings;

import android.hardware.camera2.CameraCharacteristics;
import android.util.Range;
import com.particlesdevs.photoncamera.api.CameraMode;
import java.util.Map;
import java.util.UUID;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
public class SavedCameraModeManualSupportTest {
    @Test public void sensorRangeEndpointsAndInfinityAreAcceptedButNoNearbyValueIsClamped() {
        CameraCharacteristics camera = mock(CameraCharacteristics.class);
        when(camera.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)).thenReturn(new int[]{
                CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR});
        when(camera.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)).thenReturn(new Range<>(100, 1600));
        when(camera.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE))
                .thenReturn(new Range<>(1_000_000L, 1_000_000_000L));
        when(camera.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE)).thenReturn(5f);
        SavedCameraMode accepted = mode(1600, 1_000_000_000, 0);
        SavedCameraModeManualSupport.requireSupported(accepted, "2", camera);
        assertThrows(IllegalArgumentException.class,
                () -> SavedCameraModeManualSupport.requireSupported(mode(1601, 1_000_000_000, 0), "2", camera));
        assertThrows(IllegalArgumentException.class,
                () -> SavedCameraModeManualSupport.requireSupported(mode(1600, 1_000_000_001, 0), "2", camera));
        assertThrows(IllegalArgumentException.class,
                () -> SavedCameraModeManualSupport.requireSupported(mode(1600, 1_000_000_000, 6), "2", camera));
        assertEquals(1600, accepted.manual().iso(), 0);
        assertEquals(0, accepted.manual().focusDiopters(), 0);
    }

    @Test public void wrongRouteRejectsBeforeReadingCapabilitiesAndAutoNeedsNoManualSensorClaim() {
        CameraCharacteristics camera = mock(CameraCharacteristics.class);
        SavedCameraMode auto = mode(0, 0, -1);
        assertThrows(IllegalArgumentException.class,
                () -> SavedCameraModeManualSupport.requireSupported(auto, "3", camera));
        verifyNoInteractions(camera);
        SavedCameraModeManualSupport.requireSupported(auto, "2", camera);
        verify(camera, never()).get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE);
        verify(camera, never()).get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE);
    }

    private SavedCameraMode mode(double iso, double exposure, double focus) {
        return new SavedCameraMode(UUID.randomUUID().toString(), "Manual", CameraMode.PHOTO, "2", 1,
                new SavedCameraMode.Manual(iso, exposure, 0, focus, 0), Map.of(), false);
    }
}
