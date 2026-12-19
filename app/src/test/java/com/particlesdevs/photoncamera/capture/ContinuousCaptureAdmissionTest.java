package com.particlesdevs.photoncamera.capture;

import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.api.CameraEventsListener;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.R;
import org.junit.Test;
import org.junit.After;
import org.junit.Before;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

/** Reuses camera-call fixtures; no reader, recording, audio or filesystem is opened. */
public class ContinuousCaptureAdmissionTest extends PreviewAutoFocusTest {
    private final java.util.List<CaptureController> cameras = new java.util.ArrayList<>();
    private final java.util.Queue<Runnable> mainCallbacks = new java.util.concurrent.ConcurrentLinkedQueue<>();

    @Before public void acceptMainCallbacks() {
        CaptureController camera = ReflectionHelpers.getField(this, "controller");
        Handler main = mock(Handler.class);
        doAnswer(call -> {
            mainCallbacks.add(call.getArgument(0));
            return true;
        }).when(main).post(any(Runnable.class));
        ReflectionHelpers.setField(camera, "mMainHandler", main);
    }

    private void drainMainCallbacks() {
        for (Runnable callback; (callback = mainCallbacks.poll()) != null; ) callback.run();
    }

    @After public void retireFixtureOwners() {
        drainMainCallbacks();
        for (CaptureController camera : cameras) {
            RawCaptureOwner owner = ReflectionHelpers.getField(camera, "mRawCaptureOwner");
            if (owner != null) {
                owner.retire();
                RawCaptureOwnerTest.awaitRetired(owner);
            }
        }
        drainMainCallbacks();
        assertTrue("Fixture must drain every accepted callback", DiagnosticWriteScope.isOrdinaryIdle());
    }

    private CaptureController ready() {
        CaptureController original = ReflectionHelpers.getField(this, "controller");
        CaptureController camera = spy(original);
        Settings settings = ReflectionHelpers.getField(this, "settings");
        settings.selectedMode = CameraMode.RAWVIDEO;
        ReflectionHelpers.setField(camera, "mCameraDevice", mock(CameraDevice.class));
        ReflectionHelpers.setField(camera, "isCameraResumed", true);
        ReflectionHelpers.setField(camera, "mImageReaderRaw", mock(ImageReader.class));
        ReflectionHelpers.setField(camera, "mBackgroundHandler", mock(Handler.class));
        camera.mState = 0;
        doNothing().when(camera).takePicture();
        cameras.add(camera);
        return camera;
    }

    private CaptureController readyRealShutter() {
        CaptureController camera = ReflectionHelpers.getField(this, "controller");
        Settings settings = ReflectionHelpers.getField(this, "settings");
        settings.selectedMode = CameraMode.RAWVIDEO;
        ReflectionHelpers.setField(camera, "mCameraDevice", mock(CameraDevice.class));
        ReflectionHelpers.setField(camera, "isCameraResumed", true);
        ReflectionHelpers.setField(camera, "mImageReaderRaw", mock(ImageReader.class));
        ReflectionHelpers.setField(camera, "mBackgroundHandler", mock(Handler.class));
        cameras.add(camera);
        ReflectionHelpers.setField(camera, "paramController",
                mock(com.particlesdevs.photoncamera.manual.ParamController.class));
        org.mockito.MockedStatic<PhotonCamera> app = ReflectionHelpers.getField(this, "app");
        app.when(() -> PhotonCamera.getStringStatic(R.string.continuous_capture_start_failed))
                .thenReturn("RAW start rejected");
        return camera;
    }

    private void assertRejectedAcquisition(CaptureController camera) {
        drainMainCallbacks();
        assertFalse(camera.onUnlimited);
        assertFalse(camera.unlimitedStarted);
        assertEquals(0, camera.mState);
        RawCaptureOwner owner = ReflectionHelpers.getField(camera, "mRawCaptureOwner");
        assertEquals(RawCaptureOwner.State.RETIRED, owner.state());
        CameraEventsListener listener = ReflectionHelpers.getField(camera, "cameraEventsListener");
        verify(listener).onContinuousCaptureStartFailed("RAW start rejected");
    }

