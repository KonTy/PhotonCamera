package com.particlesdevs.photoncamera.capture;

import android.app.Activity;
import android.hardware.camera2.CameraCharacteristics;
import android.os.Handler;

import com.particlesdevs.photoncamera.api.CameraEventsListener;
import com.particlesdevs.photoncamera.api.CameraManager2;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.control.IntervalCaptureSequence;
import com.particlesdevs.photoncamera.processing.ImageSaver;
import com.particlesdevs.photoncamera.processing.StillCaptureCompletion;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Paths;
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
    private CameraCharacteristics previousCharacteristics;

    @Before public void setup() throws Exception {
        previousCharacteristics = CaptureController.mCameraCharacteristics;
        app = mockStatic(PhotonCamera.class);
        app.when(() -> PhotonCamera.getInstance(any())).thenReturn(mock(PhotonCamera.class));
        app.when(() -> PhotonCamera.getStringStatic(anyInt())).thenReturn("Interval capture failed");
        Settings settings = mock(Settings.class);
        settings.selectedMode = CameraMode.PHOTO;
        app.when(PhotonCamera::getSettings).thenReturn(settings);
        preferences = mockStatic(PreferenceKeys.class);
        managers = mockConstruction(CameraManager2.class, (manager, context) ->
                when(manager.getCameraIdList()).thenReturn(new String[0]));
        subjects = mockConstruction(SubjectAutoFocus.class);
        listener = mock(CameraEventsListener.class);
        controller = new CaptureController(mock(Activity.class), mock(ExecutorService.class), listener);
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
