package com.particlesdevs.photoncamera.capture;

import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.ImageFormat;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CaptureRequest;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.view.Surface;

import androidx.core.content.ContextCompat;

import com.particlesdevs.photoncamera.api.CameraEventsListener;
import com.particlesdevs.photoncamera.api.CameraManager2;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.BuildConfig;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.circularbarlib.control.ManualParamModel;
import com.particlesdevs.photoncamera.manual.ParamController;
import com.particlesdevs.photoncamera.processing.ImageSaver;
import com.particlesdevs.photoncamera.processing.parameters.IsoExpoSelector;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.ui.camera.CameraFragment;
import com.particlesdevs.photoncamera.ui.camera.CameraActivity;
import com.particlesdevs.photoncamera.ui.camera.views.AuxButtonsLayout;
import com.particlesdevs.photoncamera.ui.camera.views.viewfinder.GLPreview;
import com.particlesdevs.photoncamera.util.CameraStartupTiming;

import org.junit.Test;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class StartupOpenLifecycleTest {
    @Test public void persistedDeadRouteRedirectsBeforeResumeRefusal() throws Exception {
        withSelectionController((controller, executor, events, queued, preferences) -> {
            PhotonCamera.getSettings().mCameraID = "4";
            GLPreview preview = mock(GLPreview.class);
            when(preview.isAvailable()).thenReturn(false);
            set(controller, "mTextureView", preview);

            try (MockedStatic<CameraProviderRouteGuard> guard =
                         mockStatic(CameraProviderRouteGuard.class)) {
                guard.when(() -> CameraProviderRouteGuard.safeColdOpenFallback(
                                nullable(String.class), eq("4")))
                        .thenReturn("3");
                controller.resumeCamera();
            }

            assertEquals("3", PhotonCamera.getSettings().mCameraID);
            preferences.verify(() -> PreferenceKeys.setCameraID("3"));
            assertEquals(1, queued.size());
            assertFalse(((AtomicBoolean) get(controller, "mCameraOpening")).get());
        });
    }

    @Test public void staleDepthSelectionColdOpenKeepsLensUiButNeverSetsUpOutputsOrOpensDevice() throws Exception {
        withSelectionController((controller, executor, events, queued, preferences) -> {
            CameraManager2 roster = (CameraManager2) get(controller, "mCameraManager2");
            when(roster.isDepthOnlyCamera("6")).thenReturn(true);
            CameraManager cameras = mock(CameraManager.class);
            set(controller, "mCameraManager", cameras);
            ParamController params = spy((ParamController) get(controller, "paramController"));
            set(controller, "paramController", params);
            set(controller, "isCameraResumed", true);
            PhotonCamera.getSettings().mCameraID = "6";
            controller.openCamera(768, 1024);
            try (MockedStatic<ContextCompat> permission = mockStatic(ContextCompat.class)) {
                permission.when(() -> ContextCompat.checkSelfPermission(any(), anyString()))
                        .thenReturn(PackageManager.PERMISSION_GRANTED);
                queued.get(0).run();
            }
            verify(events).onOpenCamera(cameras);
            verifyNoInteractions(cameras);
            assertNull(get(controller, "mImageReaderPreview"));
            assertNull(get(controller, "mImageReaderRaw"));
            assertFalse(((AtomicBoolean) get(controller, "mCameraOpening")).get());
            assertFalse(((LensSwitchScheduler) get(controller, "lensSwitchScheduler")).isActive());
            assertEquals(1, queued.size());
            assertEquals("6", PhotonCamera.getSettings().mCameraID);
            verify(params, never()).onCameraChanged();
            assertEquals(1, ((Semaphore) get(controller, "mCameraOpenCloseLock")).availablePermits());
            preferences.verify(() -> PreferenceKeys.setCameraID(anyString()), never());
        });
    }

    @Test public void depthSelectionTextureCallbackCannotInvokeMissingIdSubstitution() throws Exception {
        withSelectionController((controller, executor, events, queued, preferences) -> {
            CameraManager2 roster = (CameraManager2) get(controller, "mCameraManager2");
            when(roster.isDepthOnlyCamera("6")).thenReturn(true);
            PhotonCamera.getSettings().mCameraID = "6";
            controller.mSurfaceTextureListener.onSurfaceTextureAvailable(
                    mock(android.graphics.SurfaceTexture.class), 768, 1024);
            verify(events).onOpenCamera(any());
            assertEquals("6", PhotonCamera.getSettings().mCameraID);
            assertTrue(queued.isEmpty());
            preferences.verify(() -> PreferenceKeys.setCameraID(anyString()), never());
        });
    }

    @Test public void staleQueuedDepthOpenCancelsWithoutPreferenceCommitSetupOrRetry() throws Exception {
        withSelectionController((controller, executor, events, queued, preferences) -> {
            when(((CameraManager2) get(controller, "mCameraManager2")).isDepthOnlyCamera("6"))
                    .thenReturn(true);
            CameraManager cameras = mock(CameraManager.class);
            set(controller, "mCameraManager", cameras);
            ParamController params = spy((ParamController) get(controller, "paramController"));
            set(controller, "paramController", params);
            set(controller, "isCameraResumed", true);
            ((AtomicBoolean) get(controller, "mCameraOpening")).set(true);
            LensSwitchScheduler scheduler = (LensSwitchScheduler) get(controller, "lensSwitchScheduler");
            scheduler.request("6", false);
            scheduler.beginNext();
            Method open = CaptureController.class.getDeclaredMethod(
                    "openCameraDevice", int.class, String.class, boolean.class);
            open.setAccessible(true);
            open.invoke(controller, ((AtomicInteger) get(controller, "openToken")).get(), "6", false);
            assertFalse(((AtomicBoolean) get(controller, "mCameraOpening")).get());
            assertFalse(scheduler.isActive());
            assertTrue(queued.isEmpty());
            verifyNoInteractions(cameras);
            verify(params, never()).onCameraChanged();
            preferences.verify(() -> PreferenceKeys.setCameraID(anyString()), never());
        });
    }

    @Test public void rejectedDepthSelectionStillAllowsNormalEligibleLensSelection() throws Exception {
        withSelectionController((controller, executor, events, queued, preferences) -> {
            when(((CameraManager2) get(controller, "mCameraManager2")).isDepthOnlyCamera("6"))
                    .thenReturn(true);
            PhotonCamera.getSettings().selectedMode = CameraMode.PHOTO;
            PhotonCamera.getSettings().mCameraID = "6";
            set(controller, "isCameraResumed", true);
            assertFalse(controller.allowCameraChange("6"));
            preferences.verify(() -> PreferenceKeys.setCameraID(anyString()), never());
            assertTrue(controller.allowCameraChange("2"));
            CameraFragment fragment = mock(CameraFragment.class);
            fragment.captureController = controller;
            var constructor = Class.forName(
                    "com.particlesdevs.photoncamera.ui.camera.CameraUIController")
                    .getDeclaredConstructor(CameraFragment.class);
            constructor.setAccessible(true);
            AuxButtonsLayout.AuxButtonListener ui =
                    (AuxButtonsLayout.AuxButtonListener) constructor.newInstance(fragment);
            try (MockedStatic<Looper> loopers = mockStatic(Looper.class)) {
                loopers.when(Looper::getMainLooper).thenReturn(mock(Looper.class));
                preferences.when(() -> PreferenceKeys.setCameraID("2")).thenAnswer(call -> {
                    PhotonCamera.getSettings().mCameraID = "2";
                    return null;
                });
                assertTrue(ui.onAuxButtonClicked("2"));
                preferences.verify(() -> PreferenceKeys.setCameraID("2"));
            } finally {
                // Retire the queued, admitted cycle before the fixture drains its main queue.
                set(controller, "isCameraResumed", false);
            }
            assertEquals("2", PhotonCamera.getSettings().mCameraID);
            assertTrue(((LensSwitchScheduler) get(controller, "lensSwitchScheduler")).isActive());
        });
    }

    @Test public void restartUnderPreviewMonitorDefersRealTeardownUntilCallbacksCanDrain() throws Exception {
        withController((original, executor, events, queued) -> {
            CaptureController controller = spy(original);
            Object monitor = controller.getPreviewRequestLock();
            List<Runnable> mainTasks = new ArrayList<>();
            Handler main = mock(Handler.class);
            doAnswer(call -> {
                mainTasks.add(call.getArgument(0));
                return true;
            }).when(main).post(any(Runnable.class));
            set(controller, "mMainHandler", main);
            set(controller, "isCameraResumed", true);
            set(controller, "paramController", mock(ParamController.class));
            PhotonCamera.getSettings().selectedMode = CameraMode.NIGHT;
            PhotonCamera.getSettings().mCameraID = "0";
            when(PreferenceKeys.getCameraID()).thenReturn("0");
            CameraCaptureSession session = mock(CameraCaptureSession.class);
            set(controller, "mCaptureSession", session);
            CountDownLatch callbackReady = new CountDownLatch(1);
            CountDownLatch callbackReleased = new CountDownLatch(1);
            AtomicBoolean callbackCompleted = new AtomicBoolean();
            AtomicReference<Throwable> callbackFailure = new AtomicReference<>();
            Method diagnostic = CaptureController.class.getDeclaredMethod(
                    "diagnosticForSession", CameraCaptureSession.class);
            diagnostic.setAccessible(true);
            HandlerThread callbacks = new HandlerThread("FixtureRestartCallbacks") {
                @Override public void run() {
                    callbackReady.countDown();
                    try {
                        if (!callbackReleased.await(5, TimeUnit.SECONDS))
                            throw new AssertionError("fixture callback not released");
                        diagnostic.invoke(controller, session);
                        callbackCompleted.set(true);
                    } catch (Throwable error) {
                        callbackFailure.set(error);
                    }
                }
                @Override public boolean quitSafely() {
                    callbackReleased.countDown();
                    return true;
                }
            };
            set(controller, "mBackgroundThread", callbacks);
            // An ordinary restart keeps the callback thread; a pending RAW callback owner forces teardown.
            Field owner = CaptureController.class.getDeclaredField("mRawCallbackOwner");
            owner.setAccessible(true);
            owner.set(controller, mock(owner.getType()));
            doNothing().when(controller).startBackgroundThread();
            doAnswer(call -> {
                // Fail before joining on the old implementation, rather than hanging the test.
                assertFalse("teardown must not join under the callback monitor", Thread.holdsLock(monitor));
                return call.callRealMethod();
            }).when(controller).stopBackgroundThread();
            callbacks.start();
            try (MockedStatic<Looper> loopers = mockStatic(Looper.class)) {
                Looper ui = mock(Looper.class);
                loopers.when(Looper::getMainLooper).thenReturn(ui);
                loopers.when(Looper::myLooper).thenReturn(ui);
                assertTrue(callbackReady.await(5, TimeUnit.SECONDS));
                synchronized (monitor) {
                    controller.restartCamera();
                    assertEquals(1, mainTasks.size());
                    verify(controller, never()).stopBackgroundThread();
                    verify(session, never()).close();
                }
                for (int i = 0; i < mainTasks.size(); i++) mainTasks.get(i).run();
                verify(controller).stopBackgroundThread();
                verify(session).close();
                verify(events).onCameraRestarted();
                assertTrue(callbackCompleted.get());
                assertNull(callbackFailure.get());
                assertFalse(callbacks.isAlive());
                assertNull(get(controller, "mBackgroundThread"));
                assertTrue(DiagnosticWriteScope.isOrdinaryIdle());
            } finally {
                callbackReleased.countDown();
                callbacks.join(5000);
                assertFalse("fixture callback must retire", callbacks.isAlive());
            }
        });
    }

    @Test public void ordinaryCallbackRetirementNeverJoinsTheCameraSwitcher() throws Exception {
        withController((controller, executor, events, queued) -> {
            CountDownLatch entered = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            CountDownLatch returned = new CountDownLatch(1);
            assertFalse(RawCaptureOwner.busy());
            HandlerThread callbacks = new HandlerThread("FixtureOrdinaryCallbacks") {
                @Override public void run() {
                    entered.countDown();
                    try {
                        if (!release.await(5, TimeUnit.SECONDS))
                            throw new AssertionError("fixture callback not released");
                    } catch (InterruptedException error) {
                        throw new AssertionError(error);
                    }
                }

                @Override public boolean quitSafely() {
                    return true;
                }
            };
            set(controller, "mBackgroundThread", callbacks);
            set(controller, "mBackgroundHandler", mock(Handler.class));
            callbacks.start();
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            Thread switcher = new Thread(() -> {
                controller.stopBackgroundThread();
                returned.countDown();
            }, "FixtureCameraSwitcher");
            HandlerThread replacement = null;
            switcher.start();
            try {
                assertTrue("ordinary callback join must stay off the lens-switch caller",
                        returned.await(1, TimeUnit.SECONDS));
                assertTrue(callbacks.isAlive());
                assertNull(get(controller, "mBackgroundThread"));
                assertNull(get(controller, "mBackgroundHandler"));
                assertFalse(Thread.getAllStackTraces().keySet().stream()
                        .anyMatch(thread -> "CameraCallbackRetirement".equals(thread.getName())));
                controller.startBackgroundThread();
                replacement = (HandlerThread) get(controller, "mBackgroundThread");
                assertNotSame(callbacks, replacement);
                assertNotNull(get(controller, "mBackgroundHandler"));
                Method makeStateCallback = CaptureController.class.getDeclaredMethod(
                        "makeStateCallback", int.class);
                makeStateCallback.setAccessible(true);
                CameraDevice.StateCallback stale =
                        (CameraDevice.StateCallback) makeStateCallback.invoke(controller, -1);
                CameraDevice staleDevice = mock(CameraDevice.class);
                stale.onOpened(staleDevice);
                verify(staleDevice).close();
                assertSame(replacement, get(controller, "mBackgroundThread"));
                assertNotNull(get(controller, "mBackgroundHandler"));
            } finally {
                release.countDown();
                callbacks.join(5000);
                switcher.join(5000);
                if (replacement != null) {
                    replacement.quitSafely();
                    replacement.join(5000);
                }
            }
            assertFalse(callbacks.isAlive());
            assertFalse(switcher.isAlive());
            assertTrue(replacement == null || !replacement.isAlive());
        });
    }

    @Test public void mainDispatchOutsidePreviewMonitorRemainsInline() throws Exception {
        withController((controller, executor, events, queued) -> {
            Handler main = mock(Handler.class);
            set(controller, "mMainHandler", main);
            AtomicBoolean ran = new AtomicBoolean();
            Method dispatch = CaptureController.class.getDeclaredMethod("runOnMain", Runnable.class);
            dispatch.setAccessible(true);
            try (MockedStatic<Looper> loopers = mockStatic(Looper.class)) {
                Looper ui = mock(Looper.class);
                loopers.when(Looper::getMainLooper).thenReturn(ui);
                loopers.when(Looper::myLooper).thenReturn(ui);
                dispatch.invoke(controller, (Runnable) () -> ran.set(true));
                assertTrue(ran.get());
                verify(main, never()).post(any(Runnable.class));
                assertTrue(DiagnosticWriteScope.isOrdinaryIdle());
            }
        });
    }

    @Test public void closedPreviewStateRemainsAReportedPrerequisiteFailure() throws Exception {
        withController((controller, executor, events, queued) -> {
            set(controller, "mPreviewRequestBuilder", mock(CaptureRequest.Builder.class));
            boolean processing = CaptureController.isProcessing, burst = CaptureController.burst;
            try {
                CaptureController.isProcessing = false;
                CaptureController.burst = false;
                Method mask = CaptureController.class.getDeclaredMethod("startupPrerequisiteMask");
                mask.setAccessible(true);
                controller.mState = 0;
                assertEquals(63, mask.invoke(controller));
                controller.mState = (int) get(controller, "STATE_CLOSED");
                assertEquals(55, mask.invoke(controller));
                CaptureController.isProcessing = true;
                CaptureController.burst = true;
                assertEquals(49, mask.invoke(controller));
            } finally {
                CaptureController.isProcessing = processing;
                CaptureController.burst = burst;
            }
        });
    }

    @Test public void videoStartUsesItsActualSlotGateNotPhotoCaptureState() throws Exception {
        withController((controller, executor, events, queued) -> {
            Method available = CaptureController.class.getDeclaredMethod("videoStartSlotAvailable");
            available.setAccessible(true);
            assertEquals(false, available.invoke(controller));
            set(controller, "mCameraDevice", mock(CameraDevice.class));
            controller.mState = (int) get(controller, "STATE_CLOSED");
            assertEquals(true, available.invoke(controller));
            AtomicBoolean opening = (AtomicBoolean) get(controller, "mCameraOpening");
            opening.set(true);
            assertEquals(false, available.invoke(controller));
        });
    }

    @Test public void duplicateOpenIsCoalescedAndRetiredTaskCannotClearNewOpen() throws Exception {
        withController((controller, executor, events, queued) -> {
            set(controller, "isCameraResumed", true);
            controller.openCamera(100, 100);
            controller.openCamera(100, 100);
            assertEquals(1, queued.size());
            AtomicInteger token = (AtomicInteger) get(controller, "openToken");
            token.incrementAndGet();
            queued.get(0).run();
            assertTrue(((AtomicBoolean) get(controller, "mCameraOpening")).get());
            verify(events, never()).onOpenCamera(any());
        });
    }

    @Test public void pausedSurfaceCannotQueueAnOpen() throws Exception {
        withController((controller, executor, events, queued) -> {
            controller.openCamera(100, 100);
            assertTrue(queued.isEmpty());
            assertFalse(((AtomicBoolean) get(controller, "mCameraOpening")).get());
        });
    }

    @Test public void deniedPermissionReturnsCurrentOpenSlotWithoutSetup() throws Exception {
        withController((controller, executor, events, queued) -> {
            set(controller, "isCameraResumed", true);
            controller.openCamera(100, 100);
            try (MockedStatic<ContextCompat> permission = mockStatic(ContextCompat.class)) {
                permission.when(() -> ContextCompat.checkSelfPermission(any(), anyString()))
                        .thenReturn(PackageManager.PERMISSION_DENIED);
                queued.get(0).run();
            }
            assertFalse(((AtomicBoolean) get(controller, "mCameraOpening")).get());
            verify(events, never()).onOpenCamera(any());
        });
    }

    @Test public void missingCharacteristicsNeverReachCameraManagerOpen() throws Exception {
        withSelectionController((controller, executor, events, queued, preferences) -> {
            CameraManager cameras = mock(CameraManager.class);
            set(controller, "mCameraManager", cameras);
            set(controller, "mCameraCharacteristics", null);
            ((Map<?, ?>) get(controller, "mCameraCharacteristicsMap")).clear();
            set(controller, "isCameraResumed", true);
            PhotonCamera.getSettings().mCameraID = "2";
            controller.openCamera(1080, 1920);
            try (MockedStatic<ContextCompat> permission = mockStatic(ContextCompat.class)) {
                permission.when(() -> ContextCompat.checkSelfPermission(any(), anyString()))
                        .thenReturn(PackageManager.PERMISSION_GRANTED);
                queued.get(0).run();
            }
            verify(cameras, never()).openCamera(anyString(),
                    any(CameraDevice.StateCallback.class), any(Handler.class));
            assertFalse(((AtomicBoolean) get(controller, "mCameraOpening")).get());
            assertEquals(1, ((AtomicInteger) get(controller, "disconnectRecoveries")).get());
        });
    }

    @Test public void lateOpenedDeviceIsClosedAndActualOpenPermitReturned() throws Exception {
        withController((controller, executor, events, queued) -> {
            Semaphore permit = (Semaphore) get(controller, "mCameraOpenCloseLock");
            assertTrue(permit.tryAcquire());
            Method callback = CaptureController.class.getDeclaredMethod("makeStateCallback", int.class);
            callback.setAccessible(true);
            CameraDevice.StateCallback state = (CameraDevice.StateCallback) callback.invoke(controller, -1);
            CameraDevice device = mock(CameraDevice.class);
            state.onOpened(device);
            verify(device).close();
            assertEquals(1, permit.availablePermits());
            assertNull(get(controller, "mCameraDevice"));
        });
    }

    @Test public void repeatedCameraCloseDoesNotRetainSessionSequenceEntries() throws Exception {
        withController((controller, executor, events, queued) -> {
            Map<?, ?> sequences = (Map<?, ?>) get(controller, "mRepeatingSequenceIds");
            Method put = Map.class.getMethod("put", Object.class, Object.class);
            for (int cycle = 0; cycle < 20; cycle++) {
                CameraCaptureSession session = mock(CameraCaptureSession.class);
                set(controller, "mCaptureSession", session);
                put.invoke(sequences, session, cycle);
                controller.closeCamera();
                verify(session).close();
                assertTrue(sequences.isEmpty());
                assertNull(get(controller, "mCaptureSession"));
                assertEquals(1, ((Semaphore) get(controller, "mCameraOpenCloseLock")).availablePermits());
            }
        });
    }

    @Test public void safeCaptureSessionAndRequestUsePreviewReaderAndNeverRaw() throws Exception {
        withController((controller, executor, events, queued) -> {
            Settings settings = PhotonCamera.getSettings();
            settings.selectedMode = CameraMode.PHOTO;
            settings.previewFormat = 0;
            ImageReader preview = mock(ImageReader.class);
            ImageReader raw = mock(ImageReader.class);
            Surface textureSurface = mock(Surface.class);
            Surface previewSurface = mock(Surface.class);
            Surface rawSurface = mock(Surface.class);
            when(preview.getSurface()).thenReturn(previewSurface);
            when(preview.getImageFormat()).thenReturn(ImageFormat.JPEG);
            when(raw.getSurface()).thenReturn(rawSurface);
            set(controller, "surface", textureSurface);
            set(controller, "mImageReaderPreview", preview);
            set(controller, "mImageReaderRaw", raw);
            set(controller, "mPreviewTargetFormat", ImageFormat.JPEG);
            set(controller, "mTargetFormat", ImageFormat.RAW_SENSOR);
            set(controller, "safePreviewWithoutRaw", true);

            Method configureSurfaces = CaptureController.class.getDeclaredMethod(
                    "configureSurfaces", boolean.class);
            configureSurfaces.setAccessible(true);
            @SuppressWarnings("unchecked")
            List<Surface> idle = (List<Surface>) configureSurfaces.invoke(controller, false);
            @SuppressWarnings("unchecked")
            List<Surface> capture = (List<Surface>) configureSurfaces.invoke(controller, true);
            assertEquals(List.of(textureSurface), idle);
            assertEquals(List.of(textureSurface, previewSurface), capture);
            assertFalse(capture.contains(rawSurface));

            Method addTargets = CaptureController.class.getDeclaredMethod(
                    "addStillCaptureTargets", CaptureRequest.Builder.class,
                    double.class, CameraMode.class);
            addTargets.setAccessible(true);
            List<Surface> safeTargets = new ArrayList<>();
            CaptureRequest.Builder safeBuilder = mock(CaptureRequest.Builder.class);
            doAnswer(call -> {
                safeTargets.add(call.getArgument(0));
                return null;
            }).when(safeBuilder).addTarget(any(Surface.class));
            addTargets.invoke(controller, safeBuilder, 0.001, CameraMode.PHOTO);
            assertEquals(List.of(previewSurface), safeTargets);
            assertFalse(safeTargets.contains(rawSurface));

            Method applySafeAf = CaptureController.class.getDeclaredMethod(
                    "applyRawlessProviderAutofocus", CaptureRequest.Builder.class);
            applySafeAf.setAccessible(true);
            CaptureRequest.Builder safeStillBuilder = mock(CaptureRequest.Builder.class);
            applySafeAf.invoke(controller, safeStillBuilder);
            org.mockito.ArgumentCaptor<Object> safeAfValues =
                    org.mockito.ArgumentCaptor.forClass(Object.class);
            verify(safeStillBuilder, times(3)).set(isNull(), safeAfValues.capture());
            // RAW-less recovery keeps AF running (AUTO without a continuous mode) and clears no regions.
            assertEquals(Arrays.asList(
                    CaptureRequest.CONTROL_AF_MODE_AUTO,
                    CaptureRequest.CONTROL_AF_TRIGGER_IDLE,
                    CaptureRequest.STATISTICS_FACE_DETECT_MODE_OFF), safeAfValues.getAllValues());

            when(preview.getImageFormat()).thenReturn(ImageFormat.YUV_420_888);
            List<Surface> yuvTargets = new ArrayList<>();
            CaptureRequest.Builder yuvBuilder = mock(CaptureRequest.Builder.class);
            doAnswer(call -> {
                yuvTargets.add(call.getArgument(0));
                return null;
            }).when(yuvBuilder).addTarget(any(Surface.class));
            addTargets.invoke(controller, yuvBuilder, 0.001, CameraMode.PHOTO);
            assertEquals(List.of(previewSurface), yuvTargets);

            set(controller, "mImageReaderRaw", null);
            @SuppressWarnings("unchecked")
            List<Surface> rawReaderFree = (List<Surface>) configureSurfaces.invoke(
                    controller, true);
            assertEquals(List.of(textureSurface, previewSurface), rawReaderFree);
            set(controller, "mImageReaderRaw", raw);
            set(controller, "safePreviewWithoutRaw", false);
            CaptureRequest.Builder normalAfBuilder = mock(CaptureRequest.Builder.class);
            applySafeAf.invoke(controller, normalAfBuilder);
            verifyNoInteractions(normalAfBuilder);
            @SuppressWarnings("unchecked")
            List<Surface> normal = (List<Surface>) configureSurfaces.invoke(controller, false);
            assertTrue(normal.contains(rawSurface));
            List<Surface> normalTargets = new ArrayList<>();
            CaptureRequest.Builder normalBuilder = mock(CaptureRequest.Builder.class);
            doAnswer(call -> {
                normalTargets.add(call.getArgument(0));
                return null;
            }).when(normalBuilder).addTarget(any(Surface.class));
            boolean hdr = IsoExpoSelector.HDR;
            try {
                IsoExpoSelector.HDR = true;
                addTargets.invoke(controller, normalBuilder, 0.001, CameraMode.PHOTO);
            } finally {
                IsoExpoSelector.HDR = hdr;
            }
            assertEquals(List.of(rawSurface), normalTargets);
        });
    }

    @Test public void safeCaptureArmingIsTokenOwnedAndConsumedOnce() throws Exception {
        withController((controller, executor, events, queued) -> {
            CameraDevice device = mock(CameraDevice.class);
            ImageReader preview = mock(ImageReader.class);
            ImageSaver saver = mock(ImageSaver.class);
            set(controller, "mCameraDevice", device);
            set(controller, "mImageReaderPreview", preview);
            set(controller, "mImageSaver", saver);
            Method arm = CaptureController.class.getDeclaredMethod(
                    "armSafePreviewCapture", ImageSaver.class, int.class,
                    CameraDevice.class, int.class);
            arm.setAccessible(true);
            arm.invoke(controller, saver, ImageFormat.JPEG, device,
                    ((AtomicInteger) get(controller, "openToken")).get());
            assertNotNull(get(controller, "safePreviewCapture"));

            Field listener = CaptureController.class.getDeclaredField(
                    "mOnYuvImageAvailableListener");
            listener.setAccessible(true);
            ImageReader.OnImageAvailableListener callback =
                    (ImageReader.OnImageAvailableListener) listener.get(controller);
            callback.onImageAvailable(preview);

            verify(saver).initProcess(preview);
            assertNull(get(controller, "safePreviewCapture"));

            int staleToken = ((AtomicInteger) get(controller, "openToken")).get() + 1;
            arm.invoke(controller, saver, ImageFormat.JPEG, device, staleToken);
            callback.onImageAvailable(preview);
            verify(saver, times(1)).initProcess(preview);
            verify(preview).acquireNextImage();
            assertNull(get(controller, "safePreviewCapture"));
        });
    }

    @Test public void externalCaptureArmsSaverWithActivityOwnedPrivateBase() throws Exception {
        withController((controller, executor, events, queued) -> {
            CameraActivity activity = mock(CameraActivity.class);
            ImageSaver saver = mock(ImageSaver.class);
            Path base = Paths.get("private-cache", "external-capture");
            when(activity.isExternalImageCaptureRequest()).thenReturn(true);
            when(activity.beginExternalStillCapture()).thenReturn(base);
            set(controller, "activity", activity);
            Method prepare = CaptureController.class.getDeclaredMethod(
                    "prepareExternalStillSaver", ImageSaver.class, CameraActivity.class);
            prepare.setAccessible(true);

            assertEquals(true, prepare.invoke(controller, saver, activity));
            verify(saver).prepareExternalStill(base);
            assertEquals(true, prepare.invoke(controller, saver, null));
            verifyNoMoreInteractions(saver);
        });
    }

    @Test public void coldConfigureFailureSchedulesOneRawlessProviderRecovery() throws Exception {
        withController((controller, executor, events, queued) -> {
            set(controller, "isCameraResumed", true);
            PhotonCamera.getSettings().mCameraID = "2";
            controller.onPreviewConfigureFailed(
                    ((AtomicInteger) get(controller, "openToken")).get());

            assertEquals(true, get(controller, "safePreviewWithoutRaw"));
            assertEquals(1, ((AtomicInteger) get(controller, "disconnectRecoveries")).get());
            Handler main = (Handler) get(controller, "mMainHandler");
            verify(main, times(1)).postDelayed(any(Runnable.class),
                    eq((long) getStatic(CaptureController.class, "DEVICE_RECOVERY_BASE_MS")));
            assertFalse(((LensSwitchScheduler) get(controller, "lensSwitchScheduler")).isActive());

            controller.onPreviewConfigureFailed(
                    ((AtomicInteger) get(controller, "openToken")).get());
            verify(main, times(1)).postDelayed(any(Runnable.class), anyLong());
        });
    }

    @Test public void lateCloseAcknowledgementDoesNotRetireCurrentSessionSequence() throws Exception {
        withController((controller, executor, events, queued) -> {
            Map<?, ?> sequences = (Map<?, ?>) get(controller, "mRepeatingSequenceIds");
            Method put = Map.class.getMethod("put", Object.class, Object.class);
            CameraCaptureSession retired = mock(CameraCaptureSession.class);
            CameraCaptureSession current = mock(CameraCaptureSession.class);
            put.invoke(sequences, retired, 11);
            put.invoke(sequences, current, 22);
            set(controller, "mCaptureSession", current);
            Method closed = CaptureController.class.getDeclaredMethod(
                    "acknowledgeDiagnosticSessionClosed", CameraCaptureSession.class);
            closed.setAccessible(true);
            closed.invoke(controller, retired);
            closed.invoke(controller, retired);
            assertEquals(1, sequences.size());
            assertEquals(22, sequences.get(current));
            assertSame(current, get(controller, "mCaptureSession"));
        });
    }

    @Test public void sessionReplacementRetiresOnlySupersededSequence() throws Exception {
        withController((controller, executor, events, queued) -> {
            Map<?, ?> sequences = (Map<?, ?>) get(controller, "mRepeatingSequenceIds");
            Method put = Map.class.getMethod("put", Object.class, Object.class);
            CameraCaptureSession previous = mock(CameraCaptureSession.class);
            CameraCaptureSession current = mock(CameraCaptureSession.class);
            put.invoke(sequences, previous, 11);
            put.invoke(sequences, current, 22);
            set(controller, "mCaptureSession", previous);
            Method replace = CaptureController.class.getDeclaredMethod(
                    "replaceCaptureSession", CameraCaptureSession.class);
            replace.setAccessible(true);
            replace.invoke(controller, current);
            replace.invoke(controller, current);
            assertEquals(1, sequences.size());
            assertEquals(22, sequences.get(current));
            assertSame(current, get(controller, "mCaptureSession"));
            replace.invoke(controller, new Object[]{null});
            assertTrue(sequences.isEmpty());
            assertNull(get(controller, "mCaptureSession"));
        });
    }

    @Test public void actualModelResetDistinguishesInitialUiFromNonInitialReset() throws Exception {
        withController((controller, executor, events, queued) -> {
            List<String> records = new ArrayList<>();
            try (MockedStatic<android.util.Log> log = mockStatic(android.util.Log.class)) {
                log.when(() -> android.util.Log.i(eq("PhotonStartup"), anyString()))
                        .thenAnswer(call -> { records.add(call.getArgument(1)); return 0; });
                enableRequestTrace(controller);
                int state = controller.mState;
                ManualParamModel model = new ManualParamModel();
                model.addObserver((ParamController) get(controller, "paramController"));
                try (var trace = controller.traceStartupInitialManualUi()) {
                    model.reset();
                    controller.traceStartupManualUiEnd();
                }
                model.reset();
                assertFalse(model.isManualMode());
                assertEquals(state, controller.mState);
                List<String> resets = records.stream().filter(s -> s.contains(" event=5 ")).toList();
                assertEquals(BuildConfig.CAMERA_STARTUP_TIMING ? 2 : 0, resets.size());
                if (BuildConfig.CAMERA_STARTUP_TIMING) {
                    assertTrue(resets.get(0).contains(" reason=3 "));
                    assertTrue(resets.get(1).contains(" reason=4 "));
                    assertEquals(2, records.stream().filter(s -> s.contains(" event=6 ")).count());
                    assertFalse(records.stream().anyMatch(s -> s.contains(" event=7 ")));
                } else assertTrue(records.isEmpty());
            }
        });
    }

    @Test public void actualRepeatingReplacementsJoinOriginRevisionAndAcceptedSequence() throws Exception {
        withController((controller, executor, events, queued) -> {
            List<String> records = new ArrayList<>();
            try (MockedStatic<android.util.Log> log = mockStatic(android.util.Log.class)) {
                log.when(() -> android.util.Log.i(eq("PhotonStartup"), anyString()))
                        .thenAnswer(call -> { records.add(call.getArgument(1)); return 0; });
                enableRequestTrace(controller);
                PhotonCamera.getSettings().selectedMode = CameraMode.VIDEO;
                CaptureRequest first = mock(CaptureRequest.class), second = mock(CaptureRequest.class);
                CaptureRequest.Builder builder = mock(CaptureRequest.Builder.class);
                when(builder.build()).thenReturn(first, second);
                CameraDevice device = mock(CameraDevice.class);
                CameraCaptureSession session = mock(CameraCaptureSession.class);
                when(session.getDevice()).thenReturn(device);
                when(session.setRepeatingRequest(any(), any(), any())).thenReturn(41, 42);
                controller.mPreviewRequestBuilder = builder;
                set(controller, "mCaptureSession", session);
                set(controller, "mCameraDevice", device);
                int state = controller.mState;
                try (var trace = controller.traceStartupInitialManualUi()) {
                    controller.rebuildPreviewBuilder();
                    controller.traceStartupManualUiEnd();
                }
                controller.rebuildPreviewBuilder();
                assertEquals(state, controller.mState);
                verify(session).setRepeatingRequest(eq(first), any(), any());
                verify(session).setRepeatingRequest(eq(second), any(), any());
                List<String> submitted = records.stream().filter(s -> s.contains(" event=10 ")).toList();
                assertEquals(BuildConfig.CAMERA_STARTUP_TIMING ? 2 : 0, submitted.size());
                if (BuildConfig.CAMERA_STARTUP_TIMING) {
                    assertTrue(submitted.get(0).contains(" reason=3 "));
                    assertTrue(submitted.get(0).contains(" revision=1 current_revision=1 sequence=41 latest_sequence=41 "));
                    assertTrue(submitted.get(1).contains(" reason=0 "));
                    assertTrue(submitted.get(1).contains(" revision=2 current_revision=2 sequence=42 latest_sequence=42 "));
                } else assertTrue(records.isEmpty());
            }
        });
    }

    private static void enableRequestTrace(CaptureController controller) throws Exception {
        CameraStartupTiming timing = new CameraStartupTiming();
        timing.begin();
        GLPreview preview = mock(GLPreview.class);
        when(preview.getStartupTiming()).thenReturn(timing);
        set(controller, "mTextureView", preview);
        set(controller, "startupRun", timing.currentRun());
        set(controller, "startupOpenToken", 2);
        ((AtomicInteger) get(controller, "openToken")).set(2);
        set(controller, "isCameraResumed", true);
    }

    private interface Check {
        void run(CaptureController controller, ExecutorService executor,
                 CameraEventsListener events, List<Runnable> queued) throws Exception;
    }

    private static void withController(Check check) throws Exception {
        withSelectionController((controller, executor, events, queued, preferences) ->
                check.run(controller, executor, events, queued));
    }

    private interface SelectionCheck {
        void run(CaptureController controller, ExecutorService executor,
                 CameraEventsListener events, List<Runnable> queued,
                 MockedStatic<PreferenceKeys> preferences) throws Exception;
    }

    private static void withSelectionController(SelectionCheck check) throws Exception {
        try (MockedStatic<PhotonCamera> app = mockStatic(PhotonCamera.class);
             MockedStatic<PreferenceKeys> preferences = mockStatic(PreferenceKeys.class);
             MockedConstruction<CameraManager2> managers = mockConstruction(CameraManager2.class,
                     (manager, context) -> when(manager.getCameraIdList()).thenReturn(new String[0]))) {
            app.when(() -> PhotonCamera.getInstance(any())).thenReturn(mock(PhotonCamera.class));
            app.when(PhotonCamera::getSettings).thenReturn(mock(Settings.class));
            List<Runnable> queued = new ArrayList<>();
            ExecutorService executor = mock(ExecutorService.class);
            doAnswer(call -> { queued.add(call.getArgument(0)); return null; })
                    .when(executor).execute(any(Runnable.class));
            CameraEventsListener events = mock(CameraEventsListener.class);
            CaptureController controller = new CaptureController(mock(Activity.class), executor, events);
            List<Runnable> mainTasks = new ArrayList<>();
            Handler main = mock(Handler.class);
            doAnswer(call -> {
                mainTasks.add(call.getArgument(0));
                return true;
            }).when(main).post(any(Runnable.class));
            set(controller, "mMainHandler", main);
            try {
                check.run(controller, executor, events, queued, preferences);
            } finally {
                for (int i = 0; i < mainTasks.size(); i++) mainTasks.get(i).run();
            }
        }
    }

    private static Object get(Object owner, String name) throws Exception {
        Field field = CaptureController.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }

    private static Object getStatic(Class<?> owner, String name) throws Exception {
        Field field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(null);
    }

    private static void set(Object owner, String name, Object value) throws Exception {
        Field field = CaptureController.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(owner, value);
    }
}