    @Test public void actualTakePictureRepeatingSubmissionFailureRejectsArmedRawAdmission() throws Exception {
        CaptureController camera = readyRealShutter();
        CameraCaptureSession session = ReflectionHelpers.getField(camera, "mCaptureSession");
        doThrow(new CameraAccessException(CameraAccessException.CAMERA_ERROR))
                .when(session).setRepeatingRequest(any(), any(), any());
        assertFalse(camera.callUnlimitedStart());
        assertRejectedAcquisition(camera);
        verify(session, never()).capture(any(), any(), any());
    }

    @Test public void actualTakePictureAfOneShotFailureRejectsArmedRawAdmission() throws Exception {
        CaptureController camera = readyRealShutter();
        CameraCaptureSession session = ReflectionHelpers.getField(camera, "mCaptureSession");
        doThrow(new IllegalStateException("fixture AF submission failure"))
                .when(session).capture(any(), any(), any());
        assertFalse(camera.callUnlimitedStart());
        assertRejectedAcquisition(camera);
        verify(session).capture(any(), any(), any());
    }

    @Test public void actualAfResultAeSubmissionFailureRollsBackWithoutBorrowingAnotherOwner() throws Exception {
        CaptureController camera = readyRealShutter();
        CameraCaptureSession session = ReflectionHelpers.getField(camera, "mCaptureSession");
        assertTrue(camera.callUnlimitedStart());
        assertEquals(1, camera.mState);
        doThrow(new CameraAccessException(CameraAccessException.CAMERA_ERROR))
                .when(session).capture(any(), any(), any());
        CaptureResult locked = mock(CaptureResult.class);
        when(locked.get(any())).thenReturn(4);
        CameraCaptureSession.CaptureCallback callback = ReflectionHelpers.getField(camera, "mCaptureCallback");
        CaptureRequest request = camera.mPreviewInputRequest;
        callback.onCaptureProgressed(session, request, locked);
        assertRejectedAcquisition(camera);
        doReturn(3).when(session).capture(any(), any(), any());
        assertTrue(camera.callUnlimitedStart());
        RawCaptureOwner replacement = ReflectionHelpers.getField(camera, "mRawCaptureOwner");
        assertNotSame(request, camera.mPreviewInputRequest);
        clearInvocations(session);
        callback.onCaptureProgressed(session, request, locked);
        callback.onCaptureProgressed(mock(CameraCaptureSession.class), camera.mPreviewInputRequest, locked);
        assertSame(replacement, ReflectionHelpers.getField(camera, "mRawCaptureOwner"));
        assertTrue(camera.onUnlimited);
        assertEquals(1, camera.mState);
        verify(session, never()).capture(any(), any(), any());
    }

    @Test public void actualAePrecaptureWithoutAcknowledgementFailsRawInsteadOfRemainingArmedForever() {
        CaptureController camera = readyRealShutter();
        CameraCaptureSession session = ReflectionHelpers.getField(camera, "mCaptureSession");
        assertTrue(camera.callUnlimitedStart());
        CameraCaptureSession.CaptureCallback callback = ReflectionHelpers.getField(camera, "mCaptureCallback");
        CaptureResult locked = mock(CaptureResult.class);
        when(locked.get(any())).thenReturn(4);
        callback.onCaptureProgressed(session, camera.mPreviewInputRequest, locked);
        assertEquals(2, camera.mState);
        ReflectionHelpers.setField(camera, "mCaptureTimer", android.os.SystemClock.elapsedRealtime() - 60_000L);
        CaptureResult searching = mock(CaptureResult.class);
        when(searching.get(any())).thenReturn(1);
        callback.onCaptureProgressed(session, camera.mPreviewInputRequest, searching);
        assertRejectedAcquisition(camera);
    }

