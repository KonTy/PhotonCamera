package com.particlesdevs.photoncamera.capture;

import android.app.Activity;
import android.app.Application;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.os.Looper;
import android.util.Size;
import android.view.Display;
import android.view.View;
import android.view.WindowManager;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.api.CameraEventsListener;
import com.particlesdevs.photoncamera.api.CameraManager2;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.ui.camera.views.viewfinder.GLPreview;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InOrder;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import org.robolectric.util.ReflectionHelpers;

import java.lang.reflect.Method;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
@LooperMode(LooperMode.Mode.PAUSED)
public class PreviewTransformDispatchTest {
    private MockedStatic<PhotonCamera> app;
    private MockedStatic<PreferenceKeys> preferences;
    private MockedConstruction<CameraManager2> managers;
    private Activity activity;
    private GLPreview preview;
    private View frame;
    private Display display;
    private CameraDevice device;
    private CameraEventsListener events;
    private ExecutorService executor;
    private CaptureController controller;
    private CameraCharacteristics previousCharacteristics;

    @Before public void setUp() {
        app = mockStatic(PhotonCamera.class);
        app.when(() -> PhotonCamera.getStringStatic(anyInt())).thenAnswer(call ->
                org.robolectric.RuntimeEnvironment.getApplication().getString(call.getArgument(0)));
        preferences = mockStatic(PreferenceKeys.class);
        app.when(PhotonCamera::getSettings).thenReturn(mock(Settings.class));
        app.when(() -> PhotonCamera.getInstance(any())).thenReturn(mock(PhotonCamera.class));
        managers = mockConstruction(CameraManager2.class, (manager, context) ->
                when(manager.getCameraIdList()).thenReturn(new String[0]));
        activity = mock(Activity.class);
        preview = mock(GLPreview.class);
        frame = mock(View.class);
        display = mock(Display.class);
        WindowManager windows = mock(WindowManager.class);
        when(activity.getWindowManager()).thenReturn(windows);
        when(windows.getDefaultDisplay()).thenReturn(display);
        when(activity.findViewById(R.id.texture)).thenReturn(preview);
        when(activity.findViewById(R.id.viewfinder_frame)).thenReturn(frame);
        events = mock(CameraEventsListener.class);
        executor = mock(ExecutorService.class);
        controller = new CaptureController(activity, executor, events);
        device = mock(CameraDevice.class);
        set("mCameraDevice", device);
        set("mPreviewSize", new Size(1920, 1080));
        set("mSensorOrientation", 90);
        set("isCameraResumed", true);
        previousCharacteristics = CaptureController.mCameraCharacteristics;
        CaptureController.mCameraCharacteristics = mock(CameraCharacteristics.class);
        when(CaptureController.mCameraCharacteristics.get(CameraCharacteristics.LENS_FACING))
                .thenReturn(CameraCharacteristics.LENS_FACING_FRONT);
        doAnswer(call -> {
            assertSame(Looper.getMainLooper(), Looper.myLooper());
            return null;
        }).when(frame).requestLayout();
        doAnswer(call -> {
            assertSame(Looper.getMainLooper(), Looper.myLooper());
            return null;
        }).when(preview).setDisplayOrientation(anyInt(), anyInt());
        doAnswer(call -> {
            assertSame(Looper.getMainLooper(), Looper.myLooper());
            return null;
        }).when(preview).setMirror(anyBoolean());
        clearInvocations(activity, preview, frame, events, executor);
    }

    @After public void tearDown() {
        set("isCameraResumed", false);
        shadowOf(Looper.getMainLooper()).idle();
        CaptureController.mCameraCharacteristics = previousCharacteristics;
        managers.close();
        preferences.close();
        app.close();
    }

    @Test public void workerConfigureDefersOrientationLayoutAndMirrorTogether() throws Exception {
        worker(() -> configure());
        verifyNoInteractions(preview, frame);
        when(display.getRotation()).thenReturn(3);
        shadowOf(Looper.getMainLooper()).idle();
        InOrder presentation = inOrder(preview, frame);
        presentation.verify(preview).setDisplayOrientation(90, 3);
        presentation.verify(frame).requestLayout();
        presentation.verify(preview).setMirror(true);
        verifyNoInteractions(device, events, executor);
    }

