package com.particlesdevs.photoncamera.ui.camera;

import android.view.View;
import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.api.LogicalCameraResolver;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

public class VideoLensDispatcherTest {
    private MockedStatic<PhotonCamera> app;
    private MockedStatic<PreferenceKeys> preferences;
    private MockedStatic<LogicalCameraResolver> logical;
    private CameraFragment fragment;
    private CaptureController capture;
    private CameraUIController controller;

    @Before public void setup() throws Exception {
        app = mockStatic(PhotonCamera.class);
        app.when(() -> PhotonCamera.getStringStatic(anyInt()))
                .thenAnswer(call -> "resource-" + call.getArgument(0));
        initialisePreferenceKeyValues();
        preferences = mockStatic(PreferenceKeys.class);
        logical = mockStatic(LogicalCameraResolver.class);
        preferences.when(PreferenceKeys::getCameraID).thenReturn("0-2");
        fragment = mock(CameraFragment.class);
        capture = mock(CaptureController.class);
        fragment.captureController = capture;
        controller = new CameraUIController(fragment);
    }

    private static void initialisePreferenceKeyValues() throws Exception {
        java.lang.reflect.Field value =
                PreferenceKeys.Key.class.getDeclaredField("mValue");
        value.setAccessible(true);
        for (PreferenceKeys.Key key : PreferenceKeys.Key.values()) {
            if (key.mValue == null) value.set(key, "preference-" + key.ordinal());
        }
    }

    @After public void close() {
        if (logical != null) logical.close();
        if (preferences != null) preferences.close();
        if (app != null) app.close();
    }

    @Test public void rejectedAuxSelectionCannotMutateSavedLensOrRestart() {
        controller.onAuxButtonClicked("0-3");
        preferences.verify(() -> PreferenceKeys.setCameraID(anyString()), never());
        verify(capture, never()).restartCamera();
        verify(capture, never()).zoomToLogicalMember(anyString());
    }

    @Test public void rejectedFlipStopsBeforeAnimationOrPreferenceMutation() {
        View flip = mock(View.class);
        when(flip.getId()).thenReturn(R.id.flip_camera_button);
        when(fragment.cycler("0-2")).thenReturn("front");
        controller.onClick(flip);
        verify(capture).allowCameraChange("front");
        verify(flip, never()).animate();
        verify(capture, never()).restartCamera();
        preferences.verify(() -> PreferenceKeys.setCameraID(anyString()), never());
    }

    @Test public void rejectedLogicalMemberStopsBeforeSeamlessDispatch() {
        logical.when(() -> LogicalCameraResolver.isMemberId("0#3")).thenReturn(true);
        when(capture.isVideoLogicalActive()).thenReturn(true);
        controller.onAuxButtonClicked("0#3");
        verify(capture, never()).zoomToLogicalMember(anyString());
        preferences.verify(() -> PreferenceKeys.setCameraID(anyString()), never());
    }

    @Test public void modeChangeDuringOwnedCloseRetainsPickerAndSavedMode() throws Exception {
        when(capture.hasOwnedVideoAttempt()).thenReturn(true);
        int video = com.particlesdevs.photoncamera.api.CameraMode.VIDEO.ordinal();
        preferences.when(PreferenceKeys::getCameraModeOrdinal).thenReturn(video);
        CameraUIViewImpl view = mock(CameraUIViewImpl.class, CALLS_REAL_METHODS);
        java.lang.reflect.Field fragmentField = CameraUIViewImpl.class.getDeclaredField("cameraFragment");
        fragmentField.setAccessible(true);
        fragmentField.set(view, fragment);
        com.particlesdevs.photoncamera.ui.camera.views.modeswitcher.wefika.horizontalpicker.HorizontalPicker picker =
                mock(com.particlesdevs.photoncamera.ui.camera.views.modeswitcher.wefika.horizontalpicker.HorizontalPicker.class);
        java.lang.reflect.Field pickerField = CameraUIViewImpl.class.getDeclaredField("mModePicker");
        pickerField.setAccessible(true);
        pickerField.set(view, picker);
        java.lang.reflect.Field quickModesField =
                CameraUIViewImpl.class.getDeclaredField("mQuickModes");
        quickModesField.setAccessible(true);
        quickModesField.set(view,
                QuickModeOrder.load("v1:PHOTO,VIDEO",
                        com.particlesdevs.photoncamera.api.CameraMode.VIDEO));
        java.lang.reflect.Field lastPhotoField =
                CameraUIViewImpl.class.getDeclaredField("mLastPhotoMode");
        lastPhotoField.setAccessible(true);
        lastPhotoField.set(view, com.particlesdevs.photoncamera.api.CameraMode.PHOTO);
        java.lang.reflect.Field lastVideoField =
                CameraUIViewImpl.class.getDeclaredField("mLastVideoMode");
        lastVideoField.setAccessible(true);
        lastVideoField.set(view, com.particlesdevs.photoncamera.api.CameraMode.VIDEO);
        view.selectQuickMode(0);
        verify(picker).setSelectedItem(1);
        preferences.verify(() -> PreferenceKeys.setCameraModeOrdinal(anyInt()), never());
        verify(capture, never()).restartCamera();
    }

    @Test public void acceptedUnknownPhysicalLensUsesExistingDispatch() {
        when(capture.allowCameraChange("0-3")).thenReturn(true);
        controller.onAuxButtonClicked("0-3");
        preferences.verify(() -> PreferenceKeys.setCameraID("0-3"));
        verify(capture).restartCamera();
    }

    @Test public void acceptedLogicalMemberUsesExistingSeamlessPathWithoutReopen() {
        when(capture.allowCameraChange("0#3")).thenReturn(true);
        when(capture.isVideoLogicalActive()).thenReturn(true);
        logical.when(() -> LogicalCameraResolver.isMemberId("0#3")).thenReturn(true);
        controller.onAuxButtonClicked("0#3");
        verify(capture).zoomToLogicalMember("0#3");
        verify(capture, never()).restartCamera();
        preferences.verify(() -> PreferenceKeys.setCameraID(anyString()), never());
    }
}