    @Test public void displayRotationDoesNotRetireArmedOrRecordingRawOwnerOrChangePinnedCaptureOrientation() throws Exception {
        CaptureController camera = ready();
        assertTrue(camera.callUnlimitedStart());
        RawCaptureOwner owner = ReflectionHelpers.getField(camera, "mRawCaptureOwner");
        android.app.Activity activity = ReflectionHelpers.getField(camera, "activity");
        android.view.WindowManager windows = mock(android.view.WindowManager.class);
        android.view.Display display = mock(android.view.Display.class);
        when(activity.getWindowManager()).thenReturn(windows);
        when(windows.getDefaultDisplay()).thenReturn(display);
        com.particlesdevs.photoncamera.ui.camera.views.viewfinder.GLPreview preview =
                mock(com.particlesdevs.photoncamera.ui.camera.views.viewfinder.GLPreview.class);
        ReflectionHelpers.setField(camera, "mTextureView", preview);
        CameraDevice device = ReflectionHelpers.getField(camera, "mCameraDevice");
        CameraCaptureSession session = ReflectionHelpers.getField(camera, "mCaptureSession");
        camera.cameraRotation = 270;
        Object reader = new Object();
        Runnable drain = mock(Runnable.class);
        assertTrue(owner.bind(reader, drain));
        clearInvocations(device, session);
        for (boolean recording : new boolean[]{false, true}) {
            if (recording) assertTrue(owner.start(() -> { }));
            for (int rotation : new int[]{1, 3, 0}) {
                when(display.getRotation()).thenReturn(rotation);
                camera.onDisplayRotationChanged();
                assertSame(owner, ReflectionHelpers.getField(camera, "mRawCaptureOwner"));
                assertEquals(recording ? RawCaptureOwner.State.RECORDING : RawCaptureOwner.State.ARMED, owner.state());
                assertTrue(owner.ownsReader(reader));
                assertTrue(RawCaptureOwner.busy());
                assertTrue(camera.onUnlimited);
                assertEquals(270, camera.cameraRotation);
            }
        }
        verifyNoInteractions(device, session, drain);
        verify(camera, never()).closeCamera();
        verify(camera, never()).callUnlimitedEnd();
    }

    @Test public void unavailableAndPausedCameraCannotLatchContinuousOwner() {
        CaptureController camera = ready();
        ReflectionHelpers.setField(camera, "mCameraDevice", null);
        assertFalse(camera.callUnlimitedStart());
        assertFalse(camera.onUnlimited);
        ReflectionHelpers.setField(camera, "mCameraDevice", mock(CameraDevice.class));
        ReflectionHelpers.setField(camera, "isCameraResumed", false);
        assertFalse(camera.callUnlimitedStart());
        assertFalse(camera.onUnlimited);
        verify(camera, never()).takePicture();
    }

    @Test public void activeBurstOrProcessingCannotBecomeFalseRecordingSuccess() {
        CaptureController camera = ready();
        CaptureController.burst = true;
        assertFalse(camera.callUnlimitedStart());
        CaptureController.burst = false;
        CaptureController.isProcessing = true;
        try {
            assertFalse(camera.callUnlimitedStart());
            assertFalse(camera.onUnlimited);
            verify(camera, never()).takePicture();
        } finally {
            CaptureController.isProcessing = false;
        }
    }

    @Test public void preparationFailureRollsBackAndAdmittedAttemptCannotDuplicate() {
        CaptureController camera = ready();
        doThrow(new IllegalStateException("fixture rejection")).when(camera).takePicture();
        assertFalse(camera.callUnlimitedStart());
        assertFalse(camera.onUnlimited);
        doNothing().when(camera).takePicture();
        assertTrue(camera.callUnlimitedStart());
        assertTrue(camera.onUnlimited);
        assertFalse(camera.callUnlimitedStart());
        verify(camera, times(2)).takePicture();
    }