    @Test public void queuedTransformCannotTouchPausedCameraView() throws Exception {
        worker(() -> configure());
        set("isCameraResumed", false);
        shadowOf(Looper.getMainLooper()).idle();
        verifyNoInteractions(preview, frame, device, events, executor);
    }

    @Test public void queuedTransformCannotTouchClosingCameraView() throws Exception {
        worker(() -> configure());
        set("mSubjectClosing", true);
        shadowOf(Looper.getMainLooper()).idle();
        verifyNoInteractions(preview, frame, device, events, executor);
    }

    @Test public void oldOpenCannotTransformAResumedGeneration() throws Exception {
        worker(() -> configure());
        token().incrementAndGet();
        shadowOf(Looper.getMainLooper()).idle();
        verifyNoInteractions(preview, frame, device, events, executor);
    }

    @Test public void queuedTransformCannotRetargetReplacementPreview() throws Exception {
        worker(() -> configure());
        GLPreview replacement = mock(GLPreview.class);
        set("mTextureView", replacement);
        shadowOf(Looper.getMainLooper()).idle();
        verifyNoInteractions(preview, replacement, frame, device, events, executor);
    }

    @Test public void queuedTransformCannotTouchDestroyedActivity() throws Exception {
        worker(() -> configure());
        when(activity.isDestroyed()).thenReturn(true);
        shadowOf(Looper.getMainLooper()).idle();
        verifyNoInteractions(preview, frame, device, events, executor);
    }

    @Test public void staleWorkerTokenIsNotReboundToCurrentOpen() throws Exception {
        int stale = token().get();
        token().incrementAndGet();
        worker(() -> invoke("configureTransform",
                new Class<?>[]{int.class, int.class, int.class}, 1920, 1080, stale));
        shadowOf(Looper.getMainLooper()).idle();
        verifyNoInteractions(preview, frame, device, events, executor);
    }

    @Test public void mainRotationRunsImmediatelyWithoutCameraOrMirrorMutation() {
        when(display.getRotation()).thenReturn(1);
        controller.onDisplayRotationChanged();
        verify(preview).setDisplayOrientation(90, 1);
        verify(frame).requestLayout();
        verify(preview, never()).setMirror(anyBoolean());
        verifyNoInteractions(device, events, executor);
        shadowOf(Looper.getMainLooper()).idle();
        verify(frame, times(1)).requestLayout();
    }

    @Test public void workerRotationUsesTheSameMainThreadBoundary() throws Exception {
        worker(controller::onDisplayRotationChanged);
        verifyNoInteractions(preview, frame);
        shadowOf(Looper.getMainLooper()).idle();
        verify(preview).setDisplayOrientation(90, 0);
        verify(frame).requestLayout();
        verify(preview, never()).setMirror(anyBoolean());
        verifyNoInteractions(device, events, executor);
    }

    @Test public void heldCameraMonitorDefersPresentationUntilAfterRelease() {
        synchronized (controller.getPreviewRequestLock()) {
            controller.onDisplayRotationChanged();
            verifyNoInteractions(preview, frame);
        }
        shadowOf(Looper.getMainLooper()).idle();
        verify(preview).setDisplayOrientation(90, 0);
        verify(frame).requestLayout();
        verifyNoInteractions(device, events, executor);
    }

    private void set(String name, Object value) {
        ReflectionHelpers.setField(controller, name, value);
    }

    private AtomicInteger token() {
        return ReflectionHelpers.getField(controller, "openToken");
    }

    private void configure() throws Exception {
        invoke("configureTransform", new Class<?>[]{int.class, int.class}, 1920, 1080);
    }

    private void invoke(String name, Class<?>[] types, Object... args) throws Exception {
        Method method = CaptureController.class.getDeclaredMethod(name, types);
        method.setAccessible(true);
        method.invoke(controller, args);
    }

    private void worker(Work work) throws Exception {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread thread = new Thread(() -> {
            try {
                work.run();
            } catch (Throwable error) {
                failure.set(error);
            }
        }, "PreviewTransformFixtureWorker");
        thread.start();
        thread.join(5000);
        assertFalse("Fixture worker did not finish its bounded dispatch", thread.isAlive());
        if (failure.get() != null) throw new AssertionError("Worker failed", failure.get());
    }

    private interface Work {
        void run() throws Exception;
    }
}
