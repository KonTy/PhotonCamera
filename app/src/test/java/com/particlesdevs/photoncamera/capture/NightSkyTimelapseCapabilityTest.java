package com.particlesdevs.photoncamera.capture;

import android.app.Activity;
import android.app.Application;
import android.hardware.camera2.CameraCharacteristics;
import android.util.Range;
import android.util.SizeF;

import com.particlesdevs.photoncamera.api.CameraEventsListener;
import com.particlesdevs.photoncamera.api.CameraManager2;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.circularbarlib.api.ManualModeConsole;
import com.particlesdevs.photoncamera.circularbarlib.control.ManualParamModel;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.concurrent.ExecutorService;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class NightSkyTimelapseCapabilityTest {
    private MockedStatic<PhotonCamera> app;
    private MockedStatic<PreferenceKeys> preferences;
    private MockedStatic<NightSkyTimelapseGuard> guard;
    private MockedConstruction<CameraManager2> managers;
    private CaptureController controller;
    private ManualParamModel manual;
    private CameraCharacteristics characteristics;

    @Before public void setup() {
        app = mockStatic(PhotonCamera.class);
        app.when(() -> PhotonCamera.getInstance(any())).thenReturn(mock(PhotonCamera.class));
        app.when(PhotonCamera::getSettings).thenReturn(mock(Settings.class));
        preferences = mockStatic(PreferenceKeys.class);
        preferences.when(PreferenceKeys::getVideoResolution).thenReturn("1920x1080");
        preferences.when(PreferenceKeys::getIntervalCaptureCount).thenReturn(4);
        preferences.when(PreferenceKeys::getIntervalCapturePeriodMillis)
                .thenReturn(45_000L);
        guard = mockStatic(NightSkyTimelapseGuard.class);
        guard.when(() -> NightSkyTimelapseGuard.evaluate(any(), anyInt()))
                .thenReturn(NightSkyTimelapseGuard.Admission.allow());
        managers = mockConstruction(CameraManager2.class, (manager, context) ->
                when(manager.getCameraIdList()).thenReturn(new String[0]));
        controller = new CaptureController(
                mock(Activity.class), mock(ExecutorService.class),
                mock(CameraEventsListener.class));
        ManualModeConsole console = mock(ManualModeConsole.class);
        manual = new ManualParamModel();
        manual.setCurrentFocusValue(0.0);
        manual.setCurrentExposureValue(10_000_000_000L);
        manual.setCurrentISOValue(400);
        when(console.getManualParamModel()).thenReturn(manual);
        controller.setManualModeConsole(console);
        characteristics = mock(CameraCharacteristics.class);
        when(characteristics.get(
                CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE))
                .thenReturn(new Range<>(1_000_000L, 30_000_000_000L));
        when(characteristics.get(
                CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE))
                .thenReturn(new Range<>(100, 6400));
        when(characteristics.get(
                CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES))
                .thenReturn(new int[]{
                        CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR});
        when(characteristics.get(
                CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS))
                .thenReturn(new float[]{4.7f});
        when(characteristics.get(
                CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE))
                .thenReturn(new SizeF(6.4f, 4.8f));
        when(characteristics.get(
                CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE))
                .thenReturn(5.0f);
        CaptureController.mCameraCharacteristics = characteristics;
    }

    @After public void teardown() {
        CaptureController.mCameraCharacteristics = null;
        managers.close();
        guard.close();
        preferences.close();
        app.close();
    }

    @Test public void boundedManualNightRouteProducesTheExactSharedUiEntry() {
        NightSkyTimelapseCapability capability =
                controller.nightSkyTimelapseCapability();

        assertTrue(capability.available());
        assertEquals(4, capability.recommendedFrameCount());
        assertEquals(45_000L, capability.recommendedIntervalMillis());
        assertEquals(10_000_000_000L,
                capability.plan().slots().get(0).exposure().exposureNs());
        assertEquals(400, capability.plan().slots().get(0).exposure().iso());
        assertEquals(0.0, capability.plan().fixedFocusDiopters(), 0.0);
        assertEquals("FIXED_MANUAL_FOCUS", capability.focusOwner());
    }

    @Test public void autoFocusOrResourceFailureRejectsBeforeUiStaging() {
        manual.setCurrentFocusValue(ManualParamModel.FOCUS_AUTO);
        NightSkyTimelapseCapability focus =
                controller.nightSkyTimelapseCapability();
        assertFalse(focus.available());
        assertTrue(focus.reason().contains("fixed manual focus"));

        manual.setCurrentFocusValue(0.0);
        guard.when(() -> NightSkyTimelapseGuard.evaluate(any(), anyInt()))
                .thenReturn(NightSkyTimelapseGuard.Admission.reject(
                        "battery reserve"));
        NightSkyTimelapseCapability resource =
                controller.nightSkyTimelapseCapability();
        assertFalse(resource.available());
        assertEquals("battery reserve", resource.reason());
    }
}