    @Test public void alreadyRetiredStartFailureClearsRecordingUiAndAllowsFreshAdmission() throws Exception {
        CaptureController camera = ready();
        doNothing().when(camera).createCameraPreviewSession(false);
        org.mockito.MockedStatic<PhotonCamera> app = ReflectionHelpers.getField(this, "app");
        app.when(() -> PhotonCamera.getStringStatic(R.string.raw_capture_failed))
                .thenReturn("RAW writer rejected");
        CameraEventsListener listener = ReflectionHelpers.getField(camera, "cameraEventsListener");
        assertTrue(camera.callUnlimitedStart());
        RawCaptureOwner owner = ReflectionHelpers.getField(camera, "mRawCaptureOwner");
        assertTrue(owner.bind(camera.mImageReaderRaw, () -> { }));
        assertThrows(IllegalArgumentException.class, () -> owner.start(() -> {
            throw new IllegalArgumentException("RAW APV requires fixed30fps and unbinned RAW input");
        }));
        RawCaptureOwnerTest.awaitRetired(owner);
        assertTrue(camera.onUnlimited);
        CaptureController.burst = true;
        java.lang.reflect.Method fail = CaptureController.class.getDeclaredMethod(
                "failRawCapture", RawCaptureOwner.class, Exception.class);
        fail.setAccessible(true);
        fail.invoke(camera, owner, new IllegalArgumentException("RAW writer rejected"));
        drainMainCallbacks();
        assertFalse(camera.onUnlimited);
        assertFalse(camera.unlimitedStarted);
        assertFalse(CaptureController.burst);
        verify(listener).onContinuousCaptureStartFailed("RAW writer rejected");
        assertTrue(camera.callUnlimitedStart());
        RawCaptureOwner replacement = ReflectionHelpers.getField(camera, "mRawCaptureOwner");
        assertNotSame(owner, replacement);
        fail.invoke(camera, owner, new IllegalStateException("late old failure"));
        drainMainCallbacks();
        assertSame(replacement, ReflectionHelpers.getField(camera, "mRawCaptureOwner"));
        assertTrue(camera.onUnlimited);
        verifyNoMoreInteractions(listener);
    }

    @Test public void preSaverFailureRollsBackOnceButCannotRetireAnAlreadyStartedWriter() throws Exception {
        CaptureController camera = ready();
        org.mockito.MockedStatic<PhotonCamera> app = ReflectionHelpers.getField(this, "app");
        app.when(() -> PhotonCamera.getStringStatic(R.string.continuous_capture_start_failed))
                .thenReturn("RAW start rejected");
        CameraEventsListener listener = ReflectionHelpers.getField(camera, "cameraEventsListener");
        ReflectionHelpers.setField(camera, "isCameraResumed", false);
        java.lang.reflect.Method fail = CaptureController.class.getDeclaredMethod(
                "failContinuousCaptureStart", Exception.class);
        fail.setAccessible(true);
        camera.onUnlimited = true;
        CaptureController.burst = true;
        camera.mState = 3;
        assertTrue((boolean) fail.invoke(camera, new IllegalStateException("submission rejected")));
        drainMainCallbacks();
        assertFalse(camera.onUnlimited);
        assertFalse(CaptureController.burst);
        assertEquals(0, camera.mState);
        verify(listener).onContinuousCaptureStartFailed("RAW start rejected");
        assertFalse((boolean) fail.invoke(camera, new IllegalStateException("duplicate")));
        camera.onUnlimited = true;
        ReflectionHelpers.setField(camera, "unlimitedStarted", true);
        assertFalse((boolean) fail.invoke(camera, new IllegalStateException("writer already owns output")));
        assertTrue(camera.onUnlimited);
        verifyNoMoreInteractions(listener);
    }

    @Test public void pauseReturnsBeforeSavingAndDefersNativeReaderCloseUntilDrain() throws Exception {
        CaptureController camera = ready();
        assertTrue(camera.callUnlimitedStart());
        RawCaptureOwner owner = ReflectionHelpers.getField(camera, "mRawCaptureOwner");
        ImageReader reader = camera.mImageReaderRaw;
        java.util.concurrent.CountDownLatch draining = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        assertTrue(owner.bind(reader, () -> {
            draining.countDown();
            try {
                if (!release.await(5, java.util.concurrent.TimeUnit.SECONDS))
                    throw new IllegalStateException("fixture drain not released");
            } catch (InterruptedException error) {
                throw new IllegalStateException(error);
            }
        }));
        camera.unlimitedStarted = true;
        try {
            camera.closeCamera();
            assertTrue(draining.await(5, java.util.concurrent.TimeUnit.SECONDS));
            assertFalse(camera.onUnlimited);
            assertFalse(camera.unlimitedStarted);
            assertNull(camera.mImageReaderRaw);
            assertTrue(RawCaptureOwner.busy());
            verify(reader, never()).close();
            assertFalse(camera.callUnlimitedStart());
            assertFalse(camera.VideoStart());
        } finally {
            release.countDown();
        }
        RawCaptureOwnerTest.awaitRetired(owner);
        verify(reader).close();
    }

