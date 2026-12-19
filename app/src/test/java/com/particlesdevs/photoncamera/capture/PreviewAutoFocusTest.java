package com.particlesdevs.photoncamera.capture;

import android.app.Activity;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.TotalCaptureResult;
import android.os.Handler;

import com.particlesdevs.photoncamera.api.CameraEventsListener;
import com.particlesdevs.photoncamera.api.CameraManager2;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.control.TouchFocus;
import com.particlesdevs.photoncamera.manual.ParamController;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;

import static android.hardware.camera2.CaptureRequest.*;
import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class PreviewAutoFocusTest {
    private MockedStatic<PhotonCamera> app;
    private MockedStatic<PreferenceKeys> preferences;
    private MockedConstruction<CameraManager2> managers;
    private CaptureController controller;
    private CaptureRequest.Builder builder;
    private CameraCaptureSession session;
    private Settings settings;
    private CameraEventsListener events;
    private final List<Integer> singles = new ArrayList<>();
    private final List<Integer> repeats = new ArrayList<>();
    private final Map<CaptureRequest, Integer> snapshots = new IdentityHashMap<>();
    private int lastWrite;

    @Before public void setUp() throws Exception {
        settings = mock(Settings.class);
        settings.selectedMode = CameraMode.PHOTO;
        app = mockStatic(PhotonCamera.class);
        app.when(PhotonCamera::getSettings).thenReturn(settings);
        PhotonCamera instance = mock(PhotonCamera.class);
        app.when(() -> PhotonCamera.getInstance(any())).thenReturn(instance);
        preferences = mockStatic(PreferenceKeys.class);
        preferences.when(PreferenceKeys::getAfMode).thenReturn(CONTROL_AF_MODE_AUTO);
        preferences.when(PreferenceKeys::getAeMode).thenReturn(CONTROL_AE_MODE_ON);
        managers = mockConstruction(CameraManager2.class, (manager, context) ->
                when(manager.getCameraIdList()).thenReturn(new String[0]));
        events = mock(CameraEventsListener.class);
        controller = new CaptureController(mock(Activity.class), mock(ExecutorService.class), events);
        builder = mock(CaptureRequest.Builder.class);
        session = mock(CameraCaptureSession.class);
        controller.mPreviewRequestBuilder = builder;
        setField(controller, "mCaptureSession", session);
        setField(controller, "mCameraAfModes", new int[]{CONTROL_AF_MODE_OFF,
                CONTROL_AF_MODE_AUTO, CONTROL_AF_MODE_CONTINUOUS_PICTURE,
                CONTROL_AF_MODE_CONTINUOUS_VIDEO});
        CaptureController.mCameraCharacteristics = null;
        CaptureController.burst = false;
        when(builder.get(any())).thenReturn(CONTROL_AF_MODE_AUTO);
        // Android's local-test jar has null metadata keys. Observe the last setter
        // at build time (AF trigger at these submission boundaries), not fake key identity.
        doAnswer(call -> {
            Object value = call.getArgument(1);
            if (value instanceof Integer) lastWrite = (Integer) value;
            return null;
        }).when(builder).set(any(), any());
        when(builder.build()).thenAnswer(call -> {
            CaptureRequest request = mock(CaptureRequest.class);
            snapshots.put(request, lastWrite);
            return request;
        });
        doAnswer(call -> {
            singles.add(snapshots.get(call.getArgument(0)));
            return 1;
        }).when(session).capture(any(), any(), any());
        doAnswer(call -> {
            repeats.add(snapshots.get(call.getArgument(0)));
            return 2;
        }).when(session).setRepeatingRequest(any(), any(), any());
    }

    @After public void tearDown() {
        CaptureController.burst = false;
        CaptureController.mCameraCharacteristics = null;
        managers.close();
        preferences.close();
        app.close();
    }

    private static void setField(Object owner, String name, Object value) throws Exception {
        Field field = CaptureController.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(owner, value);
    }

    private CameraCaptureSession.CaptureCallback callback() throws Exception {
        Field field = CaptureController.class.getDeclaredField("mCaptureCallback");
        field.setAccessible(true);
        return (CameraCaptureSession.CaptureCallback) field.get(controller);
    }

    private AtomicInteger recoveryAttempts() throws Exception {
        Field field = CaptureController.class.getDeclaredField("disconnectRecoveries");
        field.setAccessible(true);
        return (AtomicInteger) field.get(controller);
    }

    private void ownRecoveryPreview() throws Exception {
        setField(controller, "isCameraResumed", true);
        setField(controller, "mSubjectClosing", false);
        setField(controller, "mSubjectSessionToken", 0);
        controller.mCameraDevice = mock(CameraDevice.class);
        when(session.getDevice()).thenReturn(controller.mCameraDevice);
        controller.mPreviewInputRequest = mock(CaptureRequest.class);
        recoveryAttempts().set(3);
    }

    private TotalCaptureResult recoveryFrame(Long timestamp) {
        TotalCaptureResult result = mock(TotalCaptureResult.class);
        when(result.get(any())).thenAnswer(call -> readOf("SENSOR_TIMESTAMP", timestamp));
        return result;
    }

    /**
     * Local-test metadata keys are all null, so identify the key being read from the
     * production source line that issued the read instead of from a fragile read index.
     */
    static Object readOf(String key, Object value) throws Exception {
        for (StackTraceElement frame : new Throwable().getStackTrace()) {
            if (!frame.getClassName().startsWith(CaptureController.class.getName())) continue;
            java.nio.file.Path source = java.nio.file.Paths.get(
                    "src/main/java/com/particlesdevs/photoncamera/capture/CaptureController.java");
            String line = java.nio.file.Files.readAllLines(source).get(frame.getLineNumber() - 1);
            if (line.contains("result.get(")) return line.contains("CaptureResult." + key) ? value : null;
        }
        return null;
    }

    @Test public void configuringWithoutFramesDoesNotResetRecoveryBudget() throws Exception {
        Handler handler = mock(Handler.class);
        when(handler.post(any())).thenAnswer(call -> {
            ((Runnable) call.getArgument(0)).run();
            return true;
        });
        setField(controller, "mMainHandler", handler);
        recoveryAttempts().set(3);
        controller.onPreviewConfigured(0);
        assertEquals(3, recoveryAttempts().get());
        verify(events).onPreviewSessionReady();
    }

    @Test public void openingWithoutFramesDoesNotResetRecoveryBudget() throws Exception {
        CaptureController owner = spy(controller);
        doNothing().when(owner).createCameraPreviewSession(false);
        setField(owner, "isCameraResumed", true);
        recoveryAttempts().set(3);
        Method factory = CaptureController.class.getDeclaredMethod("makeStateCallback", int.class);
        factory.setAccessible(true);
        try (MockedConstruction<com.particlesdevs.photoncamera.processing.ImageSaver> ignored =
                     mockConstruction(com.particlesdevs.photoncamera.processing.ImageSaver.class)) {
            ((CameraDevice.StateCallback) factory.invoke(owner, 0)).onOpened(mock(CameraDevice.class));
        }
        assertEquals(3, recoveryAttempts().get());
    }

    @Test public void onlyPositiveOwnedPreviewTimestampsResetRecoveryBudget() throws Exception {
        ownRecoveryPreview();
        for (Long timestamp : new Long[]{null, 0L, -1L, 123L}) {
            recoveryAttempts().set(3);
            callback().onCaptureCompleted(session, controller.mPreviewInputRequest, recoveryFrame(timestamp));
            assertEquals(timestamp != null && timestamp > 0 ? 0 : 3, recoveryAttempts().get());
        }
    }

    @Test public void staleAndBackgroundFramesCannotResetRecoveryBudget() throws Exception {
        ownRecoveryPreview();
        callback().onCaptureCompleted(mock(CameraCaptureSession.class),
                controller.mPreviewInputRequest, recoveryFrame(123L));
        callback().onCaptureCompleted(session, mock(CaptureRequest.class), recoveryFrame(123L));
        setField(controller, "mSubjectSessionToken", -1);
        callback().onCaptureCompleted(session, controller.mPreviewInputRequest, recoveryFrame(123L));
        setField(controller, "mSubjectSessionToken", 0);
        setField(controller, "isCameraResumed", false);
        callback().onCaptureCompleted(session, controller.mPreviewInputRequest, recoveryFrame(123L));
        setField(controller, "isCameraResumed", true);
        setField(controller, "mSubjectClosing", true);
        callback().onCaptureCompleted(session, controller.mPreviewInputRequest, recoveryFrame(123L));
        assertEquals(3, recoveryAttempts().get());
    }

    @Test public void supersededSessionCannotPublishPreviewMetadataOrUiCompletion() throws Exception {
        ownRecoveryPreview();
        android.hardware.camera2.CaptureResult retained = controller.mPreviewCaptureResult;
        long retainedExposure = controller.mPreviewExposureTime;
        clearInvocations(events);
        CameraCaptureSession foreign = mock(CameraCaptureSession.class);
        TotalCaptureResult completed = mock(TotalCaptureResult.class);
        android.hardware.camera2.CaptureResult partial =
                mock(android.hardware.camera2.CaptureResult.class);
        CameraCaptureSession.CaptureCallback callback = callback();

        callback.onCaptureProgressed(foreign, controller.mPreviewInputRequest, partial);
        callback.onCaptureCompleted(foreign, controller.mPreviewInputRequest, completed);

        assertSame(retained, controller.mPreviewCaptureResult);
        assertEquals(retainedExposure, controller.mPreviewExposureTime);
        verifyNoInteractions(events);
        assertEquals(3, recoveryAttempts().get());
    }

    @Test public void fatalCameraErrorSchedulesOneRecoveryAndIgnoresDuplicateTerminal() throws Exception {
        Handler handler = mock(Handler.class);
        setField(controller, "mMainHandler", handler);
        setField(controller, "isCameraResumed", true);
        controller.mCameraDevice = mock(CameraDevice.class);
        when(controller.mCameraDevice.getId()).thenReturn("2");
        CameraDevice device = controller.mCameraDevice;
        settings.mCameraID = "2";
        Field schedulerField = CaptureController.class.getDeclaredField("lensSwitchScheduler");
        schedulerField.setAccessible(true);
        LensSwitchScheduler scheduler = (LensSwitchScheduler) schedulerField.get(controller);
        assertTrue(scheduler.request("2", false));
        assertNotNull(scheduler.beginNext());
        assertTrue(scheduler.isActive());
        CameraDevice.StateCallback callback =
                (CameraDevice.StateCallback) factory().invoke(controller, 0);

        callback.onError(device, CameraDevice.StateCallback.ERROR_CAMERA_DEVICE);
        callback.onError(device, CameraDevice.StateCallback.ERROR_CAMERA_DEVICE);

        verify(handler, times(1)).postDelayed(any(), eq(DEVICE_RECOVERY_BASE_MS()));
        assertEquals(1, recoveryAttempts().get());
        assertFalse(scheduler.isActive());
    }

    @Test public void exhaustedProviderRecoveryBlocksOnlyThatCameraAcrossResume() throws Exception {
        Handler handler = mock(Handler.class);
        setField(controller, "mMainHandler", handler);
        setField(controller, "isCameraResumed", true);
        settings.mCameraID = "2";

        CameraDevice initial = mock(CameraDevice.class);
        controller.mCameraDevice = initial;
        ((CameraDevice.StateCallback) factory().invoke(controller, 0))
                .onError(initial, CameraDevice.StateCallback.ERROR_CAMERA_DEVICE);
        assertTrue(controller.isRawlessProviderRecovery());
        assertEquals(1, recoveryAttempts().get());

        CameraDevice rawless = mock(CameraDevice.class);
        controller.mCameraDevice = rawless;
        ((CameraDevice.StateCallback) factory().invoke(controller, 0))
                .onError(rawless, CameraDevice.StateCallback.ERROR_CAMERA_DEVICE);
        assertEquals(2, recoveryAttempts().get());
        verify(handler, times(1)).postDelayed(any(), eq(DEVICE_RECOVERY_BASE_MS()));

        assertFalse(controller.allowCameraChange("2"));
        assertTrue(controller.allowCameraChange("3"));

        controller.resumeCamera();
        assertTrue(controller.isRawlessProviderRecovery());
        controller.openCamera(640, 480);
        assertFalse(((java.util.concurrent.atomic.AtomicBoolean)
                getField(controller, "mCameraOpening")).get());

        settings.mCameraID = "3";
        controller.openCamera(640, 480);
        assertFalse(controller.isRawlessProviderRecovery());
        assertTrue(((java.util.concurrent.atomic.AtomicBoolean)
                getField(controller, "mCameraOpening")).get());
    }

    @Test public void repeatedRawlessConfigureFailureBlocksProviderCamera() throws Exception {
        Handler handler = mock(Handler.class);
        setField(controller, "mMainHandler", handler);
        setField(controller, "isCameraResumed", true);
        settings.mCameraID = "2";

        controller.onPreviewConfigureFailed(0);
        assertTrue(controller.isRawlessProviderRecovery());
        assertEquals(1, recoveryAttempts().get());

        controller.onPreviewConfigureFailed(0);
        assertEquals(1, recoveryAttempts().get());
        assertFalse(controller.allowCameraChange("2"));
        assertTrue(controller.allowCameraChange("3"));
    }

    @Test public void activePanoramaOwnsLensSelectionUntilFinishOrCancel() throws Exception {
        settings.mCameraID = "3";
        setField(controller, "panoramaCapture",
                mock(PanoramaCaptureSession.class));

        assertFalse(controller.allowCameraChange("2"));
        assertFalse(controller.allowCameraChange("3"));
    }

    private static Object getField(Object owner, String name) throws Exception {
        Field field = CaptureController.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }

    private static long DEVICE_RECOVERY_BASE_MS() throws Exception {
        Field field = CaptureController.class.getDeclaredField("DEVICE_RECOVERY_BASE_MS");
        field.setAccessible(true);
        return field.getLong(null);
    }

    private static Method factory() throws Exception {
        Method method = CaptureController.class.getDeclaredMethod("makeStateCallback", int.class);
        method.setAccessible(true);
        return method;
    }

    @Test public void initialAutoAcquiresOnceAndCompletionsNeverResubmit() throws Exception {
        when(builder.get(any())).thenReturn(CONTROL_AF_MODE_AUTO, CONTROL_AF_MODE_AUTO,
                null, null, CONTROL_AF_MODE_AUTO);
        controller.unlockFocus();
        assertEquals(List.of(CONTROL_AF_TRIGGER_CANCEL, CONTROL_AF_TRIGGER_START), singles);
        assertEquals(List.of(CONTROL_AF_TRIGGER_IDLE), repeats);
        assertEquals(CONTROL_AF_TRIGGER_IDLE, lastWrite);
        TotalCaptureResult result = mock(TotalCaptureResult.class);
        // Supply present FLASH_STATE metadata; keys are all null in the local-test jar.
        when(result.get(any())).thenAnswer(call -> readOf("FLASH_STATE", 0));
        CameraCaptureSession.CaptureCallback callback = callback();
        for (int i = 0; i < 120; i++)
            callback.onCaptureCompleted(session, controller.mPreviewInputRequest, result);
        assertEquals(2, singles.size());
        assertEquals(1, repeats.size());
    }

    @Test public void previewCompletionsWithoutFlashMetadataStillReachUi() throws Exception {
        when(builder.get(any())).thenReturn(CONTROL_AF_MODE_AUTO, CONTROL_AF_MODE_AUTO,
                null, null, CONTROL_AF_MODE_AUTO);
        controller.unlockFocus();
        controller.mFlashed = true;
        TotalCaptureResult result = mock(TotalCaptureResult.class);
        CameraCaptureSession.CaptureCallback callback = callback();
        for (int i = 0; i < 120; i++)
            callback.onCaptureCompleted(session, controller.mPreviewInputRequest, result);
        verify(events, times(120)).onPreviewCaptureCompleted(result);
        assertFalse(controller.mFlashed);
        assertEquals(2, singles.size());
        assertEquals(1, repeats.size());
    }

    @Test public void presentFlashMetadataRetainsFiredAndPartialSemantics() throws Exception {
        when(builder.get(any())).thenReturn(CONTROL_AF_MODE_AUTO, CONTROL_AF_MODE_AUTO,
                null, null, CONTROL_AF_MODE_AUTO);
        controller.unlockFocus();
        CameraCaptureSession.CaptureCallback callback = callback();
        for (int state : new int[]{FLASH_STATE_UNAVAILABLE, FLASH_STATE_CHARGING,
                FLASH_STATE_READY, FLASH_STATE_FIRED, FLASH_STATE_PARTIAL}) {
            TotalCaptureResult result = mock(TotalCaptureResult.class);
            when(result.get(any())).thenAnswer(call -> readOf("FLASH_STATE", state));
            callback.onCaptureCompleted(session, controller.mPreviewInputRequest, result);
            assertEquals(state == FLASH_STATE_FIRED || state == FLASH_STATE_PARTIAL, controller.mFlashed);
            verify(events).onPreviewCaptureCompleted(result);
        }
        assertEquals(2, singles.size());
        assertEquals(1, repeats.size());
    }

    @Test public void stillLockIsOneShotAndManualFocusDoesNotTrigger() {
        controller.takePicture();
        assertEquals(List.of(CONTROL_AF_TRIGGER_START), singles);
        assertEquals(List.of(CONTROL_AF_TRIGGER_IDLE), repeats);
        assertEquals(CONTROL_AF_TRIGGER_IDLE, lastWrite);
        when(builder.get(any())).thenReturn(CONTROL_AF_MODE_OFF);
        controller.takePicture();
        assertEquals(1, singles.size());
        assertEquals(List.of(CONTROL_AF_TRIGGER_IDLE, CONTROL_AF_TRIGGER_IDLE), repeats);
        assertEquals(3, controller.mState); // WAITING_NON_PRECAPTURE, not a nonexistent AF lock.
    }

    @Test public void manualRestorationPrecedesAutoAcquisition() throws Exception {
        ParamController params = mock(ParamController.class);
        setField(controller, "paramController", params);
        when(builder.get(any())).thenReturn(CONTROL_AF_MODE_OFF, null, null, CONTROL_AF_MODE_OFF);
        doAnswer(call -> {
            builder.set(CONTROL_AF_MODE, CONTROL_AF_MODE_OFF);
            when(builder.get(any())).thenReturn(CONTROL_AF_MODE_OFF);
            return null;
        }).when(params).setupPreview();
        controller.unlockFocus();
        assertTrue(singles.isEmpty());
        assertEquals(List.of(CONTROL_AF_TRIGGER_IDLE), repeats);
        verify(params).setupPreview();
    }

    @Test public void unsupportedFixedAndContinuousModesDoNotGetPreviewAutoStart() throws Exception {
        when(builder.get(any())).thenReturn(CONTROL_AF_MODE_CONTINUOUS_PICTURE);
        controller.startPreviewAutoFocus();
        when(builder.get(any())).thenReturn(CONTROL_AF_MODE_AUTO);
        setField(controller, "mCameraAfModes", new int[]{CONTROL_AF_MODE_OFF});
        controller.startPreviewAutoFocus();
        setField(controller, "mCameraAfModes", new int[]{CONTROL_AF_MODE_AUTO});
        CameraCharacteristics fixed = mock(CameraCharacteristics.class);
        when(fixed.get(any())).thenReturn(0f);
        CaptureController.mCameraCharacteristics = fixed;
        controller.startPreviewAutoFocus();
        assertTrue(singles.isEmpty());
    }

    @Test public void tapOwnershipSurvivesStillUnlockAndBlocksPreviewAcquisition() {
        TouchFocus touch = mock(TouchFocus.class);
        touch.isTouchFocus = true;
        controller.mTouchFocus = touch;
        controller.startPreviewAutoFocus();
        controller.takePicture();
        controller.unlockFocus();
        assertTrue(singles.isEmpty());
        assertEquals(List.of(CONTROL_AF_TRIGGER_IDLE, CONTROL_AF_TRIGGER_IDLE), repeats);
        verifyNoInteractions(touch);
    }

    @Test public void failedSkippedAndClosedSessionOneShotsAlwaysClearTrigger() throws Exception {
        doThrow(new IllegalStateException("closed")).when(session).capture(any(), any(), any());
        controller.startPreviewAutoFocus();
        assertEquals(CONTROL_AF_TRIGGER_IDLE, lastWrite);
        CaptureController.burst = true;
        builder.set(CONTROL_AF_TRIGGER, CONTROL_AF_TRIGGER_START);
        controller.rebuildPreviewBuilderOneShot();
        assertEquals(CONTROL_AF_TRIGGER_IDLE, lastWrite);
        CaptureController.burst = false;
        setField(controller, "mCaptureSession", null);
        builder.set(CONTROL_AF_TRIGGER, CONTROL_AF_TRIGGER_CANCEL);
        controller.rebuildPreviewBuilderOneShot();
        assertEquals(CONTROL_AF_TRIGGER_IDLE, lastWrite);
        verify(session, times(1)).capture(any(), any(), any());
    }

    @Test public void videoAndHighSpeedDoNotGetPhotoAutoStart() throws Exception {
        settings.selectedMode = CameraMode.VIDEO;
        controller.startPreviewAutoFocus();
        settings.selectedMode = CameraMode.PHOTO;
        controller.mIsRecordingVideo = true;
        setField(controller, "mHighSpeedRecording", true);
        controller.startPreviewAutoFocus();
        builder.set(CONTROL_AF_TRIGGER, CONTROL_AF_TRIGGER_START);
        controller.rebuildPreviewBuilderOneShot();
        assertTrue(singles.isEmpty());
        assertEquals(CONTROL_AF_TRIGGER_IDLE, lastWrite);
    }

    @Test public void explicitResetAcquiresOnceWithIdleRepeating() {
        when(builder.get(any())).thenReturn(null, null, CONTROL_AF_MODE_AUTO);
        controller.reset3Aparams();
        assertEquals(List.of(CONTROL_AF_TRIGGER_START), singles);
        assertEquals(List.of(CONTROL_AF_TRIGGER_IDLE), repeats);
        assertEquals(CONTROL_AF_TRIGGER_IDLE, lastWrite);
    }
}
