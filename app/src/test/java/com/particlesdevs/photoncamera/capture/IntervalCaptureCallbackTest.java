package com.particlesdevs.photoncamera.capture;

import android.app.Activity;
import android.graphics.ImageFormat;
import android.hardware.camera2.*;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.SystemClock;
import android.util.Rational;

import com.particlesdevs.photoncamera.api.*;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.control.Gravity;
import com.particlesdevs.photoncamera.control.Gyro;
import com.particlesdevs.photoncamera.control.IntervalCaptureSequence;
import com.particlesdevs.photoncamera.manual.ParamController;
import com.particlesdevs.photoncamera.processing.*;
import com.particlesdevs.photoncamera.processing.parameters.*;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.settings.SensorConfigInjector;
import com.particlesdevs.photoncamera.settings.TunableInjector;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class IntervalCaptureCallbackTest {
    private final List<AutoCloseable> mocks = new ArrayList<>();
    private final List<Runnable> workers = new ArrayList<>();
    private final List<ImageFrame> frames = new ArrayList<>();
    private final AtomicLong clock = new AtomicLong();
    private MockedStatic<PhotonCamera> app;
    private MockedConstruction<DefaultSaver> backends;
    private CaptureController controller;
    private IntervalCaptureSequence sequence;
    private CameraEventsListener events;
    private CameraCaptureSession session;
    private CameraCaptureSession.CaptureCallback callback;
    private List<CaptureRequest> requests;
    private ImageReader reader;
    private ImageReader.OnImageAvailableListener input;
    private Handler handler;
    private Consumer<ProcessingEventsListener> nativeBody;
    private CameraCharacteristics previousCharacteristics;
    private boolean previousBurst, previousProcessing;

    private <T extends AutoCloseable> T own(T mock) {
        mocks.add(mock);
        return mock;
    }

    private Object get(Object target, String name) throws Exception {
        Field field = CaptureController.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private void set(String name, Object value) throws Exception {
        Field field = CaptureController.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(controller, value);
    }

    private void invoke(CaptureController target, String name) throws Exception {
        Method method = CaptureController.class.getDeclaredMethod(name);
        method.setAccessible(true);
        method.invoke(target);
    }

    @Before public void setup() throws Exception {
        previousCharacteristics = CaptureController.mCameraCharacteristics;
        previousBurst = CaptureController.burst;
        previousProcessing = CaptureController.isProcessing;
        app = own(mockStatic(PhotonCamera.class));
        Settings settings = mock(Settings.class);
        settings.selectedMode = CameraMode.PHOTO;
        settings.frameCount = 1;
        settings.rawSaver = 1;
        app.when(PhotonCamera::getSettings).thenReturn(settings);
        app.when(() -> PhotonCamera.getInstance(any())).thenReturn(mock(PhotonCamera.class));
        app.when(() -> PhotonCamera.getStringStatic(anyInt())).thenAnswer(call ->
                "interval-resource-" + call.getArgument(0));
        Gyro gyro = mock(Gyro.class);
        gyro.capturingNumber = 1;
        app.when(PhotonCamera::getGyro).thenReturn(gyro);
        app.when(PhotonCamera::getGravity).thenReturn(mock(Gravity.class));
        MockedStatic<SystemClock> time = own(mockStatic(SystemClock.class));
        time.when(SystemClock::elapsedRealtime).thenAnswer(call -> clock.get());
        own(mockStatic(PreferenceKeys.class));
        own(mockStatic(SensorConfigInjector.class));
        own(mockStatic(Camera2ApiAutoFix.class));
        own(mockStatic(VendorTagUtils.class));
        own(mockStatic(TunableInjector.class));
        own(mockStatic(ImagePath.class)).when(() -> ImagePath.generateNewFileName("IMG")).thenReturn("synthetic");
        own(mockStatic(FrameNumberSelector.class)).when(FrameNumberSelector::getFrames).thenReturn(1);
        own(mockStatic(IsoExpoSelector.class)).when(() -> IsoExpoSelector.GenerateExpoPair(eq(-1), any()))
                .thenReturn(new IsoExpoSelector.ExpoPair(10_000_000L, 1, 100_000_000L, 100, 100, 100, 100));
        own(mockConstruction(CameraManager2.class, (manager, context) ->
                when(manager.getCameraIdList()).thenReturn(new String[0])));
        own(mockConstruction(SubjectAutoFocus.class));
        backends = own(mockConstruction(DefaultSaver.class, (backend, context) -> {
            ProcessingEventsListener observer = (ProcessingEventsListener) context.arguments().get(0);
            doAnswer(call -> {
                Image image = call.getArgument(0);
                ImageFrame frame = mock(ImageFrame.class);
                frame.timestamp = image.getTimestamp();
                frames.add(frame);
                SaverImplementation.IMAGE_BUFFER.add(frame);
                image.close();
                return null;
            }).when(backend).addImage(any());
            doAnswer(call -> {
                observer.onProcessingFinished("before native return");
                nativeBody.accept(observer);
                return null;
            }).when(backend).runRaw(anyInt(), any(), any(), any(), any(), anyInt(), any());
        }));
        own(mockConstruction(ImageSaverSelector.class, (selector, context) ->
                when(selector.getImageSaver(anyInt(), any())).thenAnswer(call -> call.getArgument(1))));
        ExecutorService executor = mock(ExecutorService.class);
        doAnswer(call -> { workers.add(call.getArgument(0)); return null; })
                .when(executor).execute(any(Runnable.class));
        events = mock(CameraEventsListener.class);
        controller = mock(CaptureController.class, withSettings()
                .useConstructor(mock(Activity.class), executor, events).defaultAnswer(CALLS_REAL_METHODS));
        doNothing().when(controller).restartCamera();
        sequence = (IntervalCaptureSequence) get(controller, "intervalCapture");
        ParamController parameters = (ParamController) get(controller, "paramController");
        parameters.SHUTTER = -1;
        parameters.ISO = -1;
        parameters.FOCUS = -1;
        controller.mPreviewTemp = new Rational[3];
        controller.mPreviewRequestBuilder = mock(CaptureRequest.Builder.class);
        CameraDevice device = mock(CameraDevice.class);
        controller.mCameraDevice = device;
        session = mock(CameraCaptureSession.class);
        when(session.getDevice()).thenReturn(device);
        set("mCaptureSession", session);
        set("isCameraResumed", true);
        handler = mock(Handler.class);
        when(handler.post(any(Runnable.class))).thenAnswer(call -> {
            ((Runnable) call.getArgument(0)).run();
            return true;
        });
        when(handler.postDelayed(any(Runnable.class), anyLong())).thenReturn(true);
        set("mBackgroundHandler", handler);
        set("mMainHandler", handler);
        reader = mock(ImageReader.class);
        when(reader.getImageFormat()).thenReturn(ImageFormat.RAW_SENSOR);
        when(reader.getMaxImages()).thenReturn(3);
        doAnswer(call -> { input = call.getArgument(0); return null; })
                .when(reader).setOnImageAvailableListener(any(), any());
        controller.mImageReaderRaw = reader;
        CaptureController.mCameraCharacteristics = mock(CameraCharacteristics.class);
        doReturn(null, null, CameraCharacteristics.LENS_FACING_BACK, null)
                .when(CaptureController.mCameraCharacteristics).get(any());
        CaptureRequest.Builder builder = mock(CaptureRequest.Builder.class);
        when(builder.build()).thenAnswer(call -> mock(CaptureRequest.class));
        when(device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)).thenReturn(builder);
        doAnswer(call -> {
            requests = new ArrayList<>(call.getArgument(0));
            callback = call.getArgument(1);
            return 1;
        }).when(session).captureBurst(anyList(), any(), any());
        nativeBody = this::save;
        CaptureController.burst = false;
        CaptureController.isProcessing = false;
    }

    @After public void close() throws Exception {
        try {
            if (sequence != null) {
                sequence.stop();
                invoke(controller, "retireIntervalCapture");
                if (sequence.pending()) {
                    Method finish = CaptureController.class.getDeclaredMethod("finishIntervalShot", long.class, boolean.class);
                    finish.setAccessible(true);
                    finish.invoke(controller, get(controller, "intervalShot"), false);
                }
            }
            for (ImageFrame frame : SaverImplementation.IMAGE_BUFFER) if (frame != null) frame.close();
            SaverImplementation.IMAGE_BUFFER.clear();
            assertTrue("Fixture must retire every accepted scoped continuation",
                    DiagnosticWriteScope.isOrdinaryIdle());
        } finally {
            CaptureController.mCameraCharacteristics = previousCharacteristics;
            CaptureController.burst = previousBurst;
            CaptureController.isProcessing = previousProcessing;
            for (int i = mocks.size() - 1; i >= 0; i--) mocks.get(i).close();
        }
    }

    private void capture() throws Exception {
        if (!sequence.active()) {
            sequence.start(2, 1000, clock.get());
            assertTrue(sequence.acquireProcess());
        }
        set("intervalShot", sequence.begin(clock.get()));
        invoke(controller, "captureStillPicture");
        assertNotNull(callback);
    }

    @Test public void invalidManualFocusRetiresTheIntervalBeforeSubmissionAndAllowsANewSequence()
            throws Exception {
        ParamController parameters = (ParamController) get(controller, "paramController");
        parameters.FOCUS = Float.NaN;
        for (CameraMode mode : new CameraMode[]{CameraMode.PHOTO, CameraMode.NIGHT}) {
            PhotonCamera.getSettings().selectedMode = mode;
            sequence.start(2, 1000, clock.get());
            assertTrue(sequence.acquireProcess());
            set("intervalShot", sequence.begin(clock.get()));
            CaptureController.burst = true;

            invoke(controller, "captureStillPicture");

            assertFalse(controller.hasIntervalCapture());
            assertFalse(IntervalCaptureSequence.processBusy());
            assertFalse(sequence.pending());
            assertEquals(0, sequence.state().completed());
            assertEquals(0L, get(controller, "intervalShot"));
            assertFalse(CaptureController.burst);
            assertTrue(Float.isNaN(parameters.FOCUS));
            assertNull(callback);
            assertTrue(workers.isEmpty());
            assertTrue(backends.constructed().isEmpty());
            verify(events).onProcessingError("Invalid manual still focus distance");
            verify(events).onCaptureSequenceCompleted(null);
            clearInvocations(events);
        }
        verify(session, never()).captureBurst(anyList(), any(), any());
        verify(handler, never()).postDelayed(any(Runnable.class), anyLong());
        verify(reader, never()).close();

        parameters.FOCUS = -1;
        capture();
        assertTrue(sequence.pending());
        assertTrue(IntervalCaptureSequence.processBusy());
        verify(session).captureBurst(anyList(), any(), any());
    }

    private void frame(long timestamp) {
        CaptureRequest request = requests.get(0);
        callback.onCaptureStarted(session, request, timestamp, 10);
        Image image = mock(Image.class);
        when(image.getTimestamp()).thenReturn(timestamp);
        when(image.getFormat()).thenReturn(ImageFormat.RAW_SENSOR);
        when(reader.acquireNextImage()).thenReturn(image);
        input.onImageAvailable(reader);
        TotalCaptureResult result = mock(TotalCaptureResult.class);
        when(result.getRequest()).thenReturn(request);
        when(result.getFrameNumber()).thenReturn(10L);
        doReturn(timestamp, 100, 10_000_000L).when(result).get(any());
        callback.onCaptureCompleted(session, request, result);
    }

    private void queue() {
        callback.onCaptureSequenceCompleted(session, 1, 10);
        assertEquals(1, workers.size());
    }

    private void save(ProcessingEventsListener observer) {
        observer.notifyImageSavedStatus(true, Paths.get("synthetic.dng"));
        observer.notifyImageSavedStatus(true, Paths.get("synthetic.jpg"));
    }

    @Test public void panoramaOneShotUsesTheOwnedStillBurstSubmissionPath() throws Exception {
        PhotonCamera.getSettings().selectedMode = CameraMode.PANORAMA;
        PanoramaCaptureSession panorama = new PanoramaCaptureSession(
                PanoramaCaptureSpec.phoneSweep(70d));
        Path workspace = Files.createTempDirectory("photon-panorama-callback-");
        Field workspaces = CaptureController.class.getDeclaredField("panoramaWorkspaces");
        workspaces.setAccessible(true);
        ((java.util.Map<PanoramaCaptureSession, Path>) workspaces.get(controller))
                .put(panorama, workspace);
        set("panoramaCapture", panorama);
        sequence.startOneShot(clock.get());
        assertTrue(sequence.acquireProcess());
        set("intervalShot", sequence.begin(clock.get()));
        set("intervalMode", CameraMode.PANORAMA);

        invoke(controller, "captureStillPicture");

        assertNotNull(callback);
        assertEquals(1, requests.size());
        verify(session).captureBurst(anyList(), same(callback), same(handler));
        invoke(controller, "cancelPanoramaCapture");
        assertFalse(Files.exists(workspace));
    }

    @Test public void actualCaptureCallbacksAndRealSaverStopNormallyAfterExactlyTwoSavedShots() throws Exception {
        capture();
        frame(100);
        queue();
        workers.remove(0).run();
        assertTrue(sequence.active());
        assertEquals(1, sequence.state().completed());
        clock.set(1000);
        capture();
        frame(200);
        queue();
        workers.remove(0).run();
        assertFalse(sequence.busy());
        assertFalse(IntervalCaptureSequence.processBusy());
        assertEquals(2, sequence.state().completed());
        verify(session, times(2)).captureBurst(anyList(), any(), any());
    }

    @Test public void publicStartAndScheduledSecondShotAutoStopAfterTwoActualCallbackSaves() throws Exception {
        List<Runnable> scheduled = new ArrayList<>();
        doReturn(0).when(controller).getIntervalCaptureUnavailableReason();
        doNothing().when(controller).rebuildPreviewBuilder();
        when(handler.postDelayed(any(Runnable.class), anyLong())).thenAnswer(call -> {
            scheduled.add(call.getArgument(0));
            return true;
        });
        Field state = CaptureController.class.getDeclaredField("STATE_PREVIEW");
        state.setAccessible(true);
        set("mState", state.getInt(null));
        CameraCaptureSession.CaptureCallback preview =
                (CameraCaptureSession.CaptureCallback) get(controller, "mCaptureCallback");
        Field callbackOwner = preview.getClass().getDeclaredField("this$0");
        callbackOwner.setAccessible(true);
        assertSame(controller, callbackOwner.get(preview));
        controller.startIntervalCapture(2, 1000);
        assertTrue(sequence.pending());
        assertTrue(workers.isEmpty());
        Field waiting = CaptureController.class.getDeclaredField("STATE_WAITING_NON_PRECAPTURE");
        waiting.setAccessible(true);
        assertEquals(waiting.getInt(null), controller.mState);
        doReturn(null, null, CameraCharacteristics.LENS_FACING_BACK, null)
                .when(CaptureController.mCameraCharacteristics).get(any());
        preview.onCaptureProgressed(session, mock(CaptureRequest.class), mock(CaptureResult.class));
        assertNotNull(requests);
        frame(100);
        queue();
        workers.remove(0).run();
        assertEquals(1, sequence.state().completed());
        assertEquals(1, scheduled.size());
        clock.set(1000);
        scheduled.remove(0).run();
        assertEquals(waiting.getInt(null), controller.mState);
        doReturn(null, null, CameraCharacteristics.LENS_FACING_BACK, null)
                .when(CaptureController.mCameraCharacteristics).get(any());
        preview.onCaptureProgressed(session, mock(CaptureRequest.class), mock(CaptureResult.class));
        frame(200);
        queue();
        workers.remove(0).run();
        assertEquals(2, sequence.state().completed());
        assertFalse(sequence.busy());
        assertFalse(IntervalCaptureSequence.processBusy());
        assertTrue(scheduled.isEmpty());
        verify(session, times(2)).captureBurst(anyList(), any(), any());
        assertTrue(DiagnosticWriteScope.isOrdinaryIdle());
    }

    @Test public void realSequenceAbortClosesOwnedFramesAndReaderBeforeReleasingAdmission() throws Exception {
        capture();
        frame(100);
        ImageReader.OnImageAvailableListener late = input;
        doAnswer(call -> {
            assertTrue(IntervalCaptureSequence.processBusy());
            verify(frames.get(0)).close();
            return null;
        }).when(reader).close();
        callback.onCaptureSequenceAborted(session, 1);
        assertFalse(sequence.busy());
        verify(reader).close();
        clearInvocations(reader);
        late.onImageAvailable(reader);
        verify(reader, never()).acquireNextImage();
        assertTrue(SaverImplementation.IMAGE_BUFFER.isEmpty());
    }

    @Test public void ordinaryNightActualReturnFencesReplacementPublicIntervalAfterEarlyFinishedCallback() throws Exception {
        ProcessingEventsListener observer = mock(ProcessingEventsListener.class);
        ImageSaver ordinary = new ImageSaver(observer);
        NightStackPolicy policy = mock(NightStackPolicy.class);
        when(policy.enabled()).thenReturn(true);
        ordinary.setNightPolicy(policy);
        CaptureRequest request = mock(CaptureRequest.class);
        when(request.getTag()).thenReturn(policy);
        ImageFrame oldFrame = mock(ImageFrame.class);
        SaverImplementation.IMAGE_BUFFER.add(oldFrame);
        DefaultSaver backend = backends.constructed().get(backends.constructed().size() - 1);
        CaptureController replacement = new CaptureController(mock(Activity.class),
                mock(ExecutorService.class), mock(CameraEventsListener.class));
        replacement.mCameraDevice = mock(CameraDevice.class);
        replacement.mPreviewRequestBuilder = mock(CaptureRequest.Builder.class);
        for (String name : new String[]{"mCaptureSession", "mBackgroundHandler", "isCameraResumed",
                "mTargetFormat", "mConfiguredRawSize", "mState"}) {
            Field field = CaptureController.class.getDeclaredField(name);
            field.setAccessible(true);
            Object value;
            switch (name) {
                case "mCaptureSession": value = session; break;
                case "mBackgroundHandler": value = handler; break;
                case "isCameraResumed": value = true; break;
                case "mTargetFormat": value = ImageFormat.RAW_SENSOR; break;
                case "mConfiguredRawSize": value = new android.util.Size(4000, 3000); break;
                default:
                    Field preview = CaptureController.class.getDeclaredField("STATE_PREVIEW");
                    preview.setAccessible(true);
                    value = preview.getInt(null);
            }
            field.set(replacement, value);
        }
        when(CaptureController.mCameraCharacteristics.get(any())).thenReturn(CameraCharacteristics.LENS_FACING_BACK);
        assertEquals(0, replacement.getIntervalCaptureUnavailableReason());
        doAnswer(call -> {
            observer.onProcessingFinished("early ordinary finish");
            CaptureController.isProcessing = false;
            assertTrue(IntervalCaptureSequence.rawProcessingBusy());
            assertThrows(IllegalStateException.class, () -> replacement.startIntervalCapture(2, 1000));
            verify(oldFrame, never()).close();
            return null;
        }).when(backend).runRaw(anyInt(), any(), any(), any(), any(), anyInt(), any());
        doAnswer(call -> {
            assertTrue(IntervalCaptureSequence.rawProcessingBusy());
            assertThrows(IllegalStateException.class, () -> replacement.startIntervalCapture(2, 1000));
            return null;
        }).when(oldFrame).close();
        ordinary.runRaw(null, null, request, new ArrayList<>(), 0, new java.util.HashMap<>());
        verify(observer).onProcessingFinished("early ordinary finish");
        verify(oldFrame).close();
        assertTrue(SaverImplementation.IMAGE_BUFFER.isEmpty());
        assertFalse(IntervalCaptureSequence.rawProcessingBusy());
        assertEquals(0, replacement.getIntervalCaptureUnavailableReason());
    }

    @Test public void queuedSaverCanRetireWithoutRunningNativeOrConsumingLateImages() throws Exception {
        capture();
        frame(100);
        queue();
        ImageReader.OnImageAvailableListener late = input;
        StillCaptureCompletion completion = (StillCaptureCompletion) get(controller, "intervalCompletionObserver");
        invoke(controller, "retireIntervalCapture");
        assertFalse(IntervalCaptureSequence.processBusy());
        completion.onProcessingStarted("late queued start");
        completion.onProcessingError("late queued failure");
        workers.remove(0).run();
        late.onImageAvailable(reader);
        verify(events, never()).onProcessingStarted("late queued start");
        verify(events, never()).onProcessingError("late queued failure");
        verify(backends.constructed().get(0), never()).runRaw(anyInt(), any(), any(), any(), any(), anyInt(), any());
        verify(frames.get(0)).close();
        assertTrue(SaverImplementation.IMAGE_BUFFER.isEmpty());
    }

    @Test public void runningSaverAndDeferredReaderExcludeARealReplacementControllerUntilReturn() throws Exception {
        capture();
        frame(100);
        queue();
        nativeBody = observer -> {
            try {
                controller.closeCamera();
                verify(reader, never()).close();
                verify(frames.get(0), never()).close();
                CaptureController replacement = new CaptureController(mock(Activity.class),
                        mock(ExecutorService.class), mock(CameraEventsListener.class));
                app.when(PhotonCamera::getCaptureController).thenReturn(replacement);
                CaptureController.isProcessing = false;
                assertTrue(replacement.hasIntervalCapture());
                replacement.takePicture();
                invoke(replacement, "captureStillPicture");
                assertEquals(1, backends.constructed().size());
                assertTrue(IntervalCaptureSequence.processBusy());
                save(observer);
            } catch (Exception error) {
                throw new AssertionError(error);
            }
        };
        workers.remove(0).run();
        verify(reader).close();
        verify(frames.get(0)).close();
        assertFalse(IntervalCaptureSequence.processBusy());
    }

    @Test public void actualSubmissionExceptionRetiresImagesAlreadyDeliveredByTheOwnedListener() throws Exception {
        doAnswer(call -> {
            requests = new ArrayList<>(call.getArgument(0));
            callback = call.getArgument(1);
            frame(100);
            throw new IllegalStateException("synthetic submission failure");
        }).when(session).captureBurst(anyList(), any(), any());
        capture();
        assertFalse(sequence.busy());
        verify(frames.get(0)).close();
        verify(reader).close();
        verify(backends.constructed().get(0), never()).runRaw(anyInt(), any(), any(), any(), any(), anyInt(), any());
        assertTrue(SaverImplementation.IMAGE_BUFFER.isEmpty());
    }

    @Test public void cameraAccessSubmissionFailureAlsoRetiresTheOwnedInput() throws Exception {
        doAnswer(call -> {
            requests = new ArrayList<>(call.getArgument(0));
            callback = call.getArgument(1);
            frame(100);
            throw new CameraAccessException(CameraAccessException.CAMERA_ERROR);
        }).when(session).captureBurst(anyList(), any(), any());
        capture();
        assertFalse(sequence.busy());
        verify(frames.get(0)).close();
        verify(reader).close();
        assertTrue(SaverImplementation.IMAGE_BUFFER.isEmpty());
    }

    @Test public void outputFailureCannotAdvanceTheActualCaptureOrLeaveItsInputReusable() throws Exception {
        capture();
        frame(100);
        queue();
        nativeBody = observer -> {
            observer.notifyImageSavedStatus(true, Paths.get("synthetic.dng"));
            observer.notifyImageSavedStatus(false, Paths.get("synthetic.jpg"));
        };
        workers.remove(0).run();
        assertFalse(sequence.busy());
        assertEquals(0, sequence.state().completed());
        verify(reader).close();
        verify(controller).restartCamera();
        verify(events).notifyImageSavedStatus(false, Paths.get("synthetic.jpg"));
    }

    @Test public void abortDuringRealSaverExecutionCannotReleaseItsBuffersBeforeReturn() throws Exception {
        capture();
        frame(100);
        queue();
        nativeBody = observer -> {
            callback.onCaptureSequenceAborted(session, 1);
            assertTrue(sequence.pending());
            assertTrue(IntervalCaptureSequence.processBusy());
            verify(frames.get(0), never()).close();
            verify(reader, never()).close();
            save(observer);
        };
        workers.remove(0).run();
        assertFalse(sequence.busy());
        assertEquals(0, sequence.state().completed());
        verify(frames.get(0)).close();
        verify(reader).close();
    }

    @Test public void failedReaderRetirementKeepsReplacementAdmissionBlocked() throws Exception {
        capture();
        frame(100);
        queue();
        nativeBody = observer -> {
            controller.closeCamera();
            save(observer);
        };
        doThrow(new IllegalStateException("synthetic close failure")).when(reader).close();
        try {
            workers.remove(0).run();
            assertTrue(sequence.pending());
            assertTrue(IntervalCaptureSequence.processBusy());
            verify(events).onProcessingError(
                    "interval-resource-" + R.string.interval_capture_input_not_retired);
        } finally {
            doNothing().when(reader).close();
        }
    }
}