    private CaptureController recordingWithStopDeadline(java.util.List<Runnable> deadlines) {
        CaptureController original = ReflectionHelpers.getField(this, "controller");
        CaptureController camera = mock(CaptureController.class, withSettings()
                .useConstructor(mock(android.app.Activity.class),
                        mock(java.util.concurrent.ExecutorService.class), mock(CameraEventsListener.class))
                .defaultAnswer(CALLS_REAL_METHODS));
        Settings settings = ReflectionHelpers.getField(this, "settings");
        settings.selectedMode = CameraMode.RAWVIDEO;
        camera.mPreviewRequestBuilder = original.mPreviewRequestBuilder;
        ReflectionHelpers.setField(camera, "mCaptureSession",
                ReflectionHelpers.getField(original, "mCaptureSession"));
        ReflectionHelpers.setField(camera, "mMainHandler",
                ReflectionHelpers.getField(original, "mMainHandler"));
        ReflectionHelpers.setField(camera, "mCameraDevice", mock(CameraDevice.class));
        ReflectionHelpers.setField(camera, "isCameraResumed", true);
        camera.mImageReaderRaw = mock(ImageReader.class);
        ReflectionHelpers.setField(camera, "mBackgroundHandler", mock(Handler.class));
        camera.mState = 0;
        doNothing().when(camera).takePicture();
        cameras.add(camera);
        assertTrue(camera.callUnlimitedStart());
        RawCaptureOwner owner = ReflectionHelpers.getField(camera, "mRawCaptureOwner");
        assertTrue(owner.bind(camera.mImageReaderRaw, () -> { }));
        assertTrue(owner.start(() -> { }));
        camera.unlimitedStarted = true;
        ReflectionHelpers.setField(camera, "mRawCaptureSequenceId", 42);
        Handler main = ReflectionHelpers.getField(camera, "mMainHandler");
        when(main.postDelayed(any(Runnable.class), eq(1000L))).thenAnswer(call -> {
            deadlines.add(call.getArgument(0));
            return true;
        });
        doNothing().when(camera).createCameraPreviewSession(false);
        return camera;
    }

    @Test public void normalRawStopKeepsResultsAndLeaseUntilExactProducerSequenceCompletes() throws Exception {
        java.util.List<Runnable> deadlines = new java.util.ArrayList<>();
        CaptureController camera = recordingWithStopDeadline(deadlines);
        RawCaptureOwner owner = ReflectionHelpers.getField(camera, "mRawCaptureOwner");
        CameraCaptureSession session = ReflectionHelpers.getField(camera, "mCaptureSession");
        camera.callUnlimitedEnd();
        camera.callUnlimitedEnd();
        assertTrue(camera.onUnlimited);
        assertSame(owner, ReflectionHelpers.getField(camera, "mRawStoppingOwner"));
        assertEquals(RawCaptureOwner.State.RECORDING, owner.state());
        assertTrue(RawCaptureOwner.busy());
        assertEquals(1, deadlines.size());
        verify(session).stopRepeating();
        verify(session, never()).abortCaptures();
        verify(camera, never()).createCameraPreviewSession(false);
        ImageReader reader = camera.mImageReaderRaw;
        android.media.Image extra = mock(android.media.Image.class);
        when(reader.acquireNextImage()).thenReturn(extra);
        ImageReader.OnImageAvailableListener listener =
                ReflectionHelpers.getField(camera, "mOnRawImageAvailableListener");
        listener.onImageAvailable(reader);
        verify(extra).close();
        assertFalse(finishStop(camera, owner, mock(CameraCaptureSession.class), 42));
        assertFalse(finishStop(camera, owner, session, 41));
        assertEquals(RawCaptureOwner.State.RECORDING, owner.state());
        assertTrue(finishStop(camera, owner, session, 42));
        RawCaptureOwnerTest.awaitRetired(owner);
        assertFalse(camera.onUnlimited);
        assertNull(ReflectionHelpers.getField(camera, "mRawStoppingOwner"));
        verify(camera).createCameraPreviewSession(false);
        deadlines.get(0).run();
        assertFalse(finishStop(camera, owner, session, 42));
        verify(camera).createCameraPreviewSession(false);
    }

