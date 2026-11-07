package com.particlesdevs.photoncamera.capture;

import android.app.Activity;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraDevice;
import android.media.MediaRecorder;
import android.os.Handler;

import com.particlesdevs.photoncamera.api.CameraEventsListener;
import com.particlesdevs.photoncamera.api.CameraManager2;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.settings.SensorConfigInjector;
import com.particlesdevs.photoncamera.ui.camera.views.viewfinder.GLPreview;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

import java.io.File;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class VideoRecordingOwnershipTest {
    private MockedStatic<PhotonCamera> app;
    private MockedStatic<PreferenceKeys> preferences;
    private MockedConstruction<CameraManager2> managers;
    private CaptureController controller;
    private CameraEventsListener events;
    private CameraDevice device;
    private CameraCaptureSession session;
    private MediaRecorder recorder;
    private File output;
    private Object attempt;
    private Class<?> attemptType;

    @Before public void setUp() throws Exception {
        app = mockStatic(PhotonCamera.class);
        preferences = mockStatic(PreferenceKeys.class);
        app.when(() -> PhotonCamera.getInstance(any())).thenReturn(mock(PhotonCamera.class));
        Settings settings = mock(Settings.class);
        settings.selectedMode = CameraMode.VIDEO;
        app.when(PhotonCamera::getSettings).thenReturn(settings);
        managers = mockConstruction(CameraManager2.class, (manager, context) ->
                when(manager.getCameraIdList()).thenReturn(new String[0]));
        Activity activity = mock(Activity.class);
        doAnswer(call -> { ((Runnable) call.getArgument(0)).run(); return null; })
                .when(activity).runOnUiThread(any());
        events = mock(CameraEventsListener.class);
        controller = new CaptureController(activity, mock(ExecutorService.class), events);
        device = mock(CameraDevice.class);
        session = mock(CameraCaptureSession.class);
        recorder = mock(MediaRecorder.class);
        output = mock(File.class);
        Class<?> inputType = Class.forName(CaptureController.class.getName() + "$VideoInput");
        attemptType = Class.forName(CaptureController.class.getName() + "$VideoAttempt");
        Constructor<?> constructor = attemptType.getDeclaredConstructor(
                int.class, int.class, CameraDevice.class, inputType, MediaRecorder.class);
        constructor.setAccessible(true);
        attempt = constructor.newInstance(1, 0, device, mock(inputType), recorder);
        set(attempt, "output", output);
        set(controller, "mVideoAttempt", attempt);
        set(controller, "mCameraDevice", device);
        ((AtomicInteger) get(controller, "mVideoGeneration")).set(1);
        controller.mIsRecordingVideo = true;
    }

    @After public void tearDown() {
        managers.close();
        preferences.close();
        app.close();
    }

    @Test public void displayRotationKeepsOwnedEncodedAttemptAndDoesNotRewriteRecorderOrientation() throws Exception {
        set(controller, "isCameraResumed", true);
        Activity activity = (Activity) get(controller, "activity");
        android.view.WindowManager windows = mock(android.view.WindowManager.class);
        android.view.Display display = mock(android.view.Display.class);
        when(activity.getWindowManager()).thenReturn(windows);
        when(windows.getDefaultDisplay()).thenReturn(display);
        GLPreview preview = mock(GLPreview.class);
        set(controller, "mTextureView", preview);
        controller.cameraRotation = 90;
        for (int rotation : new int[]{1, 3, 0}) {
            when(display.getRotation()).thenReturn(rotation);
            controller.onDisplayRotationChanged();
            verify(preview).setDisplayOrientation((Integer) get(controller, "mSensorOrientation"), rotation);
            assertSame(attempt, get(controller, "mVideoAttempt"));
            assertTrue(controller.mIsRecordingVideo);
            assertEquals(90, controller.cameraRotation);
        }
        verifyNoInteractions(device, session, recorder, output);
    }

    @Test public void noEstablishedSessionNeedsNoInventedCloseAcknowledgement() throws Exception {
        invoke("finishVideoLocked", new Class<?>[]{attemptType, boolean.class, String.class},
                attempt, false, "prepare failed");
        verify(recorder).release();
        verify(recorder, never()).stop();
        verify(output, never()).delete();
        assertNull(get(controller, "mVideoAttempt"));
        assertFalse(controller.mIsRecordingVideo);
        verify(events).onVideoRecordingStopped();
    }

    @Test public void missingPreviewSurfaceRejectsRecordingAndUnwindsUi() throws Exception {
        GLPreview preview = mock(GLPreview.class);
        set(controller, "mTextureView", preview);
        List<Runnable> mainTasks = new ArrayList<>();
        Handler main = mock(Handler.class);
        doAnswer(call -> {
            assertTrue(Thread.holdsLock(controller.getPreviewRequestLock()));
            mainTasks.add(call.getArgument(0));
            return true;
        }).when(main).post(any(Runnable.class));
        set(controller, "mMainHandler", main);
        try (MockedStatic<SensorConfigInjector> injector = mockStatic(SensorConfigInjector.class)) {
            controller.createCameraPreviewSession(false);
        }
        assertEquals(1, mainTasks.size());
        assertFalse(Thread.holdsLock(controller.getPreviewRequestLock()));
        mainTasks.get(0).run();
        verify(preview).getActiveSurfaceTexture();
        verify(preview).getSurfaceTexture();
        verify(recorder).release();
        verify(recorder, never()).start();
        verify(device, never()).createCaptureSession(
                any(android.hardware.camera2.params.SessionConfiguration.class));
        verify(events).onVideoRecordingStopped();
        assertNull(get(controller, "mVideoAttempt"));
        assertFalse(controller.mIsRecordingVideo);
    }

    @Test public void establishedSessionMustActuallyCloseBeforeRecorderStopRelease() throws Exception {
        set(attempt, "session", session);
        set(attempt, "started", true);
        controller.VideoEnd();
        verify(session).stopRepeating();
        verify(session).close();
        verify(recorder, never()).stop();
        verify(recorder, never()).release();
        invoke("onVideoSessionClosed", new Class<?>[]{attemptType, CameraCaptureSession.class},
                attempt, session);
        verify(recorder).stop();
        verify(recorder).release();
        verify(output, never()).delete();
        verify(events, times(1)).onVideoRecordingStopped();
    }

    @Test public void pendingConfigureRetainsResourcesUntilARealDeviceClose() throws Exception {
        set(attempt, "configurationPending", true);
        controller.VideoEnd();
        verify(recorder, never()).release();
        Method factory = CaptureController.class.getDeclaredMethod("makeStateCallback", int.class);
        factory.setAccessible(true);
        CameraDevice.StateCallback callback =
                (CameraDevice.StateCallback) factory.invoke(controller, 0);
        callback.onClosed(device);
        verify(recorder).release();
        verify(output, never()).delete();
        assertNull(get(controller, "mVideoAttempt"));
    }

    @Test public void qualificationRequestedStopPreservesFinalizationAcrossOwnedDeviceClose() throws Exception {
        set(get(attempt, "input"), "qualification", true);
        set(attempt, "closing", true);
        set(attempt, "successful", true);
        set(attempt, "started", true);
        Method factory = CaptureController.class.getDeclaredMethod("makeStateCallback", int.class);
        factory.setAccessible(true);
        ((CameraDevice.StateCallback) factory.invoke(controller, 0)).onClosed(device);
        verify(recorder).stop();
        verify(recorder).release();
        assertTrue((Boolean) get(attempt, "successful"));
        verify(events).onRequestTriggerMediaScanner(any());
        verify(output, never()).delete();
    }

    @Test public void qualificationAbortCannotBecomeSuccessAtDeviceClose() throws Exception {
        set(get(attempt, "input"), "qualification", true);
        set(attempt, "closing", true);
        set(attempt, "successful", false);
        set(attempt, "started", true);
        Method factory = CaptureController.class.getDeclaredMethod("makeStateCallback", int.class);
        factory.setAccessible(true);
        ((CameraDevice.StateCallback) factory.invoke(controller, 0)).onClosed(device);
        verify(recorder).stop();
        verify(recorder).release();
        assertFalse((Boolean) get(attempt, "successful"));
        verify(events, never()).onRequestTriggerMediaScanner(any());
    }

    @Test public void ordinaryUnexpectedDeviceCloseStillRejectsFinalization() throws Exception {
        set(attempt, "closing", true);
        set(attempt, "successful", true);
        set(attempt, "started", true);
        Method factory = CaptureController.class.getDeclaredMethod("makeStateCallback", int.class);
        factory.setAccessible(true);
        ((CameraDevice.StateCallback) factory.invoke(controller, 0)).onClosed(device);
        assertFalse((Boolean) get(attempt, "successful"));
        verify(events, never()).onRequestTriggerMediaScanner(any());
    }

    @Test public void staleCloseCannotReleaseCurrentAttemptOrTouchMedia() throws Exception {
        set(attempt, "session", session);
        invoke("onVideoSessionClosed", new Class<?>[]{attemptType, CameraCaptureSession.class},
                attempt, mock(CameraCaptureSession.class));
        verifyNoInteractions(recorder);
        verify(output, never()).delete();
        assertSame(attempt, get(controller, "mVideoAttempt"));
    }

    @Test public void failedStopPreservesMediaAndDoesNotScanSuccess() throws Exception {
        set(attempt, "session", session);
        set(attempt, "started", true);
        doThrow(new IllegalStateException("test stop failure")).when(recorder).stop();
        controller.VideoEnd();
        invoke("onVideoSessionClosed", new Class<?>[]{attemptType, CameraCaptureSession.class},
                attempt, session);
        verify(recorder).release();
        verify(output, never()).delete();
        verify(events, never()).onRequestTriggerMediaScanner(any());
    }

    @Test public void generationChangeRejectsStaleStartOwnership() throws Exception {
        assertTrue((Boolean) invoke("ownsVideoLocked", new Class<?>[]{attemptType}, attempt));
        ((AtomicInteger) get(controller, "mVideoGeneration")).incrementAndGet();
        assertFalse((Boolean) invoke("ownsVideoLocked", new Class<?>[]{attemptType}, attempt));
    }

    @Test public void repeatStopDoesNotDuplicateUiOrReleaseBeforeClose() throws Exception {
        set(attempt, "session", session);
        controller.VideoEnd();
        controller.VideoEnd();
        verify(session, times(1)).close();
        verify(events, times(1)).onVideoRecordingStopped();
        verify(recorder, never()).release();
    }

    @Test public void recordOnlyHdrRestoresPreviewOnlyAfterOwnedCloseStopAndRelease() throws Exception {
        controller = spy(controller);
        doNothing().when(controller).createCameraPreviewSession(false);
        set(controller, "isCameraResumed", true);
        set(get(attempt, "input"), "lab", true);
        set(get(attempt, "input"), "labRequest",
                new com.particlesdevs.photoncamera.processing.encoder.VideoLab.Request(
                        "7680x4320", "30", "50", "hlg10", true, true));
        android.view.Surface recorderSurface = mock(android.view.Surface.class);
        set(attempt, "recorderSurface", recorderSurface);
        set(attempt, "session", session);
        set(attempt, "started", true);
        controller.VideoEnd();
        verify(controller, never()).createCameraPreviewSession(false);
        verify(recorderSurface, never()).release();
        invoke("onVideoSessionClosed", new Class<?>[]{attemptType, CameraCaptureSession.class},
                attempt, session);
        org.mockito.InOrder order = inOrder(recorder, recorderSurface, controller);
        order.verify(recorder).stop();
        order.verify(recorder).release();
        order.verify(recorderSurface).release();
        order.verify(controller).createCameraPreviewSession(false);
        verify(output, never()).delete();
    }

    @Test public void recordOnlyCleanupFailureDoesNotRestorePreviewOrDeleteMedia() throws Exception {
        controller = spy(controller);
        doNothing().when(controller).createCameraPreviewSession(false);
        set(controller, "isCameraResumed", true);
        set(get(attempt, "input"), "lab", true);
        set(get(attempt, "input"), "labRequest",
                new com.particlesdevs.photoncamera.processing.encoder.VideoLab.Request(
                        "7680x4320", "30", "50", "hdr10", true, true));
        android.view.Surface recorderSurface = mock(android.view.Surface.class);
        doThrow(new IllegalStateException("test release failure")).when(recorderSurface).release();
        set(attempt, "recorderSurface", recorderSurface);
        invoke("finishVideoLocked", new Class<?>[]{attemptType, boolean.class, String.class},
                attempt, false, "HDR rejected");
        verify(recorder).release();
        verify(controller, never()).createCameraPreviewSession(false);
        verify(output, never()).delete();
        verify(events, never()).onRequestTriggerMediaScanner(any());
        assertTrue((Boolean) get(attempt, "cleanupFailed"));
    }

    @Test public void everyOwnedPhaseBlocksLensChangesEvenWhenRecordingUiIsOff() throws Exception {
        controller.mIsRecordingVideo = false;
        int token = ((AtomicInteger) get(controller, "openToken")).get();
        for (String phase : new String[]{"configurationPending", "prepared", "started", "closing", "cleanupFailed"}) {
            set(attempt, phase, true);
            assertTrue(controller.hasOwnedVideoAttempt());
            assertFalse(controller.allowCameraChange("0-3"));
            invoke("enqueueLensSwitch", new Class<?>[]{String.class, boolean.class}, "0-3", false);
            controller.zoomToLogicalMember("0#3");
            controller.openCamera(640, 480);
            set(attempt, phase, false);
        }
        verifyNoInteractions(recorder);
        verify(device, never()).close();
        assertEquals(token, ((AtomicInteger) get(controller, "openToken")).get());
        preferences.verify(() -> PreferenceKeys.setCameraID(anyString()), never());
    }

    @Test public void ownedCrossLensZoomCannotChangeInternalLensBeforeDispatch() throws Exception {
        controller = spy(controller);
        doReturn(false).when(controller).isVideoLogicalActive();
        ZoomController zoom = (ZoomController) get(controller, "zoomController");
        zoom.setLenses(java.util.Arrays.asList(new ZoomController.LensEntry("uw", .6f, 3f),
                new ZoomController.LensEntry("main", 1f, 8f)));
        zoom.setActiveLens("main");
        set(attempt, "closing", true);
        controller.mIsRecordingVideo = false;
        controller.setZoom(.6f, .1f, .2f, false);
        assertEquals("main", zoom.getActiveLensId());
        assertEquals(1f, zoom.getZoomRatio(), .0001f);
        verify(device, never()).close();
        verifyNoInteractions(recorder);
        preferences.verify(() -> PreferenceKeys.setCameraID(anyString()), never());
    }

    @Test public void actualConfigureFailureWaitsForOwnedFailedSessionCloseBeforeRelease() throws Exception {
        set(attempt, "configurationPending", true);
        when(session.getDevice()).thenReturn(device);
        invoke("onVideoConfigureFailed", new Class<?>[]{attemptType, CameraCaptureSession.class}, attempt, session);
        verify(session).close();
        verify(recorder, never()).release();
        assertTrue(controller.hasOwnedVideoAttempt());
        assertFalse(controller.mIsRecordingVideo);
        invoke("onVideoSessionClosed", new Class<?>[]{attemptType, CameraCaptureSession.class}, attempt, session);
        verify(recorder).release();
        verify(output, never()).delete();
        assertFalse(controller.hasOwnedVideoAttempt());
    }

    @Test public void foreignConfigureFailureCannotAcknowledgePendingCurrentConfiguration() throws Exception {
        set(attempt, "configurationPending", true);
        CameraCaptureSession foreign = mock(CameraCaptureSession.class);
        when(foreign.getDevice()).thenReturn(mock(CameraDevice.class));
        invoke("onVideoConfigureFailed", new Class<?>[]{attemptType, CameraCaptureSession.class}, attempt, foreign);
        verify(foreign).close();
        verifyNoInteractions(recorder);
        assertTrue((Boolean) get(attempt, "configurationPending"));
        assertSame(attempt, get(controller, "mVideoAttempt"));
    }

    @Test public void cancelledConfigureFailureClosesButIsNotCachedAsUnsupportedMode() throws Exception {
        set(attempt, "configurationPending", true);
        VideoRouteGuard.Key key = new VideoRouteGuard.Key("0", "2", "0-2",
                java.util.Collections.singletonMap("fps", "30"));
        set(attempt, "routeKey", key);
        when(session.getDevice()).thenReturn(device);
        controller.VideoEnd();
        invoke("onVideoConfigureFailed", new Class<?>[]{attemptType, CameraCaptureSession.class}, attempt, session);
        verify(session).close();
        verify(recorder, never()).release();
        assertNull(((VideoRouteGuard) get(controller, "videoRouteGuard")).rejection(key));
        invoke("onVideoSessionClosed", new Class<?>[]{attemptType, CameraCaptureSession.class}, attempt, session);
        verify(recorder).release();
        verify(output, never()).delete();
    }

    @Test public void queuedLensCyclePreventsRecorderConstructionOnOldDevice() throws Exception {
        set(controller, "mVideoAttempt", null);
        controller.mIsRecordingVideo = false;
        LensSwitchScheduler scheduler = (LensSwitchScheduler) get(controller, "lensSwitchScheduler");
        scheduler.request("0-3", false);
        try (MockedConstruction<MediaRecorder> newRecorders = mockConstruction(MediaRecorder.class)) {
            assertFalse(controller.VideoStart());
            assertTrue(newRecorders.constructed().isEmpty());
        }
    }

    @Test public void exactCachedRouteRejectsSwitchButUnknownLensOrChangedFpsDoesNot() throws Exception {
        set(controller, "mVideoAttempt", null);
        controller.mIsRecordingVideo = false;
        controller = spy(controller);
        doReturn(false).when(controller).isVideoLogicalActive();
        com.particlesdevs.photoncamera.settings.SettingsManager manager =
                mock(com.particlesdevs.photoncamera.settings.SettingsManager.class);
        android.content.SharedPreferences prefs = mock(android.content.SharedPreferences.class);
        java.util.Map<String, Object> settings = new java.util.HashMap<>();
        settings.put("lab_fps", "60");
        settings.put("advertised_size_rate", false);
        when(manager.getDefaultPreferences()).thenReturn(prefs);
        when(prefs.getAll()).thenAnswer(call -> new java.util.HashMap<>(settings));
        app.when(PhotonCamera::getSettingsManagerStatic).thenReturn(manager);
        assertTrue(controller.allowCameraChange("0-2"));
        VideoRouteGuard guard = (VideoRouteGuard) get(controller, "videoRouteGuard");
        guard.recordRejected(new VideoRouteGuard.Key("0", "2", "0-2", settings), "session rejected");
        assertFalse(controller.allowCameraChange("0-2"));
        assertTrue(controller.allowCameraChange("0-3"));
        settings.put("lab_fps", "500");
        assertTrue(controller.allowCameraChange("0-2"));
        verifyNoInteractions(recorder);
        preferences.verify(() -> PreferenceKeys.setCameraID(anyString()), never());
    }

    private Object invoke(String name, Class<?>[] types, Object... args) throws Exception {
        Method method = CaptureController.class.getDeclaredMethod(name, types);
        method.setAccessible(true);
        return method.invoke(controller, args);
    }

    private static void set(Object owner, String name, Object value) throws Exception {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(owner, value);
    }

    private static Object get(Object owner, String name) throws Exception {
        Field field = owner.getClass().getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }
}
