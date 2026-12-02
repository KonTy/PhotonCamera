package com.particlesdevs.photoncamera.capture;

import android.app.Application;
import android.graphics.Rect;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.MeteringRectangle;
import android.view.View;

import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.control.TouchFocus;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class, shadows = SubjectFocusPolicyTest.BuilderShadow.class)
public class ContinuousVideoTapTest {
    @Test public void continuousVideoTapMovesRegionsWithoutArmingALockingStart() {
        verifyTap(CameraMode.VIDEO, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO, false);
    }

    @Test public void continuousPictureModeInVideoAlsoKeepsTrackingAfterATap() {
        verifyTap(CameraMode.VIDEO, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE, false);
    }

    @Test public void continuousPhotoTapRetainsTheExistingAcknowledgedLockSequence() {
        verifyTap(CameraMode.PHOTO, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE, true);
    }

    @Test public void stillSingleAutoTapRetainsTheExistingAcknowledgedLockSequence() {
        verifyTap(CameraMode.PHOTO, CaptureRequest.CONTROL_AF_MODE_AUTO, true);
    }

    private void verifyTap(CameraMode mode, int afMode, boolean locks) {
        CameraCharacteristics previous = CaptureController.mCameraCharacteristics;
        boolean previousBurst = CaptureController.burst;
        try (MockedStatic<PhotonCamera> app = mockStatic(PhotonCamera.class)) {
            app.when(() -> PhotonCamera.getStringStatic(anyInt())).thenAnswer(
                    call -> RuntimeEnvironment.getApplication().getString(call.getArgument(0)));
            try (MockedStatic<PreferenceKeys> preferences = mockStatic(PreferenceKeys.class)) {
                Settings settings = new Settings();
                settings.selectedMode = mode;
                app.when(PhotonCamera::getSettings).thenReturn(settings);
                preferences.when(PreferenceKeys::getAfMode).thenReturn(
                        mode == CameraMode.PHOTO ? afMode : CaptureRequest.CONTROL_AF_MODE_AUTO);
                preferences.when(PreferenceKeys::getAeMode).thenReturn(CaptureRequest.CONTROL_AE_MODE_ON);
                CameraCharacteristics characteristics = mock(CameraCharacteristics.class);
                when(characteristics.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES))
                        .thenReturn(new int[]{1, 3, 4});
                when(characteristics.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES))
                        .thenReturn(new int[]{1});
                when(characteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF)).thenReturn(1);
                when(characteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE)).thenReturn(1);
                when(characteristics.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE)).thenReturn(10f);
                CaptureController.mCameraCharacteristics = characteristics;
                CaptureController.burst = false;
                CaptureController controller = mock(CaptureController.class);
                when(controller.getPreviewRequestLock()).thenReturn(new Object());
                TouchFocus focus = new TouchFocus(controller, mock(View.class), null, mock(View.class));
                CaptureRequest.Builder request = Shadow.newInstanceOf(CaptureRequest.Builder.class);
                ReflectionHelpers.setField(request, "mRequest", Shadow.newInstanceOf(CaptureRequest.class));
                SubjectFocusPolicyTest.BuilderShadow builder = Shadow.extract(request);
                builder.values = new HashMap<>();
                builder.values.put(CaptureRequest.CONTROL_AF_MODE.getName(), afMode);
                builder.values.put(CaptureRequest.CONTROL_AE_MODE.getName(), 1);
                controller.mPreviewRequestBuilder = request;
                List<Integer> submittedTriggers = new ArrayList<>();
                doAnswer(call -> {
                    submittedTriggers.add(request.get(CaptureRequest.CONTROL_AF_TRIGGER));
                    return null;
                }).when(controller).rebuildPreviewBuilderOneShot();
                MeteringRectangle region = new MeteringRectangle(new Rect(100, 200, 400, 500), 122);
                ReflectionHelpers.callInstanceMethod(focus, "startFocusSequence",
                        ReflectionHelpers.ClassParameter.from(MeteringRectangle.class, region));
                assertTrue(focus.isTouchFocus);
                assertEquals(afMode, (int) request.get(CaptureRequest.CONTROL_AF_MODE));
                assertArrayEquals(new MeteringRectangle[]{region}, request.get(CaptureRequest.CONTROL_AF_REGIONS));
                assertArrayEquals(new MeteringRectangle[]{region}, request.get(CaptureRequest.CONTROL_AE_REGIONS));
                assertFalse(builder.writes.contains(CaptureRequest.CONTROL_AWB_REGIONS.getName()));
                assertEquals(List.of(CaptureRequest.CONTROL_AF_TRIGGER_CANCEL), submittedTriggers);
                assertEquals(CaptureRequest.CONTROL_AF_TRIGGER_IDLE,
                        (int) request.get(CaptureRequest.CONTROL_AF_TRIGGER));
                assertEquals(locks ? 1 : 0, (int) ReflectionHelpers.getField(focus, "seqState"));
                verify(controller).rebuildPreviewBuilder();
                focus.clearFocusOwnership();
            }
        } finally {
            CaptureController.mCameraCharacteristics = previous;
            CaptureController.burst = previousBurst;
        }
    }
}