    private boolean finishStop(CaptureController camera, RawCaptureOwner owner,
                               CameraCaptureSession session, int sequence) {
        return ReflectionHelpers.callInstanceMethod(camera, "finishRawStop",
                ReflectionHelpers.ClassParameter.from(RawCaptureOwner.class, owner),
                ReflectionHelpers.ClassParameter.from(CameraCaptureSession.class, session),
                ReflectionHelpers.ClassParameter.from(int.class, sequence));
    }

    @Test public void missingRawSequenceCompletionFailsExplicitlyAndRetiresRatherThanStayingRecording() {
        java.util.List<Runnable> deadlines = new java.util.ArrayList<>();
        CaptureController camera = recordingWithStopDeadline(deadlines);
        RawCaptureOwner owner = ReflectionHelpers.getField(camera, "mRawCaptureOwner");
        CameraCaptureSession session = ReflectionHelpers.getField(camera, "mCaptureSession");
        camera.callUnlimitedEnd();
        deadlines.get(0).run();
        RawCaptureOwnerTest.awaitRetired(owner);
        drainMainCallbacks();
        assertFalse(camera.onUnlimited);
        assertNull(ReflectionHelpers.getField(camera, "mRawStoppingOwner"));
        CameraEventsListener listener = ReflectionHelpers.getField(camera, "cameraEventsListener");
        verify(listener).onContinuousCaptureStartFailed(any());
        verify(camera).createCameraPreviewSession(false);
    }

    @Test public void pauseDuringFinalRawResultDrainInvalidatesCompletionAndDeadline() {
        java.util.List<Runnable> deadlines = new java.util.ArrayList<>();
        CaptureController camera = recordingWithStopDeadline(deadlines);
        RawCaptureOwner owner = ReflectionHelpers.getField(camera, "mRawCaptureOwner");
        CameraCaptureSession session = ReflectionHelpers.getField(camera, "mCaptureSession");
        camera.callUnlimitedEnd();
        camera.closeCamera();
        RawCaptureOwnerTest.awaitRetired(owner);
        assertFalse(finishStop(camera, owner, session, 42));
        deadlines.get(0).run();
        verify(camera, never()).createCameraPreviewSession(false);
        assertFalse(camera.onUnlimited);
        assertFalse(RawCaptureOwner.busy());
    }

    @Test public void pauseDoesNotJoinRawCallbackOwnerOnCallerAfterFastBackendRetirement() throws Exception {
        CaptureController camera = ready();
        java.util.concurrent.CountDownLatch entered = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch returned = new java.util.concurrent.CountDownLatch(1);
        HandlerThread callbacks = new HandlerThread("FixtureRawCallbacks") {
            @Override public void run() {
                entered.countDown();
                try {
                    if (!release.await(5, java.util.concurrent.TimeUnit.SECONDS))
                        throw new AssertionError("fixture callback not released");
                } catch (InterruptedException error) {
                    throw new AssertionError(error);
                }
            }
            @Override public boolean quitSafely() { return true; }
        };
        ReflectionHelpers.setField(camera, "mBackgroundThread", callbacks);
        callbacks.start();
        assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS));
        assertTrue(camera.callUnlimitedStart());
        RawCaptureOwner owner = ReflectionHelpers.getField(camera, "mRawCaptureOwner");
        camera.closeCamera();
        RawCaptureOwnerTest.awaitRetired(owner);
        assertFalse(RawCaptureOwner.busy());
        Thread caller = new Thread(() -> {
            camera.stopBackgroundThread();
            returned.countDown();
        });
        caller.start();
        try {
            assertTrue("callback join must stay off caller after RAW lease retires",
                    returned.await(1, java.util.concurrent.TimeUnit.SECONDS));
            assertTrue(callbacks.isAlive());
            assertNull(ReflectionHelpers.getField(camera, "mBackgroundThread"));
        } finally {
            release.countDown();
            callbacks.join(5000);
            caller.join(5000);
        }
        assertFalse(callbacks.isAlive());
        assertFalse(caller.isAlive());
    }
}
