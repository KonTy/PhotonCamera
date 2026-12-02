package com.particlesdevs.photoncamera.ui.camera.views.viewfinder;

import android.app.Application;
import android.content.res.Resources;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.opengl.GLES20;

import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.BuildConfig;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.util.CameraStartupTiming;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class PreviewImageTransitionTest {
    private MockedStatic<PhotonCamera> app;
    private MockedStatic<GLES20> gl;
    private MainRenderer renderer;
    private SurfaceTexture texture;
    private GLPreview view;
    private static final float[] SURFACE_TRANSFORM = {
            0.5f, 0, 0, 0,
            0, 0.75f, 0, 0,
            0, 0, 1, 0,
            0.25f, 0.125f, 0, 1
    };

    @Before public void initialiseCompiledRendererPath() {
        app = mockStatic(PhotonCamera.class);
        gl = mockStatic(GLES20.class);
        app.when(PhotonCamera::getSettings).thenReturn(mock(Settings.class));
        view = mock(GLPreview.class);
        when(view.getResources()).thenReturn(mock(Resources.class));
        when(view.getStartupTiming()).thenReturn(mock(CameraStartupTiming.class));
        renderer = new MainRenderer(view);
        texture = mock(SurfaceTexture.class);
        doAnswer(call -> {
            float[] matrix = call.getArgument(0);
            System.arraycopy(SURFACE_TRANSFORM, 0, matrix, 0, matrix.length);
            return null;
        }).when(texture).getTransformMatrix(any(float[].class));
        ReflectionHelpers.setField(renderer, "mSTexture", texture);
        ReflectionHelpers.setField(renderer, "hTex", new int[]{1});
        ReflectionHelpers.setField(renderer, "mGLInit", true);
        for (String field : new String[]{"mSharpProgram", "mBlurOesProgram", "mBlur2dProgram",
                "mPanelBlurProgram", "mEdgeBlurProgram"}) ReflectionHelpers.setField(renderer, field, 1);
        ReflectionHelpers.setField(renderer, "uSurfaceTransform", 41);
        ReflectionHelpers.setField(renderer, "mViewW", 1440);
        ReflectionHelpers.setField(renderer, "mViewH", 1920);
        renderer.setSharpRect(new Rect(0, 0, 1440, 1920));
        when(view.firstPreviewFrameNotification(anyLong())).thenAnswer(call ->
                (Runnable) () -> view.firstPreviewFrameDrawn(call.getArgument(0)));
    }

    @After public void closeStatics() {
        gl.close();
        app.close();
    }

    @Test public void sharpRectRepaintCannotStretchPreviouslyLatchedOtherModeImage() {
        frame(100);
        renderer.onDrawFrame(null);
        gl.clearInvocations();
        renderer.beginImageChange(9, 16);
        renderer.setSharpRect(new Rect(180, 0, 1260, 1920));
        renderer.onDrawFrame(null);
        assertBlackOnly();
        renderer.onDrawFrame(null);
        gl.verify(() -> GLES20.glDrawArrays(anyInt(), anyInt(), anyInt()), never());
    }

    @Test public void bufferBeforeResultWaitsBlackThenDrawsOnlyExactCurrentTimestamp() {
        when(view.getStartupTiming().currentRun()).thenReturn(7L);
        long generation = renderer.beginImageChange(9, 16);
        renderer.setSharpRect(new Rect(180, 0, 1260, 1920));
        frame(200);
        renderer.onDrawFrame(null);
        assertBlackOnly();
        verify(view.getStartupTiming(), never()).mark(anyLong(), eq(CameraStartupTiming.SHARP_DRAW_SUBMITTED));
        renderer.admitImageTimestamp(generation, 201);
        renderer.onDrawFrame(null);
        assertTrue(renderer.isImageChangePending(generation));
        gl.verify(() -> GLES20.glDrawArrays(anyInt(), anyInt(), anyInt()), never());
        renderer.admitImageTimestamp(generation, 200);
        renderer.onDrawFrame(null);
        assertFalse(renderer.isImageChangePending(generation));
        if (BuildConfig.CAMERA_STARTUP_TIMING) {
            verify(view.getStartupTiming()).mark(7L, CameraStartupTiming.SHARP_DRAW_SUBMITTED);
        } else {
            verify(view.getStartupTiming(), never()).mark(anyLong(), anyInt());
        }
        gl.verify(() -> GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4));
        gl.verify(() -> GLES20.glViewport(180, 0, 1080, 1920));
    }

    @Test public void resultAfterTextureSchedulesOneDrawWithTheSameBufferTransform() {
        long generation = renderer.beginImageChange(9, 16);
        renderer.setSharpRect(new Rect(180, 0, 1260, 1920));
        frame(210);
        renderer.onDrawFrame(null);
        assertBlackOnly();

        clearInvocations(view);
        gl.clearInvocations();
        renderer.admitCurrentImage(generation);
        verify(view, times(1)).requestRender();
        renderer.onDrawFrame(null);

        verify(texture, times(1)).getTransformMatrix(any(float[].class));
        verify(view, times(1)).firstPreviewFrameDrawn(210);
        gl.verify(() -> GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4), times(1));
        gl.verify(() -> GLES20.glUniformMatrix4fv(eq(41), eq(1), eq(false),
                argThat(matrix -> Arrays.equals(matrix, SURFACE_TRANSFORM)), eq(0)),
                times(1));
    }

    @Test public void resultBeforeTextureReleasesOnlyItsFirstAcquiredBuffer() {
        long generation = renderer.beginImageChange(9, 16);
        renderer.setSharpRect(new Rect(180, 0, 1260, 1920));
        renderer.admitCurrentImage(generation);

        clearInvocations(view);
        gl.clearInvocations();
        frame(211);
        verify(view, times(1)).requestRender();
        renderer.onDrawFrame(null);

        verify(texture, times(1)).getTransformMatrix(any(float[].class));
        verify(view, times(1)).firstPreviewFrameDrawn(211);
        gl.verify(() -> GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4), times(1));
        gl.verify(() -> GLES20.glUniformMatrix4fv(eq(41), eq(1), eq(false),
                argThat(matrix -> Arrays.equals(matrix, SURFACE_TRANSFORM)), eq(0)),
                times(1));
    }

    @Test public void currentResultReleasesTheOwnedTextureBufferAfterTimestampMismatch() {
        long generation = renderer.beginImageChange(9, 16);
        renderer.setSharpRect(new Rect(180, 0, 1260, 1920));
        frame(200);
        renderer.onDrawFrame(null);
        assertBlackOnly();

        renderer.admitCurrentImage(generation);
        renderer.onDrawFrame(null);

        assertFalse(renderer.isImageChangePending(generation));
        gl.verify(() -> GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4));
    }

    @Test public void currentResultBeforeTextureReleasesTheFirstOwnedBuffer() {
        long generation = renderer.beginImageChange(9, 16);
        renderer.setSharpRect(new Rect(180, 0, 1260, 1920));
        renderer.admitCurrentImage(generation);
        frame(201);
        renderer.onDrawFrame(null);

        assertFalse(renderer.isImageChangePending(generation));
        gl.verify(() -> GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4));
    }

    @Test public void sameAspectWideModeChangeNeedsNoNewLayoutCallbackAndResultBeforeBufferWorks() {
        renderer.setSharpRect(new Rect(180, 0, 1260, 1920));
        long generation = renderer.beginImageChange(9, 16);
        renderer.admitImageTimestamp(generation, 300);
        renderer.onDrawFrame(null);
        assertBlackOnly();
        frame(300);
        renderer.onDrawFrame(null);
        assertFalse(renderer.isImageChangePending(generation));
        renderer.onDrawFrame(null);
        gl.verify(() -> GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4), times(2));
    }

    @Test public void replacedTransitionCannotBeReleasedByOldAdmissionOrForeignConsumer() {
        long old = renderer.beginImageChange(3, 4);
        long current = renderer.beginImageChange(3, 4);
        renderer.admitImageTimestamp(old, 400);
        frame(400);
        renderer.onDrawFrame(null);
        assertBlackOnly();
        renderer.admitImageTimestamp(current, 401);
        when(texture.getTimestamp()).thenReturn(401L);
        renderer.onFrameAvailable(mock(SurfaceTexture.class));
        renderer.onDrawFrame(null);
        assertTrue(renderer.isImageChangePending(current));
        gl.verify(() -> GLES20.glDrawArrays(anyInt(), anyInt(), anyInt()), never());
        renderer.onFrameAvailable(texture);
        renderer.onDrawFrame(null);
        assertFalse(renderer.isImageChangePending(current));
    }

    @Test public void boundedTimestampHistoryEvictsOldValuesWithoutPermittingApproximateMatches() {
        long generation = renderer.beginImageChange(3, 4);
        for (long timestamp = 1; timestamp <= 32; timestamp++) renderer.admitImageTimestamp(generation, timestamp);
        frame(1);
        renderer.onDrawFrame(null);
        assertBlackOnly();
        renderer.admitImageTimestamp(generation, 0);
        renderer.admitImageTimestamp(generation, -1);
        frame(0);
        renderer.onDrawFrame(null);
        assertTrue(renderer.isImageChangePending(generation));
        frame(32);
        renderer.onDrawFrame(null);
        assertFalse(renderer.isImageChangePending(generation));
    }

    @Test public void newTransitionAfterAcceptedFrameWaitsForItsOwnFreshImage() {
        long first = renderer.beginImageChange(3, 4);
        renderer.admitImageTimestamp(first, 500);
        frame(500);
        renderer.onDrawFrame(null);
        gl.clearInvocations();
        long second = renderer.beginImageChange(3, 4);
        renderer.setSharpRect(new Rect(0, 0, 1440, 1920));
        renderer.admitImageTimestamp(first, 500);
        renderer.onDrawFrame(null);
        assertBlackOnly();
        renderer.admitImageTimestamp(second, 501);
        frame(501);
        renderer.onDrawFrame(null);
        assertFalse(renderer.isImageChangePending(second));
        gl.verify(() -> GLES20.glViewport(0, 0, 1440, 1920), atLeastOnce());
    }

    @Test public void currentBufferAndResultCannotDrawUntilNewAspectLayoutHasArrived() {
        long generation = renderer.beginImageChange(9, 16);
        renderer.admitImageTimestamp(generation, 600);
        frame(600);
        renderer.onDrawFrame(null);
        assertBlackOnly();
        assertTrue(renderer.isImageChangePending(generation));
        renderer.setSharpRect(new Rect(180, 0, 1260, 1920));
        renderer.onDrawFrame(null);
        assertFalse(renderer.isImageChangePending(generation));
        gl.verify(() -> GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4));
    }

    @Test public void firstFrameNotificationCannotHoldRendererWhileControllerLockIsOwned() throws Exception {
        Object controllerLock = new Object();
        CountDownLatch callbackEntered = new CountDownLatch(1);
        CountDownLatch drawingReturned = new CountDownLatch(1);
        CountDownLatch admissionReturned = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        doAnswer(call -> (Runnable) () -> {
            callbackEntered.countDown();
            synchronized (controllerLock) {
                // Represents CaptureController.observeFirstPreviewFrame().
            }
        }).when(view).firstPreviewFrameNotification(anyLong());
        frame(700);
        Settings settings = PhotonCamera.getSettings();
        Thread drawing = new Thread(() -> {
            try (MockedStatic<GLES20> workerGl = mockStatic(GLES20.class);
                 MockedStatic<PhotonCamera> workerApp = mockStatic(PhotonCamera.class)) {
                workerApp.when(PhotonCamera::getSettings).thenReturn(settings);
                renderer.onDrawFrame(null);
                drawingReturned.countDown();
            } catch (Throwable error) {
                failure.compareAndSet(null, error);
            }
        }, "first-frame-draw");
        Thread admission = new Thread(() -> {
            try {
                renderer.admitImageTimestamp(1, 700);
                admissionReturned.countDown();
            } catch (Throwable error) {
                failure.compareAndSet(null, error);
            }
        }, "preview-result-admission");
        try {
            synchronized (controllerLock) {
                drawing.start();
                assertTrue(callbackEntered.await(5, TimeUnit.SECONDS));
                admission.start();
                assertTrue("controller-owned admission must not wait on the renderer monitor",
                        admissionReturned.await(1, TimeUnit.SECONDS));
            }
        } finally {
            drawing.join(5000);
            admission.join(5000);
        }
        assertTrue(drawingReturned.await(1, TimeUnit.SECONDS));
        assertNull(failure.get());
    }

    @Test public void replacedFirstFrameListenerCannotBeClearedByAnOldDrawEvent() {
        GLPreview preview = mock(GLPreview.class, CALLS_REAL_METHODS);
        GLPreview.FirstPreviewFrameListener oldListener =
                mock(GLPreview.FirstPreviewFrameListener.class);
        GLPreview.FirstPreviewFrameListener currentListener =
                mock(GLPreview.FirstPreviewFrameListener.class);
        preview.setFirstPreviewFrameListener(oldListener);
        Runnable oldEvent = preview.firstPreviewFrameNotification(701);
        preview.setFirstPreviewFrameListener(currentListener);

        assertNotNull(oldEvent);
        oldEvent.run();
        verifyNoInteractions(oldListener, currentListener);
        assertFalse(preview.clearFirstPreviewFrameListener(oldListener));

        Runnable currentEvent = preview.firstPreviewFrameNotification(702);
        assertNotNull(currentEvent);
        currentEvent.run();
        verify(currentListener).onFrame(702);
        assertTrue(preview.clearFirstPreviewFrameListener(currentListener));
    }

    private void frame(long timestamp) {
        when(texture.getTimestamp()).thenReturn(timestamp);
        renderer.onFrameAvailable(texture);
    }

    private void assertBlackOnly() {
        gl.verify(() -> GLES20.glClearColor(0f, 0f, 0f, 1f), atLeastOnce());
        gl.verify(() -> GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT), atLeastOnce());
        gl.verify(() -> GLES20.glDrawArrays(anyInt(), anyInt(), anyInt()), never());
    }
}
