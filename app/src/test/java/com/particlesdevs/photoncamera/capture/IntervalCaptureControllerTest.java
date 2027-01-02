package com.particlesdevs.photoncamera.capture;

import android.app.Activity;
import android.hardware.camera2.CameraCharacteristics;
import android.os.Handler;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.api.CameraEventsListener;
import com.particlesdevs.photoncamera.api.CameraManager2;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.control.IntervalCaptureSequence;
import com.particlesdevs.photoncamera.processing.ImagePath;
import com.particlesdevs.photoncamera.processing.ImageSaver;
import com.particlesdevs.photoncamera.processing.NightStackResult;
import com.particlesdevs.photoncamera.processing.StillCaptureCompletion;
import com.particlesdevs.photoncamera.processing.encoder.TimelapseMovieEncoder;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;
import java.util.concurrent.ExecutorService;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class IntervalCaptureControllerTest {
    private MockedStatic<PhotonCamera> app;
    private MockedStatic<PreferenceKeys> preferences;
    private MockedConstruction<CameraManager2> managers;
    private MockedConstruction<SubjectAutoFocus> subjects;
    private CaptureController controller;
    private CameraEventsListener listener;
    private IntervalCaptureSequence sequence;
    private Handler handler;
    private ExecutorService executor;
    private CameraCharacteristics previousCharacteristics;

    @Before public void setup() throws Exception {
        previousCharacteristics = CaptureController.mCameraCharacteristics;
        app = mockStatic(PhotonCamera.class);
        app.when(() -> PhotonCamera.getInstance(any())).thenReturn(mock(PhotonCamera.class));
        app.when(() -> PhotonCamera.getStringStatic(anyInt())).thenAnswer(call -> {
            int resource = call.getArgument(0);
            return resource == R.string.interval_capture_failed
                    || resource == R.string.interval_capture_busy
                    ? "Interval capture failed" : "interval-resource-" + resource;
        });
        Settings settings = mock(Settings.class);
        settings.selectedMode = CameraMode.PHOTO;
        app.when(PhotonCamera::getSettings).thenReturn(settings);
        preferences = mockStatic(PreferenceKeys.class);
        managers = mockConstruction(CameraManager2.class, (manager, context) ->
                when(manager.getCameraIdList()).thenReturn(new String[0]));
        subjects = mockConstruction(SubjectAutoFocus.class);
        listener = mock(CameraEventsListener.class);
        executor = mock(ExecutorService.class);
        controller = new CaptureController(mock(Activity.class), executor, listener);
        Field field = CaptureController.class.getDeclaredField("intervalCapture");
        field.setAccessible(true);
        sequence = (IntervalCaptureSequence) field.get(controller);
        handler = mock(Handler.class);
        when(handler.postDelayed(any(Runnable.class), anyLong())).thenReturn(true);
        set("mBackgroundHandler", handler);
    }

    @After public void close() throws Exception {
        sequence.stop();
        Field pending = IntervalCaptureSequence.class.getDeclaredField("pending");
        pending.setAccessible(true);
        sequence.finish(pending.getLong(sequence), false, Long.MAX_VALUE);
        subjects.close();
        managers.close();
        preferences.close();
        app.close();
        CaptureController.mCameraCharacteristics = previousCharacteristics;
    }

    private void set(String name, Object value) throws Exception {
        Field field = CaptureController.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(controller, value);
    }

    @Rule public final TemporaryFolder stills = new TemporaryFolder();

    private int stillCount;

    /** Admission reads the rendered still's size, so it must exist on disk. */
    private java.nio.file.Path renderedStill() throws Exception {
        java.io.File file = stills.newFile("still-" + (++stillCount) + ".jpg");
        java.nio.file.Files.write(file.toPath(), new byte[]{1, 2, 3});
        return file.toPath();
    }

    private long shot() throws Exception {
        sequence.start(3, 1000, 0);
        long ticket = sequence.begin(0);
        set("intervalShot", ticket);
        return ticket;
    }

    private void invoke(String name, Class<?>[] types, Object... args) {
        try {
            Method method = CaptureController.class.getDeclaredMethod(name, types);
            method.setAccessible(true);
            method.invoke(controller, args);
        } catch (InvocationTargetException error) {
            throw new AssertionError(error.getCause());
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private StillCaptureCompletion completion(long ticket) {
        return new StillCaptureCompletion(listener, true, "jpg", saved ->
                invoke("finishIntervalShot", new Class<?>[]{long.class, boolean.class}, ticket, saved));
    }

    @Test public void timelapseCollectsRenderedStillAndSchedulesOneMovieRender() throws Exception {
        TimelapseCaptureSpec spec = TimelapseCaptureSpec.normal(
                2, 1_000, 1920, 1080, 30, 8_000_000, true);
        TimelapseCaptureSession timelapse = new TimelapseCaptureSession(spec);
        set("timelapseCapture", timelapse);
        sequence.start(2, 1_000, 0);

        long first = sequence.begin(0);
        set("intervalShot", first);
        StillCaptureCompletion firstObserver = completion(first);
        set("intervalCompletionObserver", firstObserver);
        firstObserver.notifyImageSavedStatus(true, Paths.get("first.dng"));
        firstObserver.notifyImageSavedStatus(true, renderedStill());
        firstObserver.finish(true);
        assertEquals(1, timelapse.state().frames());
        assertTrue(timelapse.state().active());

        Field due = IntervalCaptureSequence.class.getDeclaredField("due");
        due.setAccessible(true);
        due.setLong(sequence, 0);
        long second = sequence.begin(0);
        set("intervalShot", second);
        StillCaptureCompletion secondObserver = completion(second);
        set("intervalCompletionObserver", secondObserver);
        secondObserver.notifyImageSavedStatus(true, Paths.get("second.dng"));
        secondObserver.notifyImageSavedStatus(true, renderedStill());
        secondObserver.finish(true);

        TimelapseCaptureSession.State state = timelapse.state();
        assertTrue(state.rendering());
        assertEquals(2, state.frames());
        verify(executor, times(1)).submit(any(Runnable.class));
        verify(listener, never()).onProcessingError("Interval capture failed");
    }

    @Test public void panoramaAdmitsTheJpegBeforeIntervalObserverRetirement() throws Exception {
        PhotonCamera.getSettings().selectedMode = CameraMode.PANORAMA;
        PanoramaCaptureSession panorama = new PanoramaCaptureSession(
                PanoramaCaptureSpec.phoneSweep(70d));
        Path workspace = Files.createTempDirectory("photon-panorama-");
        Path first = workspace.resolve("frame-00.jpg");
        Files.write(first, new byte[]{1});
        set("panoramaCapture", panorama);
        Field workspaces = CaptureController.class.getDeclaredField("panoramaWorkspaces");
        workspaces.setAccessible(true);
        ((Map<PanoramaCaptureSession, Path>) workspaces.get(controller)).put(panorama, workspace);
        set("pendingPanoramaMotion",
                new PanoramaMotion(1_000, 0d, 0d, 0d, 1d));
        sequence.startOneShot(0);
        long ticket = sequence.begin(0);
        set("intervalShot", ticket);
        StillCaptureCompletion completion = new StillCaptureCompletion(
                listener, false, "jpg", false,
                saved -> invoke("finishIntervalShot",
                        new Class<?>[]{long.class, boolean.class}, ticket, saved));
        set("intervalCompletionObserver", completion);

        completion.notifyImageSavedStatus(true, first);
        completion.finish(true);

        assertEquals(1, panorama.state().frames());
        assertSame(PanoramaCaptureSession.Status.CAPTURING, panorama.state().status());
        verify(listener, never()).notifyImageSavedStatus(true, first);
        verify(handler).postDelayed(any(Runnable.class), eq(40L));
        invoke("cancelPanoramaCapture", new Class<?>[0]);
        Files.deleteIfExists(workspace);
    }

    @Test public void panoramaFinishesAfterTheLastPrivateFrameHasRendered() throws Exception {
        PhotonCamera.getSettings().selectedMode = CameraMode.PANORAMA;
        PanoramaCaptureSession panorama = new PanoramaCaptureSession(
                PanoramaCaptureSpec.phoneSweep(70d));
        Path workspace = Files.createTempDirectory("photon-panorama-finish-");
        Path first = workspace.resolve("frame-00.jpg");
        Path second = workspace.resolve("frame-01.jpg");
        Files.write(first, new byte[]{1});
        Files.write(second, new byte[]{2});
        assertTrue(panorama.accept(first,
                new PanoramaMotion(1_000, 0d, 0d, 0d, 1d)));
        set("panoramaCapture", panorama);
        set("panoramaFinishRequested", true);
        set("pendingPanoramaMotion",
                new PanoramaMotion(2_000, 52d, 0d, 0d, 1d));
        Field workspaces = CaptureController.class.getDeclaredField("panoramaWorkspaces");
        workspaces.setAccessible(true);
        ((Map<PanoramaCaptureSession, Path>) workspaces.get(controller)).put(panorama, workspace);
        sequence.startOneShot(0);
        long ticket = sequence.begin(0);
        set("intervalShot", ticket);
        StillCaptureCompletion completion = new StillCaptureCompletion(
                listener, false, "jpg", false,
                saved -> invoke("finishIntervalShot",
                        new Class<?>[]{long.class, boolean.class}, ticket, saved));
        set("intervalCompletionObserver", completion);

        completion.notifyImageSavedStatus(true, second);
        completion.finish(true);

        assertEquals(2, panorama.state().frames());
        assertSame(PanoramaCaptureSession.Status.STITCHING, panorama.state().status());
        verify(executor).submit(any(Runnable.class));
        verify(listener).onProcessingStarted("Rendering panorama");
        verify(listener, never()).notifyImageSavedStatus(true, second);
        panorama.cancel();
        Files.deleteIfExists(first);
        Files.deleteIfExists(second);
        Files.deleteIfExists(workspace);
    }

    @Test public void stoppingEarlyRendersTheFramesAlreadyTaken() throws Exception {
        TimelapseCaptureSession timelapse = new TimelapseCaptureSession(
                TimelapseCaptureSpec.normal(10, 1_000, 1920, 1080, 30, 8_000_000, true));
        timelapse.accept(Paths.get("first.jpg"));
        timelapse.accept(Paths.get("second.jpg"));
        set("timelapseCapture", timelapse);
        sequence.start(10, 1_000, 0);

        controller.stopTimelapseCapture();

        assertFalse(timelapse.cancelled());
        assertTrue(timelapse.state().rendering());
        verify(executor).submit(any(Runnable.class));
    }

    @Test public void cancelledTimelapseRenderFinishesUiWithoutReportingAnError() throws Exception {
        TimelapseCaptureSpec spec = TimelapseCaptureSpec.normal(
                2, 1_000, 1920, 1080, 30, 8_000_000, true);
        TimelapseCaptureSession timelapse = new TimelapseCaptureSession(spec);
        timelapse.accept(Paths.get("first.jpg"));
        timelapse.accept(Paths.get("second.jpg"));
        assertTrue(timelapse.beginRendering());
        set("timelapseCapture", timelapse);
        ArgumentCaptor<Runnable> submitted = ArgumentCaptor.forClass(Runnable.class);
        invoke("renderTimelapseMovie",
                new Class<?>[]{TimelapseCaptureSession.class}, timelapse);
        verify(executor).submit(submitted.capture());

        java.nio.file.Path output = Paths.get("cancelled.mp4").toAbsolutePath();
        try (MockedStatic<ImagePath> imagePaths = mockStatic(ImagePath.class);
             MockedStatic<TimelapseMovieEncoder> encoders =
                     mockStatic(TimelapseMovieEncoder.class)) {
            imagePaths.when(ImagePath::newTimelapseFilePath).thenReturn(output);
            encoders.when(() -> TimelapseMovieEncoder.encode(
                            eq(spec), anyList(), eq(output), any()))
                    .thenAnswer(call -> {
                        timelapse.cancel();
                        throw new IllegalStateException("render cancelled");
                    });

            submitted.getValue().run();
        }

        assertFalse(timelapse.active());
        verify(listener).onProcessingStarted("Rendering timelapse");
        verify(listener).onProcessingFinished("Timelapse rendering cancelled");
        verify(listener, never()).onProcessingError(any());
        verify(listener, never()).onRequestTriggerMediaScanner(any());
    }

    @Test public void cancellationAfterEncoderReturnRemovesTheUnscannedMovie() throws Exception {
        TimelapseCaptureSpec spec = TimelapseCaptureSpec.normal(
                2, 1_000, 1920, 1080, 30, 8_000_000, true);
        TimelapseCaptureSession timelapse = new TimelapseCaptureSession(spec);
        timelapse.accept(Paths.get("first.jpg"));
        timelapse.accept(Paths.get("second.jpg"));
        assertTrue(timelapse.beginRendering());
        set("timelapseCapture", timelapse);
        ArgumentCaptor<Runnable> submitted = ArgumentCaptor.forClass(Runnable.class);
        invoke("renderTimelapseMovie",
                new Class<?>[]{TimelapseCaptureSession.class}, timelapse);
        verify(executor).submit(submitted.capture());

        java.nio.file.Path output =
                java.nio.file.Files.createTempFile("photon-timelapse-", ".mp4");
        try (MockedStatic<ImagePath> imagePaths = mockStatic(ImagePath.class);
             MockedStatic<TimelapseMovieEncoder> encoders =
                     mockStatic(TimelapseMovieEncoder.class)) {
            imagePaths.when(ImagePath::newTimelapseFilePath).thenReturn(output);
            encoders.when(() -> TimelapseMovieEncoder.encode(
                            eq(spec), anyList(), eq(output), any()))
                    .thenAnswer(call -> {
                        timelapse.cancel();
                        return output;
                    });

            submitted.getValue().run();
        } finally {
            java.nio.file.Files.deleteIfExists(output);
        }

        assertFalse(java.nio.file.Files.exists(output));
        verify(listener).onProcessingFinished("Timelapse rendering cancelled");
        verify(listener, never()).onProcessingError(any());
        verify(listener, never()).onRequestTriggerMediaScanner(any());
    }

    @Test public void normalTimelapseWritesManifestBeforePublishingTheMovie()
            throws Exception {
        TimelapseCaptureSpec spec = TimelapseCaptureSpec.normal(
                2, 1_000, 1920, 1080, 30, 8_000_000, true);
        TimelapseCaptureSession timelapse = new TimelapseCaptureSession(spec);
        timelapse.accept(Paths.get("first.jpg"));
        timelapse.accept(Paths.get("second.jpg"));
        assertTrue(timelapse.beginRendering());
        set("timelapseCapture", timelapse);
        ArgumentCaptor<Runnable> submitted = ArgumentCaptor.forClass(Runnable.class);
        invoke("renderTimelapseMovie",
                new Class<?>[]{TimelapseCaptureSession.class}, timelapse);
        verify(executor).submit(submitted.capture());

        java.nio.file.Path directory =
                java.nio.file.Files.createTempDirectory("timelapse-render-");
        java.nio.file.Path output = directory.resolve("normal.mp4");
        java.nio.file.Path manifest = TimelapseManifest.pathForMovie(output);
        doAnswer(call -> {
            assertTrue(java.nio.file.Files.isRegularFile(manifest));
            return null;
        }).when(listener).onProcessingFinished(output);
        try (MockedStatic<ImagePath> imagePaths = mockStatic(ImagePath.class);
             MockedStatic<TimelapseMovieEncoder> encoders =
                     mockStatic(TimelapseMovieEncoder.class)) {
            imagePaths.when(ImagePath::newTimelapseFilePath).thenReturn(output);
            encoders.when(() -> TimelapseMovieEncoder.encode(
                            eq(spec), anyList(), eq(output), any()))
                    .thenAnswer(call -> {
                        java.nio.file.Files.createFile(output);
                        return output;
                    });

            submitted.getValue().run();
        } finally {
            java.nio.file.Files.deleteIfExists(manifest);
            java.nio.file.Files.deleteIfExists(output);
            java.nio.file.Files.deleteIfExists(directory);
        }

        verify(listener).onProcessingFinished(output);
        verify(listener).onRequestTriggerMediaScanner(any());
        verify(listener, never()).onProcessingError(any());
    }

    @Test public void nightSkyTimelapseRejectsAStillWithoutAlignedStackProof()
            throws Exception {
        TimelapseCaptureSpec spec = TimelapseCaptureSpec.nightSky(
                2, 5_000, 1920, 1080, 24, 10_000_000, true);
        TimelapseCaptureSession timelapse = new TimelapseCaptureSession(spec);
        set("timelapseCapture", timelapse);
        sequence.start(2, 5_000, 0);
        long ticket = sequence.begin(0);
        set("intervalShot", ticket);
        StillCaptureCompletion completion = completion(ticket);
        set("intervalCompletionObserver", completion);

        completion.notifyImageSavedStatus(true, Paths.get("first.dng"));
        completion.notifyImageSavedStatus(true, renderedStill());
        completion.finish(true);

        // The unproven still is skipped; the sequence carries on for the next slot.
        assertFalse(timelapse.cancelled());
        assertEquals(0, timelapse.state().frames());
        assertTrue(sequence.active());
        assertEquals(0, sequence.state().completed());
        verify(executor, never()).submit(any(Runnable.class));
    }

    @Test public void nightSkyTimelapseAdmitsOnlyAProvenMultiExposureStack()
            throws Exception {
        TimelapseCaptureSpec spec = TimelapseCaptureSpec.nightSky(
                2, 5_000, 1920, 1080, 24, 10_000_000, true);
        TimelapseCaptureSession timelapse = new TimelapseCaptureSession(spec);
        set("timelapseCapture", timelapse);
        sequence.start(2, 5_000, 0);
        long ticket = sequence.begin(0);
        set("intervalShot", ticket);
        StillCaptureCompletion completion = completion(ticket);
        set("intervalCompletionObserver", completion);

        completion.onProcessingChanged(new NightStackResult(
                true, 3, java.util.List.of(10L, 11L, 12L)));
        completion.notifyImageSavedStatus(true, Paths.get("first.dng"));
        completion.notifyImageSavedStatus(true, renderedStill());
        completion.finish(true);

        assertFalse(timelapse.cancelled());
        assertEquals(1, timelapse.state().frames());
        assertTrue(timelapse.state().active());
    }

    @Test public void nightSkyRenderWritesProvenanceBeforePublishingTheMovie()
            throws Exception {
        TimelapseCaptureSpec spec = TimelapseCaptureSpec.nightSky(
                2, 5_000, 1920, 1080, 24, 10_000_000, true);
        TimelapseCaptureSession timelapse = new TimelapseCaptureSession(spec);
        timelapse.accept(Paths.get("first.jpg"),
                new NightStackResult(true, 3, java.util.List.of(10L, 11L, 12L)));
        timelapse.accept(Paths.get("second.jpg"),
                new NightStackResult(true, 2, java.util.List.of(20L, 21L)));
        assertTrue(timelapse.beginRendering());
        set("timelapseCapture", timelapse);
        ArgumentCaptor<Runnable> submitted = ArgumentCaptor.forClass(Runnable.class);
        invoke("renderTimelapseMovie",
                new Class<?>[]{TimelapseCaptureSession.class}, timelapse);
        verify(executor).submit(submitted.capture());

        java.nio.file.Path directory =
                java.nio.file.Files.createTempDirectory("night-timelapse-render-");
        java.nio.file.Path output = directory.resolve("night.mp4");
        java.nio.file.Path manifest = NightSkyTimelapseManifest.pathForMovie(output);
        doAnswer(call -> {
            assertTrue(java.nio.file.Files.isRegularFile(manifest));
            return null;
        }).when(listener).onProcessingFinished(output);
        try (MockedStatic<ImagePath> imagePaths = mockStatic(ImagePath.class);
             MockedStatic<TimelapseMovieEncoder> encoders =
                     mockStatic(TimelapseMovieEncoder.class)) {
            imagePaths.when(ImagePath::newTimelapseFilePath).thenReturn(output);
            encoders.when(() -> TimelapseMovieEncoder.encode(
                            eq(spec), anyList(), eq(output), any()))
                    .thenAnswer(call -> {
                        java.nio.file.Files.createFile(output);
                        return output;
                    });

            submitted.getValue().run();
        } finally {
            java.nio.file.Files.deleteIfExists(manifest);
            java.nio.file.Files.deleteIfExists(output);
            java.nio.file.Files.deleteIfExists(directory);
        }

        verify(listener).onProcessingFinished(output);
        verify(listener).onRequestTriggerMediaScanner(any());
        verify(listener, never()).onProcessingError(any());
    }

    @Test public void stopRetainsTheSaverUntilBothOutputsAndActualReturn() throws Exception {
        long ticket = shot();
        StillCaptureCompletion completion = completion(ticket);
        controller.stopIntervalCapture();
        completion.onProcessingFinished("before output close");
        completion.notifyImageSavedStatus(true, Paths.get("image.dng"));
        completion.notifyImageSavedStatus(true, Paths.get("image.jpg"));
        assertTrue(controller.hasIntervalCapture());
        assertFalse(controller.isIntervalCaptureActive());
        assertTrue(sequence.pending());
        completion.finish(true);
        assertFalse(controller.hasIntervalCapture());
        assertEquals(1, sequence.state().completed());
        verify(handler).removeCallbacks(any(Runnable.class));
        verify(handler, never()).postDelayed(any(Runnable.class), anyLong());
    }

    @Test public void resourceRetirementAbortsOnlyANotYetRunningSaver() throws Exception {
        shot();
        ImageSaver saver = mock(ImageSaver.class);
        when(saver.abortPendingStillCapture()).thenReturn(true);
        controller.mImageSaver = saver;
        set("intervalSaver", saver);
        invoke("retireIntervalCapture", new Class<?>[0]);
        assertFalse(controller.hasIntervalCapture());
        assertEquals(0, sequence.state().completed());
        verify(saver).abortPendingStillCapture();
        verify(handler, never()).postDelayed(any(Runnable.class), anyLong());
    }

    @Test public void resourceRetirementCannotReleaseAnAlreadyRunningSaver() throws Exception {
        long ticket = shot();
        ImageSaver saver = mock(ImageSaver.class);
        when(saver.abortPendingStillCapture()).thenReturn(false);
        controller.mImageSaver = saver;
        set("intervalSaver", saver);
        invoke("retireIntervalCapture", new Class<?>[0]);
        assertTrue(controller.hasIntervalCapture());
        assertFalse(controller.isIntervalCaptureActive());
        StillCaptureCompletion completion = completion(ticket);
        completion.notifyImageSavedStatus(true, Paths.get("image.dng"));
        completion.notifyImageSavedStatus(true, Paths.get("image.jpg"));
        completion.finish(true);
        assertFalse(controller.hasIntervalCapture());
        verify(handler, never()).postDelayed(any(Runnable.class), anyLong());
    }

    @Test public void failedOutputStopsAndLateCompletionCannotReleaseANewerShot() throws Exception {
        long old = shot();
        StillCaptureCompletion completion = completion(old);
        completion.notifyImageSavedStatus(true, Paths.get("image.dng"));
        completion.notifyImageSavedStatus(false, Paths.get("image.jpg"));
        completion.finish(true);
        assertFalse(controller.hasIntervalCapture());
        assertEquals(0, sequence.state().completed());
        verify(listener).onProcessingError("Interval capture failed");
        long newer = shot();
        invoke("finishIntervalShot", new Class<?>[]{long.class, boolean.class}, old, false);
        completion.onProcessingError("late error");
        completion.finish(false);
        assertTrue(sequence.pending());
        assertTrue(newer > old);
        verify(listener, never()).onProcessingError("late error");
        verify(handler, never()).postDelayed(any(Runnable.class), anyLong());
    }

    @Test public void replacementControllerCannotBypassTheRetiringIntervalsSharedBufferOwner() throws Exception {
        long ticket = shot();
        assertTrue(sequence.acquireProcess());
        CameraEventsListener replacementEvents = mock(CameraEventsListener.class);
        CaptureController replacement = new CaptureController(mock(Activity.class),
                mock(ExecutorService.class), replacementEvents);
        app.when(PhotonCamera::getCaptureController).thenReturn(replacement);
        controller.stopIntervalCapture();
        assertTrue(replacement.hasIntervalCapture());
        assertTrue(replacement.getIntervalCaptureState().pending());
        assertFalse(replacement.allowCameraChange("2"));
        replacement.takePicture();
        verify(replacementEvents).onProcessingError("Interval capture failed");
        clearInvocations(replacementEvents);
        completion(ticket).finish(false);
        assertFalse(replacement.hasIntervalCapture());
        verify(replacementEvents).onIntervalCaptureChanged();
    }
}
