package com.particlesdevs.photoncamera.capture;

import android.app.Activity;
import android.app.Application;
import android.hardware.camera2.CameraCharacteristics;
import android.util.Size;

import com.particlesdevs.photoncamera.api.CameraEventsListener;
import com.particlesdevs.photoncamera.api.CameraManager2;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.processing.encoder.VideoLab;
import com.particlesdevs.photoncamera.processing.encoder.VideoModeSupport;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.List;
import java.util.concurrent.ExecutorService;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class SlowMotionCapabilityControllerTest {
    private MockedStatic<PhotonCamera> app;
    private MockedConstruction<CameraManager2> managers;
    private CaptureController controller;
    private CameraCharacteristics characteristics;
    private VideoModeSupport.SlowMotionCapability cameraCapability;

    @Before public void setup() {
        app = mockStatic(PhotonCamera.class);
        // Preference key names are read once per process.
        app.when(() -> PhotonCamera.getStringStatic(org.mockito.ArgumentMatchers.anyInt())).thenAnswer(call ->
                org.robolectric.RuntimeEnvironment.getApplication().getString(call.getArgument(0)));
        app.when(() -> PhotonCamera.getInstance(any())).thenReturn(mock(PhotonCamera.class));
        app.when(PhotonCamera::getSettings).thenReturn(mock(Settings.class));
        managers = mockConstruction(CameraManager2.class, (manager, context) ->
                when(manager.getCameraIdList()).thenReturn(new String[0]));
        controller = spy(new CaptureController(
                mock(Activity.class), mock(ExecutorService.class),
                mock(CameraEventsListener.class)));
        characteristics = mock(CameraCharacteristics.class);
        var route = new VideoModeSupport.HighSpeedRange(
                new Size(1920, 1080), 240, 240);
        cameraCapability = new VideoModeSupport.SlowMotionCapability(
                true, route, List.of(route),
                "CAMERA2_CONSTRAINED_HIGH_SPEED",
                "MEDIARECORDER_AVC_RETIMING",
                "Exact route");
        doReturn(characteristics).when(controller).getVideoModeCharacteristics();
        doReturn(true).when(controller).isDirectVideoCameraRoute();
    }

    @After public void teardown() {
        org.robolectric.util.ReflectionHelpers.<java.util.Map<?, ?>>getStaticField(
                CaptureController.class, "SLOW_MOTION_ENCODER_PROBE").clear();
        managers.close();
        app.close();
    }

    @Test public void directCameraAndExactEncoderKeepTheSlowMotionEntryAvailable() {
        try (MockedStatic<VideoModeSupport> modes = mockStatic(VideoModeSupport.class);
             MockedStatic<VideoLab> lab = mockStatic(VideoLab.class)) {
            modes.when(() -> VideoModeSupport.slowMotionCapability(characteristics))
                    .thenReturn(cameraCapability);
            lab.when(() -> VideoLab.inspect(any())).thenReturn(null);

            var admitted = controller.slowMotionCapability();

            assertTrue(admitted.available());
            assertEquals(cameraCapability, admitted);
            assertEquals("1920x1080|240|15|sdr8|false|slow",
                    admitted.presetValue());
        }
    }

    @Test public void indirectRouteOrMissingEncoderRejectsWithAnActionableReason() {
        try (MockedStatic<VideoModeSupport> modes = mockStatic(VideoModeSupport.class);
             MockedStatic<VideoLab> lab = mockStatic(VideoLab.class)) {
            modes.when(() -> VideoModeSupport.slowMotionCapability(characteristics))
                    .thenReturn(cameraCapability);
            doReturn(false).when(controller).isDirectVideoCameraRoute();
            assertFalse(controller.slowMotionCapability().available());
            assertTrue(controller.slowMotionCapability().reason()
                    .contains("physical camera"));

            doReturn(true).when(controller).isDirectVideoCameraRoute();
            lab.when(() -> VideoLab.inspect(any()))
                    .thenThrow(new IllegalArgumentException("No exact AVC profile"));
            var rejected = controller.slowMotionCapability();
            assertFalse(rejected.available());
            assertTrue(rejected.reason().contains("AVC recorder"));
        }
    }
}
