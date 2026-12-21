package com.particlesdevs.photoncamera.capture;

import android.app.Activity;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CaptureFailure;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.TotalCaptureResult;
import android.media.MediaRecorder;
import android.os.Handler;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.api.CameraEventsListener;
import com.particlesdevs.photoncamera.api.CameraManager2;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.app.ScreenOffRecordingGuard;
import com.particlesdevs.photoncamera.app.ScreenOffRecordingLease;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.settings.SensorConfigInjector;
import com.particlesdevs.photoncamera.processing.encoder.VideoLab;
import com.particlesdevs.photoncamera.processing.ImagePath;
import com.particlesdevs.photoncamera.processing.hyperlapse.HyperlapseMoviePipeline;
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
    private CaptureRequest.Builder cadenceBuilder;
    private Object cadenceRequestTag;
    private ExecutorService executor;
    private Activity activity;

    @Before public void setUp() throws Exception {
        app = mockStatic(PhotonCamera.class);
        android.content.Context appContext = mock(android.content.Context.class, org.mockito.Mockito.RETURNS_DEEP_STUBS);
        app.when(PhotonCamera::getAppContext).thenReturn(appContext);
        preferences = mockStatic(PreferenceKeys.class);
        app.when(() -> PhotonCamera.getInstance(any())).thenReturn(mock(PhotonCamera.class));
        Settings settings = mock(Settings.class);
        settings.selectedMode = CameraMode.VIDEO;
        app.when(PhotonCamera::getSettings).thenReturn(settings);
        managers = mockConstruction(CameraManager2.class, (manager, context) ->
                when(manager.getCameraIdList()).thenReturn(new String[0]));
        activity = mock(Activity.class);
        doAnswer(call -> { ((Runnable) call.getArgument(0)).run(); return null; })
                .when(activity).runOnUiThread(any());
        events = mock(CameraEventsListener.class);
        executor = mock(ExecutorService.class);
        controller = new CaptureController(activity, executor, events);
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

    @Test public void finalizedHyperlapseOwnsOneRenderJobWithoutPublishingTheSource()
            throws Exception {
        Object input = get(attempt, "input");
        HyperlapseCaptureSpec spec = new HyperlapseCaptureSpec(
                8, 30, 1920, 1080, 30_000_000, true);
        set(input, "hyperlapse", true);
        set(input, "hyperlapseSpec", spec);
        set(attempt, "started", true);
        java.nio.file.Path source = java.nio.file.Files.createTempFile(
                "hyperlapse-source-", ".mp4");
        java.nio.file.Path rendered = source.resolveSibling("hyperlapse-final.mp4");
        File original = source.toFile();
        set(attempt, "output", original);
        when(activity.getCacheDir()).thenReturn(original.getParentFile());
        try (MockedStatic<ImagePath> paths = mockStatic(ImagePath.class)) {
            paths.when(() -> ImagePath.newHyperlapseFilePath(org.mockito.ArgumentMatchers.anyInt())).thenReturn(rendered);

            controller.VideoEnd();

            assertTrue(controller.hasHyperlapseRender());
            verify(events).onProcessingStarted("Rendering hyperlapse");
            verify(events, never()).onRequestTriggerMediaScanner(any());
            verify(executor).submit(any(Runnable.class));
            controller.cancelHyperlapseRender();
            assertTrue(java.nio.file.Files.exists(source));
        } finally {
            java.nio.file.Files.deleteIfExists(rendered);
            java.nio.file.Files.deleteIfExists(source);
        }
    }

    @Test public void completedHyperlapsePublishesOutputAndRetainsOriginalSource()
            throws Exception {
        Object input = get(attempt, "input");
        set(input, "hyperlapse", true);
        set(input, "hyperlapseSpec", new HyperlapseCaptureSpec(
                4, 30, 1920, 1080, 30_000_000, true));
        set(attempt, "started", true);
        java.nio.file.Path source = java.nio.file.Files.createTempFile(
                "hyperlapse-success-source-", ".mp4");
        java.nio.file.Path rendered = source.resolveSibling("hyperlapse-success.mp4");
        set(attempt, "output", source.toFile());
        when(activity.getCacheDir()).thenReturn(source.toFile().getParentFile());
        org.mockito.ArgumentCaptor<Runnable> submitted =
                org.mockito.ArgumentCaptor.forClass(Runnable.class);
        try (MockedStatic<ImagePath> paths = mockStatic(ImagePath.class);
             MockedStatic<HyperlapseMoviePipeline> pipeline =
                     mockStatic(HyperlapseMoviePipeline.class)) {
            paths.when(() -> ImagePath.newHyperlapseFilePath(org.mockito.ArgumentMatchers.anyInt())).thenReturn(rendered);
            pipeline.when(() -> HyperlapseMoviePipeline.encode(
                            eq(source), eq(rendered), any(), any(), any(), any(),
                            anyList(), any()))
                    .thenAnswer(call -> {
                        java.nio.file.Files.createFile(rendered);
                        return rendered;
                    });

            controller.VideoEnd();
            verify(executor).submit(submitted.capture());
            submitted.getValue().run();

            assertFalse(controller.hasHyperlapseRender());
            assertTrue(java.nio.file.Files.exists(source));
            assertTrue(java.nio.file.Files.exists(rendered));
            verify(events, times(2)).onRequestTriggerMediaScanner(any());
            verify(events).onProcessingFinished("Hyperlapse saved; original retained");
        } finally {
            java.nio.file.Files.deleteIfExists(rendered);
            java.nio.file.Files.deleteIfExists(source);
        }
    }

    @Test public void cancellationAfterEncoderReturnWinsThePublicationRace()
            throws Exception {
        Object input = get(attempt, "input");
        set(input, "hyperlapse", true);
        set(input, "hyperlapseSpec", new HyperlapseCaptureSpec(
                4, 30, 1920, 1080, 30_000_000, true));
        set(attempt, "started", true);
        java.nio.file.Path source = java.nio.file.Files.createTempFile(
                "hyperlapse-race-source-", ".mp4");
        java.nio.file.Path rendered = source.resolveSibling("hyperlapse-race.mp4");
        set(attempt, "output", source.toFile());
        when(activity.getCacheDir()).thenReturn(source.toFile().getParentFile());
        org.mockito.ArgumentCaptor<Runnable> submitted =
                org.mockito.ArgumentCaptor.forClass(Runnable.class);
        try (MockedStatic<ImagePath> paths = mockStatic(ImagePath.class);
             MockedStatic<HyperlapseMoviePipeline> pipeline =
                     mockStatic(HyperlapseMoviePipeline.class)) {
            paths.when(() -> ImagePath.newHyperlapseFilePath(org.mockito.ArgumentMatchers.anyInt())).thenReturn(rendered);
            pipeline.when(() -> HyperlapseMoviePipeline.encode(
                            eq(source), eq(rendered), any(), any(), any(), any(),
                            anyList(), any()))
                    .thenAnswer(call -> {
                        java.nio.file.Files.createFile(rendered);
                        controller.cancelHyperlapseRender();
                        return rendered;
                    });

            controller.VideoEnd();
            verify(executor).submit(submitted.capture());
            submitted.getValue().run();

            assertFalse(controller.hasHyperlapseRender());
            assertTrue(java.nio.file.Files.exists(source));
            assertFalse(java.nio.file.Files.exists(rendered));
            verify(events).onProcessingFinished(
                    "Hyperlapse cancelled; original video saved");
            verify(events, times(1)).onRequestTriggerMediaScanner(any());
        } finally {
            java.nio.file.Files.deleteIfExists(rendered);
            java.nio.file.Files.deleteIfExists(source);
        }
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

    @Test public void actualCompletedCallbackUsesOwnedCadenceBeforeUnrelatedPreviewProcessing() throws Exception {
        VideoCaptureCadence cadence = spy(prepareCadence());
        set(attempt, "cadence", cadence);
        set(attempt, "started", true);
        RuntimeException boundary = new IllegalStateException("test boundary after actual cadence callback");
        doAnswer(call -> {
            call.callRealMethod();
            throw boundary;
        }).when(cadence).completed(anyBoolean(), anyBoolean(), anyBoolean(), anyInt(),
                anyLong(), nullable(Long.class), nullable(Long.class));
        CaptureRequest request = recorderRequest();
        TotalCaptureResult result = mock(TotalCaptureResult.class);
        when(result.getFrameNumber()).thenReturn(10L);
        when(result.getSequenceId()).thenReturn(7);
        assertSame(boundary, assertThrows(RuntimeException.class,
                () -> recordingCallback().onCaptureCompleted(session, request, result)));
        String report = cadence.finish(false);
        assertTrue(report.contains("active_frames=1"));
        assertTrue(report.contains("non_repeating_active_frames=0"));
        assertTrue(DiagnosticWriteScope.isOrdinaryIdle());
    }

    @Test public void previewPauseNoticeUsesStartedOwnedInputNotMutablePreferences() throws Exception {
        Object input = get(attempt, "input");
        set(input, "eightK", true);
        set(input, "lab", true);
        set(input, "labRequest", new VideoLab.Request(
                "7680x4320", "30", "50", "hlg10", true, true));
        assertFalse(controller.isRecorderOnlyEightKRecording());
        set(attempt, "started", true);
        assertTrue(controller.isRecorderOnlyEightKRecording());
        set(attempt, "closing", true);
        assertFalse(controller.isRecorderOnlyEightKRecording());
        set(attempt, "closing", false);
        set(input, "labRequest", new VideoLab.Request(
                "7680x4320", "30", "50", "hlg10", true, false));
        assertFalse(controller.isRecorderOnlyEightKRecording());
        set(input, "labRequest", new VideoLab.Request(
                "7680x4320", "30", "50", "hdr10", true, true));
        ((AtomicInteger) get(controller, "mVideoGeneration")).incrementAndGet();
        assertFalse(controller.isRecorderOnlyEightKRecording());
    }

    @Test public void screenOffRecorderLeaseRetainsSessionAndResumesWithoutReopen() throws Exception {
        Object input = get(attempt, "input");
        set(input, "screenOffRecordOnly", true);
        set(attempt, "started", true);
        set(controller, "isCameraResumed", true);
        int openToken = ((AtomicInteger) get(controller, "openToken")).get();

        assertTrue(controller.pauseForScreenOffRecording());
        assertTrue(controller.isRecorderOnlyScreenOffRecording());
        assertFalse((Boolean) get(controller, "cameraDisplayActive"));

        controller.resumeCamera();
        assertTrue((Boolean) get(controller, "cameraDisplayActive"));
        assertTrue((Boolean) get(controller, "isCameraResumed"));
        assertEquals(openToken, ((AtomicInteger) get(controller, "openToken")).get());
        assertFalse(((java.util.concurrent.atomic.AtomicBoolean)
                get(controller, "mCameraOpening")).get());
    }

    @Test public void screenOffRecorderWaitsForForegroundPromotionAcknowledgement()
            throws Exception {
        Object input = get(attempt, "input");
        set(input, "screenOffRecordOnly", true);
        set(input, "bitrateMbps", 20);
        set(input, "audioKbps", 128);
        set(attempt, "prepared", true);
        Handler ticker = mock(Handler.class);
        when(ticker.post(any(Runnable.class))).thenReturn(true);
        set(controller, "mVideoRecTickHandler", ticker);
        java.util.concurrent.atomic.AtomicReference<Runnable> promoted =
                new java.util.concurrent.atomic.AtomicReference<>();
        try (MockedStatic<ScreenOffRecordingLease> lease =
                     mockStatic(ScreenOffRecordingLease.class)) {
            lease.when(() -> ScreenOffRecordingLease.start(
                    eq(activity), anyBoolean(), anyLong(), any(), any()))
                    .thenAnswer(call -> {
                        promoted.set(call.getArgument(3));
                        return true;
                    });
            lease.when(ScreenOffRecordingLease::isActive).thenReturn(true);

            invoke("startVideoRecorder", new Class<?>[]{attemptType}, attempt);
            verify(recorder, never()).start();
            assertNotNull(promoted.get());

            promoted.get().run();
            verify(recorder).start();
            assertTrue((Boolean) get(attempt, "started"));
        }
    }

    @Test public void screenOffGuardrailFailureStopsAndNeverPublishes() throws Exception {
        Object input = get(attempt, "input");
        set(input, "screenOffRecordOnly", true);
        set(input, "bitrateMbps", 20);
        set(input, "audioKbps", 128);
        set(attempt, "started", true);
        set(attempt, "output", null);
        try (MockedStatic<ScreenOffRecordingLease> lease =
                     mockStatic(ScreenOffRecordingLease.class)) {
            lease.when(() -> ScreenOffRecordingLease.runningAdmission(
                            same(activity), anyBoolean(), anyLong(), anyLong()))
                    .thenReturn(ScreenOffRecordingGuard.Admission.reject(
                            "thermal limit"));

            invoke("tickVideoRec", new Class<?>[0]);

            verify(recorder).stop();
            verify(recorder).release();
            verify(events, never()).onRequestTriggerMediaScanner(any());
            verify(events, never()).onVideoRecordingTick(
                    anyLong(), anyLong(), anyLong());
        }
    }

    @Test public void failedScreenOffStopDeletesPrivateTemporaryWithoutPublication()
            throws Exception {
        Object input = get(attempt, "input");
        set(input, "screenOffRecordOnly", true);
        set(attempt, "started", true);
        java.nio.file.Path temporary =
                java.nio.file.Files.createTempFile("screen-off-private-", ".mp4");
        java.nio.file.Path destination = temporary.resolveSibling(
                "screen-off-published.mp4");
        set(attempt, "output", temporary.toFile());
        set(attempt, "publicationDestination", destination);
        doThrow(new IllegalStateException("stop failed")).when(recorder).stop();

        try (MockedStatic<ScreenOffRecordingLease> lease =
                     mockStatic(ScreenOffRecordingLease.class)) {
            controller.VideoEnd();
            assertFalse(java.nio.file.Files.exists(temporary));
            assertFalse(java.nio.file.Files.exists(destination));
            assertNull(get(controller, "mVideoAttempt"));
            verify(events, never()).onRequestTriggerMediaScanner(any());
        } finally {
            java.nio.file.Files.deleteIfExists(temporary);
            java.nio.file.Files.deleteIfExists(destination);
        }
    }

    @Test public void successfulScreenOffStopPublishesOneCompleteOwnedFile() throws Exception {
        Object input = get(attempt, "input");
        set(input, "screenOffRecordOnly", true);
        set(attempt, "started", true);
        java.nio.file.Path temporary =
                java.nio.file.Files.createTempFile("screen-off-owned-", ".mp4");
        java.nio.file.Files.write(temporary, "finalized".getBytes(
                java.nio.charset.StandardCharsets.UTF_8));
        java.nio.file.Path destination = temporary.resolveSibling(
                "screen-off-final.mp4");
        set(attempt, "output", temporary.toFile());
        set(attempt, "publicationDestination", destination);

        try (MockedStatic<ScreenOffRecordingLease> lease =
                     mockStatic(ScreenOffRecordingLease.class)) {
            controller.VideoEnd();
            assertFalse(java.nio.file.Files.exists(temporary));
            assertEquals("finalized", new String(
                    java.nio.file.Files.readAllBytes(destination),
                    java.nio.charset.StandardCharsets.UTF_8));
            verify(events).onRequestTriggerMediaScanner(
                    android.net.Uri.fromFile(destination.toFile()));
        } finally {
            java.nio.file.Files.deleteIfExists(temporary);
            java.nio.file.Files.deleteIfExists(destination);
        }
    }

    @Test public void successfulSlowMotionPublishesOneFileWithOwnedTimingMetadata()
            throws Exception {
        Object input = get(attempt, "input");
        set(input, "lab", true);
        set(input, "screenOffRecordOnly", false);
        set(input, "labRequest", new com.particlesdevs.photoncamera.processing.encoder.VideoLab.Request(
                "1920x1080", "240", "15", "sdr8", false, true, true));
        set(input, "highSpeedFps", new android.util.Range<>(240, 240));
        set(attempt, "started", true);
        java.nio.file.Path temporary =
                java.nio.file.Files.createTempFile("slow-motion-private-", ".mp4");
        java.nio.ByteBuffer header = java.nio.ByteBuffer.allocate(12)
                .putInt(12)
                .put("ftyp".getBytes(java.nio.charset.StandardCharsets.US_ASCII))
                .put("isom".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        java.nio.file.Files.write(temporary, header.array());
        java.nio.file.Path destination = temporary.resolveSibling(
                "slow-motion-final.mp4");
        set(attempt, "output", temporary.toFile());
        set(attempt, "publicationDestination", destination);

        controller.VideoEnd();

        assertFalse(java.nio.file.Files.exists(temporary));
        assertTrue(java.nio.file.Files.exists(destination));
        var metadata = SlowMotionMp4Metadata.read(destination);
        assertEquals(240, metadata.get("captureFpsRequested").getAsInt());
        assertEquals(30, metadata.get("playbackFps").getAsInt());
        assertEquals("CAMERA2_CONSTRAINED_HIGH_SPEED",
                metadata.get("captureSessionOwner").getAsString());
        verify(events).onRequestTriggerMediaScanner(
                android.net.Uri.fromFile(destination.toFile()));
        java.nio.file.Files.deleteIfExists(destination);
    }

    @Test public void failedSlowMotionStopDeletesPrivateTemporaryBeforePublication()
            throws Exception {
        Object input = get(attempt, "input");
        set(input, "lab", true);
        set(input, "screenOffRecordOnly", false);
        set(input, "labRequest", new com.particlesdevs.photoncamera.processing.encoder.VideoLab.Request(
                "1280x720", "240", "15", "sdr8", false, true, true));
        set(attempt, "started", true);
        java.nio.file.Path temporary =
                java.nio.file.Files.createTempFile("slow-motion-failed-", ".mp4");
        java.nio.file.Path destination = temporary.resolveSibling(
                "slow-motion-failed-final.mp4");
        set(attempt, "output", temporary.toFile());
        set(attempt, "publicationDestination", destination);
        doThrow(new IllegalStateException("stop failed")).when(recorder).stop();

        controller.VideoEnd();

        assertFalse(java.nio.file.Files.exists(temporary));
        assertFalse(java.nio.file.Files.exists(destination));
        verify(events, never()).onRequestTriggerMediaScanner(any());
    }

    @Test public void slowMotionMetadataFailureCannotPublishAnUnqualifiedContainer()
            throws Exception {
        Object input = get(attempt, "input");
        set(input, "lab", true);
        set(input, "screenOffRecordOnly", false);
        set(input, "labRequest", new com.particlesdevs.photoncamera.processing.encoder.VideoLab.Request(
                "1920x1080", "240", "15", "sdr8", false, true, true));
        set(input, "highSpeedFps", new android.util.Range<>(240, 240));
        set(attempt, "started", true);
        java.nio.file.Path temporary =
                java.nio.file.Files.createTempFile("slow-motion-unqualified-", ".mp4");
        java.nio.file.Files.write(
                temporary, "not-an-mp4".getBytes(
                        java.nio.charset.StandardCharsets.US_ASCII));
        java.nio.file.Path destination = temporary.resolveSibling(
                "slow-motion-unqualified-final.mp4");
        set(attempt, "output", temporary.toFile());
        set(attempt, "publicationDestination", destination);

        controller.VideoEnd();

        assertFalse(java.nio.file.Files.exists(temporary));
        assertFalse(java.nio.file.Files.exists(destination));
        verify(events, never()).onRequestTriggerMediaScanner(any());
    }

    @Test public void slowMotionStorageOrThermalGuardFailureDeletesPrivateOutput()
            throws Exception {
        Object input = get(attempt, "input");
        set(input, "lab", true);
        set(input, "screenOffRecordOnly", false);
        set(input, "labRequest", new com.particlesdevs.photoncamera.processing.encoder.VideoLab.Request(
                "1920x1080", "240", "15", "sdr8", false, true, true));
        set(input, "highSpeedFps", new android.util.Range<>(240, 240));
        set(attempt, "started", true);
        java.nio.file.Path temporary =
                java.nio.file.Files.createTempFile("slow-motion-guard-", ".mp4");
        java.nio.file.Path destination = temporary.resolveSibling(
                "slow-motion-guard-final.mp4");
        set(attempt, "output", temporary.toFile());
        set(attempt, "publicationDestination", destination);
        try (MockedStatic<ScreenOffRecordingGuard> guard =
                     mockStatic(ScreenOffRecordingGuard.class)) {
            guard.when(() -> ScreenOffRecordingGuard.evaluate(
                            anyLong(), anyInt(), anyLong()))
                    .thenReturn(ScreenOffRecordingGuard.Admission.reject(
                            "storage reserve"));

            invoke("tickVideoRec", new Class<?>[0]);

            verify(recorder).stop();
            verify(recorder).release();
            assertFalse(java.nio.file.Files.exists(temporary));
            assertFalse(java.nio.file.Files.exists(destination));
            verify(events, never()).onRequestTriggerMediaScanner(any());
        } finally {
            java.nio.file.Files.deleteIfExists(temporary);
            java.nio.file.Files.deleteIfExists(destination);
        }
    }

    @Test public void actualFailureBufferLossAndAbortCallbacksKeepRecorderSurfaceOwnership() throws Exception {
        VideoCaptureCadence cadence = prepareCadence();
        set(attempt, "started", true);
        CaptureRequest request = recorderRequest();
        CameraCaptureSession.CaptureCallback callback = recordingCallback();
        callback.onCaptureFailed(session, request, mock(CaptureFailure.class));
        callback.onCaptureBufferLost(session, request, mock(android.view.Surface.class), 10);
        callback.onCaptureBufferLost(session, request,
                (android.view.Surface) get(attempt, "recorderSurface"), 11);
        callback.onCaptureSequenceAborted(session, 6);
        callback.onCaptureSequenceAborted(session, 7);
        String report = cadence.finish(false);
        assertTrue(report.contains("active_capture_failures=1"));
        assertTrue(report.contains("active_buffer_losses=1"));
        assertTrue(report.contains("active_repeating_aborts=1"));
    }

    @Test public void ordinaryVideoReportsActualRecorderFailuresAndLossesToo() throws Exception {
        VideoCaptureCadence cadence = prepareCadence();
        set(get(attempt, "input"), "lab", false);
        set(get(attempt, "input"), "fpsMode", 7);
        set(attempt, "started", true);
        CaptureRequest request = recorderRequest();
        recordingCallback().onCaptureFailed(session, request, mock(CaptureFailure.class));
        recordingCallback().onCaptureBufferLost(session, request,
                (android.view.Surface) get(attempt, "recorderSurface"), 11);
        recordingCallback().onCaptureSequenceAborted(session, 7);
        String report = cadence.finish(false);
        assertTrue(report.contains("active_capture_failures=1"));
        assertTrue(report.contains("active_buffer_losses=1"));
        assertTrue(report.contains("active_repeating_aborts=1"));
        verify(cadenceBuilder, never()).setTag(any());
    }

    @Test public void foreignSessionRequestAndEpochCannotEnterCadenceLedger() throws Exception {
        VideoCaptureCadence cadence = prepareCadence();
        set(attempt, "started", true);
        CaptureRequest request = recorderRequest();
        CameraCaptureSession foreign = mock(CameraCaptureSession.class);
        when(foreign.getDevice()).thenReturn(device);
        recordingCallback().onCaptureFailed(foreign, request, mock(CaptureFailure.class));
        CaptureRequest previewOnly = mock(CaptureRequest.class);
        recordingCallback().onCaptureFailed(session, previewOnly, mock(CaptureFailure.class));
        ((AtomicInteger) get(controller, "mVideoGeneration")).incrementAndGet();
        recordingCallback().onCaptureFailed(session, request, mock(CaptureFailure.class));
        assertTrue(cadence.finish(false).contains("active_capture_failures=0 other_capture_failures=0"));
    }

    @Test public void cadenceTerminalSummaryWaitsForActualOwnedCloseAndIsEmittedOnce() throws Exception {
        prepareCadence();
        set(attempt, "started", true);
        List<String> summaries = new ArrayList<>();
        try (MockedStatic<android.util.Log> logs = mockStatic(android.util.Log.class)) {
            logs.when(() -> android.util.Log.w(anyString(), anyString())).thenAnswer(call -> {
                String message = call.getArgument(1);
                if (message.startsWith("VIDEO_LAB_CADENCE ")) summaries.add(message);
                return 0;
            });
            controller.VideoEnd();
            assertTrue(summaries.isEmpty());
            invoke("onVideoSessionClosed", new Class<?>[]{attemptType, CameraCaptureSession.class},
                    attempt, session);
            invoke("onVideoSessionClosed", new Class<?>[]{attemptType, CameraCaptureSession.class},
                    attempt, session);
        }
        assertEquals(1, summaries.size());
        assertTrue(summaries.get(0).contains("recorder_finalized=true"));
        assertTrue(summaries.get(0).contains("encoded_delivery=UNVERIFIED"));
        verify(recorder, times(1)).stop();
        verify(recorder, times(1)).release();
        verify(output, never()).delete();
    }

    @Test public void tenPercentCadenceWarningIsAdvisoryAfterSuccessfulOwnedStop() throws Exception {
        VideoCaptureCadence cadence = prepareCadence();
        for (int i = 0; i < 28; i++)
            cadence.completed(true, false, true, 30, i, 1 + 1_000_000_000L * i / 27, 33_333_333L);
        set(attempt, "started", true);
        controller.VideoEnd();
        app.verify(() -> PhotonCamera.showToast(R.string.video_frame_cadence_warning), never());
        invoke("onVideoSessionClosed", new Class<?>[]{attemptType, CameraCaptureSession.class}, attempt, session);
        invoke("onVideoSessionClosed", new Class<?>[]{attemptType, CameraCaptureSession.class}, attempt, session);
        app.verify(() -> PhotonCamera.showToast(R.string.video_frame_cadence_warning), times(1));
        assertTrue((Boolean) get(attempt, "successful"));
        verify(recorder).stop();
        verify(recorder).release();
        verify(output, never()).delete();
        verify(events).onRequestTriggerMediaScanner(any());
    }

    @Test public void smallCadenceLossKeepsRecordingWithoutWarning() throws Exception {
        VideoCaptureCadence cadence = prepareCadence();
        for (int i = 0; i < 30; i++)
            cadence.completed(true, false, true, 30, i, 1 + 1_000_000_000L * i / 29, 33_333_333L);
        set(attempt, "started", true);
        controller.VideoEnd();
        invoke("onVideoSessionClosed", new Class<?>[]{attemptType, CameraCaptureSession.class}, attempt, session);
        app.verify(() -> PhotonCamera.showToast(R.string.video_frame_cadence_warning), never());
        assertTrue((Boolean) get(attempt, "successful"));
        verify(output, never()).delete();
        verify(events).onRequestTriggerMediaScanner(any());
    }

    @Test public void recorderBufferLossWarnsDespiteFullResultCadenceAndKeepsOutput() throws Exception {
        VideoCaptureCadence cadence = prepareCadence();
        for (int i = 0; i < 31; i++)
            cadence.completed(true, false, true, 30, i,
                    1 + 1_000_000_000L * i / 30, 33_333_333L);
        set(attempt, "started", true);
        CaptureRequest request = recorderRequest();
        for (int i = 5; i < 9; i++)
            recordingCallback().onCaptureBufferLost(session, request,
                    (android.view.Surface) get(attempt, "recorderSurface"), i);
        controller.VideoEnd();
        app.verify(() -> PhotonCamera.showToast(R.string.video_frame_cadence_warning), never());
        invoke("onVideoSessionClosed", new Class<?>[]{attemptType, CameraCaptureSession.class}, attempt, session);
        invoke("onVideoSessionClosed", new Class<?>[]{attemptType, CameraCaptureSession.class}, attempt, session);
        app.verify(() -> PhotonCamera.showToast(R.string.video_frame_cadence_warning), times(1));
        assertTrue((Boolean) get(attempt, "successful"));
        verify(recorder).stop();
        verify(recorder).release();
        verify(output, never()).delete();
        verify(events).onRequestTriggerMediaScanner(any());
    }

    @Test public void failedLabStopIsExplicitInCadenceAndPreservesPartialMedia() throws Exception {
        prepareCadence();
        set(attempt, "started", true);
        doThrow(new IllegalStateException("test finalization failure")).when(recorder).stop();
        List<String> summaries = new ArrayList<>();
        try (MockedStatic<android.util.Log> logs = mockStatic(android.util.Log.class)) {
            logs.when(() -> android.util.Log.w(anyString(), anyString())).thenAnswer(call -> {
                String message = call.getArgument(1);
                if (message.startsWith("VIDEO_LAB_CADENCE ")) summaries.add(message);
                return 0;
            });
            controller.VideoEnd();
            invoke("onVideoSessionClosed", new Class<?>[]{attemptType, CameraCaptureSession.class},
                    attempt, session);
        }
        assertEquals(1, summaries.size());
        assertTrue(summaries.get(0).contains("recorder_finalized=false"));
        verify(recorder).release();
        verify(output, never()).delete();
        verify(events, never()).onRequestTriggerMediaScanner(any());
    }

    @Test public void ordinaryFailureAndBufferCallbacksDoNotInspectRecorderRequests() throws Exception {
        CaptureRequest request = mock(CaptureRequest.class);
        CameraCaptureSession.CaptureCallback callback = recordingCallback();
        callback.onCaptureFailed(session, request, mock(CaptureFailure.class));
        callback.onCaptureBufferLost(session, request, mock(android.view.Surface.class), 10);
        callback.onCaptureSequenceAborted(session, 7);
        verifyNoInteractions(request);
        assertTrue(((VideoCaptureCadence) get(attempt, "cadence")).finish(false)
                .contains("active_capture_failures=0 other_capture_failures=0"));
    }

    @Test public void sharedLabRecorderProofFollowsBothActualTargetsWithoutChangingTags() throws Exception {
        prepareCadence();
        CaptureRequest request = recorderRequest();
        org.mockito.InOrder order = inOrder(cadenceBuilder);
        order.verify(cadenceBuilder).addTarget((android.view.Surface) get(controller, "surface"));
        order.verify(cadenceBuilder).addTarget((android.view.Surface) get(attempt, "recorderSurface"));
        order.verify(cadenceBuilder).build();
        verify(cadenceBuilder, never()).setTag(any());
        assertSame(attempt, invoke("videoCadenceAttemptLocked",
                new Class<?>[]{CameraCaptureSession.class, CaptureRequest.class}, session, request));
    }

    @Test public void recordOnlyLabProvesRecorderWithoutAddingPreview() throws Exception {
        prepareCadence();
        set(get(attempt, "input"), "labRequest",
                new com.particlesdevs.photoncamera.processing.encoder.VideoLab.Request(
                        "7680x4320", "30", "50", "hlg10", true, true));
        CaptureRequest request = recorderRequest();
        verify(cadenceBuilder, never()).addTarget((android.view.Surface) get(controller, "surface"));
        verify(cadenceBuilder).addTarget((android.view.Surface) get(attempt, "recorderSurface"));
        assertSame(attempt, invoke("videoCadenceAttemptLocked",
                new Class<?>[]{CameraCaptureSession.class, CaptureRequest.class}, session, request));
    }

    @Test public void encoderOnlySlowMotionPublishesOnlyOwnedRecorderProof() throws Exception {
        prepareCadence();
        set(get(attempt, "input"), "labRequest",
                new com.particlesdevs.photoncamera.processing.encoder.VideoLab.Request(
                        "1280x720", "240", "15", "sdr8", false, true, true));
        CaptureRequest request = recorderRequest();
        verify(cadenceBuilder, never()).addTarget((android.view.Surface) get(controller, "surface"));
        verify(cadenceBuilder).addTarget((android.view.Surface) get(attempt, "recorderSurface"));
        verify(cadenceBuilder, never()).setTag(any());
        assertSame(attempt, invoke("videoCadenceAttemptLocked",
                new Class<?>[]{CameraCaptureSession.class, CaptureRequest.class}, session, request));
    }

    @Test public void failedRecorderTargetAdditionCannotPublishOwnershipProof() throws Exception {
        prepareCadence();
        prepareRecorderBuilder();
        IllegalArgumentException failure = new IllegalArgumentException("test recorder target failure");
        doThrow(failure).when(cadenceBuilder).addTarget(
                (android.view.Surface) get(attempt, "recorderSurface"));
        java.lang.reflect.InvocationTargetException thrown = assertThrows(
                java.lang.reflect.InvocationTargetException.class,
                () -> invoke("addVideoLabRecordingTargetsLocked", new Class<?>[]{attemptType}, attempt));
        assertSame(failure, thrown.getCause());
        CaptureRequest request = (CaptureRequest) invoke("buildVideoCadenceRequest",
                new Class<?>[]{CaptureRequest.Builder.class}, cadenceBuilder);
        assertNull(invoke("videoCadenceAttemptLocked",
                new Class<?>[]{CameraCaptureSession.class, CaptureRequest.class}, session, request));
    }

    @Test public void removedRecorderRejectsFutureBuildsButKeepsBuiltDrainRequestOwned() throws Exception {
        VideoCaptureCadence cadence = prepareCadence();
        set(attempt, "started", true);
        CaptureRequest draining = recorderRequest();
        invoke("removePreviewTarget", new Class<?>[]{android.view.Surface.class},
                get(attempt, "recorderSurface"));
        CaptureRequest previewOnly = (CaptureRequest) invoke("buildVideoCadenceRequest",
                new Class<?>[]{CaptureRequest.Builder.class}, cadenceBuilder);
        set(attempt, "closing", true);
        recordingCallback().onCaptureFailed(session, previewOnly, mock(CaptureFailure.class));
        recordingCallback().onCaptureFailed(session, draining, mock(CaptureFailure.class));
        String report = cadence.finish(false);
        assertTrue(report.contains("active_capture_failures=0 other_capture_failures=1"));
        assertTrue(report.contains("callbacks_without_recorder_target_proof=1"));
    }

    @Test public void replacedRecorderSurfaceRejectsPreviouslyProvenRequest() throws Exception {
        VideoCaptureCadence cadence = prepareCadence();
        set(attempt, "started", true);
        CaptureRequest request = recorderRequest();
        set(attempt, "recorderSurface", mock(android.view.Surface.class));
        recordingCallback().onCaptureFailed(session, request, mock(CaptureFailure.class));
        assertTrue(cadence.finish(false).contains("active_capture_failures=0 other_capture_failures=0"));
    }

    @Test public void autofocusTagsRemainIndependentOfRecorderTargetProof() throws Exception {
        VideoCaptureCadence cadence = prepareCadence();
        set(attempt, "started", true);
        recorderRequest();
        cadenceBuilder.setTag(42);
        CaptureRequest request = (CaptureRequest) invoke("buildVideoCadenceRequest",
                new Class<?>[]{CaptureRequest.Builder.class}, cadenceBuilder);
        assertEquals(42, request.getTag());
        recordingCallback().onCaptureFailed(session, request, mock(CaptureFailure.class));
        assertTrue(cadence.finish(false).contains("active_capture_failures=1"));
    }

    @Test public void boundedRequestHistoryReportsUnprovenEvictedCallbacks() throws Exception {
        VideoCaptureCadence cadence = prepareCadence();
        set(attempt, "started", true);
        CaptureRequest oldest = recorderRequest();
        CaptureRequest latest = oldest;
        for (int i = 0; i < 8; i++) {
            latest = (CaptureRequest) invoke("buildVideoCadenceRequest",
                    new Class<?>[]{CaptureRequest.Builder.class}, cadenceBuilder);
        }
        assertEquals(8, ((CaptureRequest[]) get(attempt, "cadenceRequests")).length);
        recordingCallback().onCaptureFailed(session, oldest, mock(CaptureFailure.class));
        recordingCallback().onCaptureFailed(session, latest, mock(CaptureFailure.class));
        String report = cadence.finish(false);
        assertTrue(report.contains("active_capture_failures=1"));
        assertTrue(report.contains("callbacks_without_recorder_target_proof=1"));
    }

    @Test public void submittedRepeatingProofSurvivesOneShotHistoryEviction() throws Exception {
        VideoCaptureCadence cadence = prepareCadence();
        set(attempt, "started", true);
        CaptureRequest repeating = recorderRequest();
        set(controller, "mCaptureSession", session);
        set(controller, "mPreviewInputRequest", repeating);
        invoke("submitVideoRepeatingLocked", new Class<?>[0]);
        for (int i = 0; i < 8; i++) {
            invoke("buildVideoCadenceRequest", new Class<?>[]{CaptureRequest.Builder.class}, cadenceBuilder);
        }
        recordingCallback().onCaptureFailed(session, repeating, mock(CaptureFailure.class));
        String report = cadence.finish(false);
        assertTrue(report.contains("active_capture_failures=1"));
        assertTrue(report.contains("callbacks_without_recorder_target_proof=0"));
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

    @Test public void actualDeviceErrorNotifiesOnceAndPreservesFailedOutputUntilOwnedClose() throws Exception {
        prepareDeviceFailure();
        CameraDevice.StateCallback callback = deviceCallback(0);
        callback.onError(device, CameraDevice.StateCallback.ERROR_CAMERA_DEVICE);
        callback.onError(device, CameraDevice.StateCallback.ERROR_CAMERA_DEVICE);
        assertFalse(controller.mIsRecordingVideo);
        assertFalse((Boolean) get(attempt, "successful"));
        verify(session, times(1)).close();
        verify(recorder, never()).stop();
        verify(recorder, never()).release();
        app.verify(() -> PhotonCamera.showToast(R.string.video_camera_stopped), times(1));
        invoke("onVideoSessionClosed", new Class<?>[]{attemptType, CameraCaptureSession.class},
                attempt, session);
        verify(recorder).stop();
        verify(recorder).release();
        verify(output, never()).delete();
        verify(events, never()).onRequestTriggerMediaScanner(any());
    }

    @Test public void actualDisconnectNotifiesAndDoesNotPromotePartialVideo() throws Exception {
        prepareDeviceFailure();
        deviceCallback(0).onDisconnected(device);
        app.verify(() -> PhotonCamera.showToast(R.string.video_camera_stopped));
        assertFalse((Boolean) get(attempt, "successful"));
        invoke("onVideoSessionClosed", new Class<?>[]{attemptType, CameraCaptureSession.class},
                attempt, session);
        verify(recorder).stop();
        verify(recorder).release();
        verify(output, never()).delete();
        verify(events, never()).onRequestTriggerMediaScanner(any());
    }

    @Test public void foreignDeviceFailureCannotStopOrNotifyCurrentVideo() throws Exception {
        prepareDeviceFailure();
        CameraDevice foreign = mock(CameraDevice.class);
        deviceCallback(0).onError(foreign, CameraDevice.StateCallback.ERROR_CAMERA_DEVICE);
        deviceCallback(0).onDisconnected(foreign);
        assertSame(attempt, get(controller, "mVideoAttempt"));
        assertTrue(controller.mIsRecordingVideo);
        verifyNoInteractions(session, recorder, output);
        app.verify(() -> PhotonCamera.showToast(R.string.video_camera_stopped), never());
    }

    @Test public void staleDeviceEpochCannotStopOrNotifyCurrentVideo() throws Exception {
        prepareDeviceFailure();
        deviceCallback(-1).onError(device, CameraDevice.StateCallback.ERROR_CAMERA_DEVICE);
        deviceCallback(-1).onDisconnected(device);
        assertTrue(controller.mIsRecordingVideo);
        verifyNoInteractions(session, recorder, output);
        app.verify(() -> PhotonCamera.showToast(R.string.video_camera_stopped), never());
    }

    @Test public void alreadyStoppingVideoDoesNotReportDeviceFailureAgain() throws Exception {
        prepareDeviceFailure();
        controller.VideoEnd();
        deviceCallback(0).onError(device, CameraDevice.StateCallback.ERROR_CAMERA_DEVICE);
        app.verify(() -> PhotonCamera.showToast(R.string.video_camera_stopped), never());
        verify(session, times(1)).close();
        verify(recorder, never()).release();
    }

    @Test public void idlePreviewErrorDoesNotClaimVideoRecordingFailed() throws Exception {
        prepareDeviceFailure();
        set(controller, "mVideoAttempt", null);
        controller.mIsRecordingVideo = false;
        deviceCallback(0).onError(device, CameraDevice.StateCallback.ERROR_CAMERA_DEVICE);
        app.verify(() -> PhotonCamera.showToast(R.string.video_camera_stopped), never());
        verifyNoInteractions(session, recorder, output);
    }

    private void prepareDeviceFailure() throws Exception {
        set(controller, "isCameraResumed", true);
        set(controller, "mMainHandler", mock(Handler.class));
        set(attempt, "session", session);
        set(attempt, "started", true);
    }

    private CameraDevice.StateCallback deviceCallback(int token) throws Exception {
        Method factory = CaptureController.class.getDeclaredMethod("makeStateCallback", int.class);
        factory.setAccessible(true);
        return (CameraDevice.StateCallback) factory.invoke(controller, token);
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

    private VideoCaptureCadence prepareCadence() throws Exception {
        Object input = get(attempt, "input");
        set(input, "lab", true);
        com.particlesdevs.photoncamera.processing.encoder.VideoLab.Request request =
                mock(com.particlesdevs.photoncamera.processing.encoder.VideoLab.Request.class);
        set(request, "fps", 30);
        set(input, "labRequest", request);
        set(attempt, "session", session);
        set(attempt, "recorderSurface", mock(android.view.Surface.class));
        when(session.getDevice()).thenReturn(device);
        @SuppressWarnings("unchecked")
        java.util.Map<CameraCaptureSession, Integer> sequences =
                (java.util.Map<CameraCaptureSession, Integer>) get(controller, "mRepeatingSequenceIds");
        sequences.put(session, 7);
        return (VideoCaptureCadence) get(attempt, "cadence");
    }

    private void prepareRecorderBuilder() throws Exception {
        cadenceRequestTag = null;
        cadenceBuilder = mock(CaptureRequest.Builder.class);
        set(controller, "mPreviewRequestBuilder", cadenceBuilder);
        set(controller, "surface", mock(android.view.Surface.class));
        doAnswer(call -> {
            cadenceRequestTag = call.getArgument(0);
            return null;
        }).when(cadenceBuilder).setTag(any());
        when(cadenceBuilder.build()).thenAnswer(call -> {
            CaptureRequest request = mock(CaptureRequest.class);
            when(request.getTag()).thenReturn(cadenceRequestTag);
            return request;
        });
    }

    private CaptureRequest recorderRequest() throws Exception {
        prepareRecorderBuilder();
        invoke("addVideoLabRecordingTargetsLocked", new Class<?>[]{attemptType}, attempt);
        return (CaptureRequest) invoke("buildVideoCadenceRequest",
                new Class<?>[]{CaptureRequest.Builder.class}, cadenceBuilder);
    }

    private CameraCaptureSession.CaptureCallback recordingCallback() throws Exception {
        return (CameraCaptureSession.CaptureCallback) get(controller, "mCaptureCallback");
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
