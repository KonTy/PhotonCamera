package com.particlesdevs.photoncamera.ui.camera;

import android.view.View;
import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.api.LogicalCameraResolver;
import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

public class VideoLensDispatcherTest {
    private MockedStatic<PreferenceKeys> preferences;
    private MockedStatic<LogicalCameraResolver> logical;
    private CameraFragment fragment;
    private CaptureController capture;
    private CameraUIController controller;

    @Before public void setup() {
        preferences = mockStatic(PreferenceKeys.class);
        logical = mockStatic(LogicalCameraResolver.class);
        preferences.when(PreferenceKeys::getCameraID).thenReturn("0-2");
        fragment = mock(CameraFragment.class);
        capture = mock(CaptureController.class);
        fragment.captureController = capture;
        controller = new CameraUIController(fragment);
    }

    @After public void close() {
        logical.close();
        preferences.close();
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
        java.lang.reflect.Method change = CameraUIViewImpl.class.getDeclaredMethod("switchToMode",
                com.particlesdevs.photoncamera.api.CameraMode.class);
        change.setAccessible(true);
        change.invoke(view, com.particlesdevs.photoncamera.api.CameraMode.PHOTO);
        verify(picker).setSelectedItem(video);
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
