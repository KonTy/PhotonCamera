package com.particlesdevs.photoncamera.capture;

import android.app.Activity;
import android.content.pm.PackageManager;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CaptureRequest;

import androidx.core.content.ContextCompat;

import com.particlesdevs.photoncamera.api.CameraEventsListener;
import com.particlesdevs.photoncamera.api.CameraManager2;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.BuildConfig;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.circularbarlib.control.ManualParamModel;
import com.particlesdevs.photoncamera.manual.ParamController;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.ui.camera.views.viewfinder.GLPreview;
import com.particlesdevs.photoncamera.util.CameraStartupTiming;

import org.junit.Test;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class StartupOpenLifecycleTest {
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
            check.run(controller, executor, events, queued);
        }
    }

    private static Object get(Object owner, String name) throws Exception {
        Field field = CaptureController.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }

    private static void set(Object owner, String name, Object value) throws Exception {
        Field field = CaptureController.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(owner, value);
    }
}
