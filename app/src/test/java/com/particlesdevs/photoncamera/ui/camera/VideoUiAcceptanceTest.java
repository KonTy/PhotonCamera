package com.particlesdevs.photoncamera.ui.camera;

import android.view.View;
import android.widget.ImageButton;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.capture.CaptureController;

import org.junit.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class VideoUiAcceptanceTest {
    @Test public void rejectedVideoStartDoesNotShowRecording() {
        checkStart(false);
    }

    @Test public void acceptedVideoStartShowsPendingRecording() {
        checkStart(true);
    }

    @Test public void olderQueuedStopCannotResetANewerRecordingVisual() throws Exception {
        checkQueuedState(false);
    }

    @Test public void queuedVideoVisualCannotReactivatePhotoShutter() throws Exception {
        checkQueuedState(true);
    }

    private void checkQueuedState(boolean switchMode) throws Exception {
        Settings settings = mock(Settings.class);
        settings.selectedMode = CameraMode.VIDEO;
        CameraUIViewImpl ui = mock(CameraUIViewImpl.class, CALLS_REAL_METHODS);
        ImageButton button = mock(ImageButton.class);
        set(ui, "mShutterButton", button);
        set(ui, "cameraFragment", mock(CameraFragment.class));
        List<Runnable> queue = new ArrayList<>();
        when(button.post(any())).thenAnswer(call -> {
            queue.add(call.getArgument(0));
            return true;
        });
        try (MockedStatic<PhotonCamera> app = mockStatic(PhotonCamera.class)) {
            app.when(PhotonCamera::getSettings).thenReturn(settings);
            ui.setShutterRecording(false);
            if (switchMode) {
                settings.selectedMode = CameraMode.PHOTO;
                queue.get(0).run();
                verify(button, never()).setActivated(anyBoolean());
                verify(button, never()).setClickable(anyBoolean());
                verify(button, never()).setContentDescription(any());
            } else {
                ui.setShutterRecording(true);
                queue.get(0).run();
                verify(button, never()).setActivated(anyBoolean());
                queue.get(1).run();
                verify(button).setActivated(false);
                verify(button).setClickable(true);
            }
        }
    }

    private void set(Object owner, String name, Object value) throws Exception {
        Field field = CameraUIViewImpl.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(owner, value);
    }

    private void checkStart(boolean accepted) {
        Settings settings = mock(Settings.class);
        settings.selectedMode = CameraMode.VIDEO;
        CameraFragment fragment = mock(CameraFragment.class);
        CaptureController capture = mock(CaptureController.class);
        fragment.captureController = capture;
        when(capture.VideoStart()).thenReturn(accepted);
        CameraUIView ui = mock(CameraUIView.class);
        when(fragment.getCameraUIView()).thenReturn(ui);
        View shutter = mock(View.class);
        when(shutter.getId()).thenReturn(R.id.shutter_button);
        try (MockedStatic<PhotonCamera> app = mockStatic(PhotonCamera.class)) {
            app.when(PhotonCamera::getSettings).thenReturn(settings);
            new CameraUIController(fragment).onClick(shutter);
        }
        verify(shutter).setActivated(!accepted);
        verify(ui).setShutterRecording(accepted);
        verify(ui, never()).setShutterRecording(!accepted);
    }
}
