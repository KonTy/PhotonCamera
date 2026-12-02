package com.particlesdevs.photoncamera.settings;

import android.app.Application;
import android.hardware.camera2.params.ColorSpaceTransform;
import android.hardware.camera2.params.RggbChannelVector;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.circularbarlib.api.ManualModeConsole;
import com.particlesdevs.photoncamera.circularbarlib.control.ManualParamModel;
import com.particlesdevs.photoncamera.manual.ParamController;
import java.util.EnumMap;
import java.util.UUID;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class SavedCameraModeManualRestoreTest {
    private SavedCameraMode mode(String gains) {
        var settings = new EnumMap<SavedCameraMode.Setting, String>(SavedCameraMode.Setting.class);
        settings.put(SavedCameraMode.Setting.SPOT_WB, "1");
        settings.put(SavedCameraMode.Setting.SPOT_WB_GAINS, gains);
        settings.put(SavedCameraMode.Setting.SPOT_WB_TRANSFORM,
                "[\"1337/1000\",\"-17/23\",\"0/1\",\"0/1\",\"1/1\",\"0/1\",\"0/1\",\"3/7\",\"1/1\"]");
        settings.put(SavedCameraMode.Setting.SPOT_WB_TINT, "G+1.2");
        return new SavedCameraMode(UUID.randomUUID().toString(), "Tripod", CameraMode.NIGHT, "3",
                0.593, new SavedCameraMode.Manual(400, 4_000_000_000L, -1, 0, 6400), settings, false);
    }

    @Test public void replayRetainsCaptureExposureInfinityAndExactSpotCorrection() {
        try (var application = mockStatic(PhotonCamera.class)) {
            application.when(() -> PhotonCamera.getStringStatic(anyInt())).thenAnswer(call ->
                    RuntimeEnvironment.getApplication().getString(call.getArgument(0)));
            CaptureController camera = mock(CaptureController.class);
            ManualParamModel manual = new ManualParamModel();
            manual.reset();
            ManualModeConsole console = mock(ManualModeConsole.class);
            when(console.getManualParamModel()).thenReturn(manual);
            when(camera.getManualModeConsole()).thenReturn(console);
            when(camera.canEditCaptureConfiguration()).thenReturn(true);
            ParamController parameters = mock(ParamController.class);
            when(camera.getParamController()).thenReturn(parameters);
            new SavedCameraModeManualRestore(mode("[2.23,1.01,1.07,1.83]")).apply(camera, manual);
            assertEquals(4_000_000_000L, manual.getCurrentExposureValue(), 0);
            assertEquals(400, manual.getCurrentISOValue(), 0);
            assertEquals(-1, manual.getCurrentEvValue(), 0);
            assertEquals(0, manual.getCurrentFocusValue(), 0);
            assertEquals(6400, manual.getCurrentWbValue(), 0);
            var savedGains = ArgumentCaptor.forClass(RggbChannelVector.class);
            var transform = ArgumentCaptor.forClass(ColorSpaceTransform.class);
            verify(parameters).setSpotWB(eq(6400), eq("G+1.2"), savedGains.capture(), transform.capture());
            assertEquals(2.23f, savedGains.getValue().getRed(), 0);
            assertEquals(1.07f, savedGains.getValue().getGreenOdd(), 0);
            assertEquals("-17/23", transform.getValue().getElement(1, 0).toString());
            verify(camera).applyFocusConfiguration(false);
            verify(camera).applyVideoStabilization();
        }
    }

    @Test public void malformedSpotDataIsRejectedBeforeAnyControllerMutation() {
        assertThrows(IllegalArgumentException.class,
                () -> new SavedCameraModeManualRestore(mode("[2,0,1,2]")));
        assertThrows(IllegalArgumentException.class,
                () -> new SavedCameraModeManualRestore(mode("[2,1]")));
        assertThrows(IllegalArgumentException.class,
                () -> new SavedCameraModeManualRestore(mode("{}")));
    }

    @Test public void sameKelvinRecallClearsPreviousSpotPolicyThroughTheManualObserver() {
        try (var application = mockStatic(PhotonCamera.class)) {
            application.when(() -> PhotonCamera.getStringStatic(anyInt())).thenAnswer(call ->
                    RuntimeEnvironment.getApplication().getString(call.getArgument(0)));
            CaptureController camera = mock(CaptureController.class);
            ManualParamModel manual = new ManualParamModel();
            manual.reset();
            ManualModeConsole console = mock(ManualModeConsole.class);
            when(console.getManualParamModel()).thenReturn(manual);
            when(camera.getManualModeConsole()).thenReturn(console);
            when(camera.canEditCaptureConfiguration()).thenReturn(true);
            ParamController parameters = new ParamController(camera);
            when(camera.getParamController()).thenReturn(parameters);
            manual.addObserver(parameters);
            parameters.WB = 6400;
            parameters.isSpotWb = true;
            parameters.spotGains = new RggbChannelVector(2.23f, 1.01f, 1.07f, 1.83f);
            parameters.spotTintStr = "G+1.2";
            var settings = new EnumMap<SavedCameraMode.Setting, String>(SavedCameraMode.Setting.class);
            settings.put(SavedCameraMode.Setting.SPOT_WB, "0");
            SavedCameraMode saved = new SavedCameraMode(UUID.randomUUID().toString(), "Kelvin",
                    CameraMode.PHOTO, "3", 0.593,
                    new SavedCameraMode.Manual(0, 0, 0, -1, 6400), settings, false);

            new SavedCameraModeManualRestore(saved).apply(camera, manual);

            assertEquals(6400, parameters.WB);
            assertFalse(parameters.isSpotWb);
            assertNull(parameters.spotGains);
            assertEquals("", parameters.spotTintStr);
        }
    }

    @Test public void unavailableReboundParametersRejectBeforeChangingTheManualModel() {
        try (var application = mockStatic(PhotonCamera.class)) {
            application.when(() -> PhotonCamera.getStringStatic(anyInt())).thenAnswer(call ->
                    RuntimeEnvironment.getApplication().getString(call.getArgument(0)));
            CaptureController camera = mock(CaptureController.class);
            ManualParamModel manual = new ManualParamModel();
            manual.reset();
            manual.setCurrentISOValue(700);
            manual.setCurrentExposureValue(1_000_000_000L);
            manual.setCurrentEvValue(1);
            manual.setCurrentFocusValue(2);
            manual.setCurrentWbValue(5000);
            ManualModeConsole console = mock(ManualModeConsole.class);
            when(console.getManualParamModel()).thenReturn(manual);
            when(camera.getManualModeConsole()).thenReturn(console);
            when(camera.canEditCaptureConfiguration()).thenReturn(true);
            SavedCameraModeManualRestore restore =
                    new SavedCameraModeManualRestore(mode("[2.23,1.01,1.07,1.83]"));

            assertThrows(IllegalStateException.class, () -> restore.apply(camera, manual));

            assertEquals(700, manual.getCurrentISOValue(), 0);
            assertEquals(1_000_000_000L, manual.getCurrentExposureValue(), 0);
            assertEquals(1, manual.getCurrentEvValue(), 0);
            assertEquals(2, manual.getCurrentFocusValue(), 0);
            assertEquals(5000, manual.getCurrentWbValue(), 0);
            verify(camera, never()).applyFocusConfiguration(anyBoolean());
            verify(camera, never()).applyVideoStabilization();
        }
    }
}
