package com.particlesdevs.photoncamera.capture;

import android.app.Activity;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CaptureRequest;
import android.os.Handler;

import com.particlesdevs.photoncamera.api.CameraEventsListener;
import com.particlesdevs.photoncamera.api.CameraManager2;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.app.PhotonCamera;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.util.concurrent.ExecutorService;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class SavedModeRecallControllerTest {
    private MockedStatic<PhotonCamera> app;
    private MockedConstruction<CameraManager2> managers;
    private Settings settings;
    private CameraEventsListener events;
    private CaptureController controller;

    @Before public void setUp() throws Exception {
        app = mockStatic(PhotonCamera.class);
        settings = mock(Settings.class);
        settings.selectedMode = CameraMode.PHOTO;
        settings.mCameraID = "2";
        app.when(PhotonCamera::getSettings).thenReturn(settings);
        app.when(() -> PhotonCamera.getStringStatic(anyInt())).thenAnswer(call ->
                "preference-" + call.getArgument(0));
        app.when(() -> PhotonCamera.getInstance(any())).thenReturn(mock(PhotonCamera.class));
        managers = mockConstruction(CameraManager2.class, (manager, context) ->
                when(manager.getCameraIdList()).thenReturn(new String[0]));
        events = mock(CameraEventsListener.class);
        controller = new CaptureController(mock(Activity.class), mock(ExecutorService.class), events);
        Handler main = mock(Handler.class);
        when(main.post(any())).thenAnswer(call -> {
            ((Runnable) call.getArgument(0)).run();
            return true;
        });
        set(controller, "mMainHandler", main);
        set(controller, "isCameraResumed", true);
        set(controller, "mSubjectClosing", false);
        controller.mCameraDevice = mock(CameraDevice.class);
        controller.mPreviewRequestBuilder = mock(CaptureRequest.Builder.class);
        set(controller, "mCaptureSession", mock(CameraCaptureSession.class));
        CaptureController.isProcessing = false;
        CaptureController.burst = false;
    }

    @After public void tearDown() {
        managers.close();
        app.close();
        CaptureController.isProcessing = false;
        CaptureController.burst = false;
    }

    @Test public void pendingRecallReservesCaptureAndOnlyItsTargetRoute() {
        long ticket = controller.beginSavedModeRecall("2", CameraMode.PHOTO);
        assertTrue(controller.isSavedModeRecallPending());
        assertFalse(controller.canEditCaptureConfiguration());
        assertTrue(controller.allowCameraChange("2"));
        controller.takePicture();
        verify(events).onProcessingError("Saved mode is still being applied");
        assertTrue(controller.canApplySavedModeRecall(ticket));
        boolean[] applied = {false};
        controller.applySavedModeRecall(ticket, () -> {
            assertTrue(controller.canEditCaptureConfiguration());
            applied[0] = true;
        });
        assertTrue(applied[0]);
        assertTrue(controller.completeSavedModeRecall(ticket));
        assertFalse(controller.isSavedModeRecallPending());
    }

    @Test public void guardedProviderRouteCannotReserveSavedRecallOwnership() {
        try (MockedStatic<CameraProviderRouteGuard> routes =
                     mockStatic(CameraProviderRouteGuard.class)) {
            routes.when(() -> CameraProviderRouteGuard.hasKnownProviderFailure(
                            any(), eq("2"))).thenReturn(true);

            assertThrows(IllegalArgumentException.class,
                    () -> controller.beginSavedModeRecall("2", CameraMode.PHOTO));
            assertFalse(controller.isSavedModeRecallPending());
            assertTrue(controller.canEditCaptureConfiguration());
            verify(events, never()).onSavedModeRecallCancelled(
                    anyLong(), anyString());
        }
    }

    @Test public void modeAndRouteMismatchCannotCompleteRecall() {
        long ticket = controller.beginSavedModeRecall("2", CameraMode.PHOTO);
        settings.selectedMode = CameraMode.VIDEO;
        assertFalse(controller.canApplySavedModeRecall(ticket));
        assertFalse(controller.completeSavedModeRecall(ticket));
        settings.selectedMode = CameraMode.PHOTO;
        settings.mCameraID = "3";
        assertFalse(controller.canApplySavedModeRecall(ticket));
        settings.mCameraID = "2";
        assertThrows(IllegalStateException.class,
                () -> controller.applySavedModeRecall(ticket - 1, () -> {}));
        assertFalse(controller.canApplySavedModeRecall(ticket - 1));
        assertTrue(controller.completeSavedModeRecall(ticket));
    }

    @Test public void cancelRejectsStaleCompletionAndReopensCaptureOwnership() {
        long ticket = controller.beginSavedModeRecall("2", CameraMode.PHOTO);
        assertTrue(controller.cancelSavedModeRecall(ticket));
        assertFalse(controller.completeSavedModeRecall(ticket));
        assertFalse(controller.isSavedModeRecallPending());
        assertTrue(controller.canEditCaptureConfiguration());
        assertTrue(controller.allowCameraChange("3"));
    }

    @Test public void conflictingNewCameraIntentCancelsRecallAndNotifiesUi() {
        long ticket = controller.beginSavedModeRecall("2", CameraMode.PHOTO);
        assertFalse(controller.allowCameraChange("3"));
        assertFalse(controller.isSavedModeRecallPending());
        assertFalse(controller.completeSavedModeRecall(ticket));
        verify(events).onSavedModeRecallCancelled(ticket, "different camera intent");
    }

    private static void set(Object owner, String name, Object value) throws Exception {
        Field field = CaptureController.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(owner, value);
    }
}
