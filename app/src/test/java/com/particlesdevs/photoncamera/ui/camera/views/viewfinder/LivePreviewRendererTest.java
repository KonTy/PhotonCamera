package com.particlesdevs.photoncamera.ui.camera.views.viewfinder;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import org.junit.Test;
import org.mockito.MockedStatic;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.util.ReflectionHelpers;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

/** Uses the retained real renderer/fit fixture; GLES calls are submission witnesses, not pixels. */
public class LivePreviewRendererTest extends WarmPreviewAspectTest {
    @Test public void bothLandscapeDirectionsKeepSensorTopUpright() {
        MainRenderer renderer = ReflectionHelpers.getField(this, "renderer");
        float[] retainedOppoSurfaceTransform = {
                0, -1, 0, 0,
                -1, 0, 0, 0,
                0, 0, 1, 0,
                1, 1, 0, 1,
        };
        for (int display : new int[]{
                android.view.Surface.ROTATION_90,
                android.view.Surface.ROTATION_270}) {
            renderer.setDisplayOrientation(90, display);
            float[] matrix = ReflectionHelpers.getField(renderer, "mTexRotateMatrix");
            int rotation = com.particlesdevs.photoncamera.control.SubjectFrameMapping
                    .rotationOf(matrix);
            assertEquals(90, rotation);
            assertEquals("Screen top must sample the SurfaceTexture top",
                    0d, sampledSurfaceV(rotation, retainedOppoSurfaceTransform), 1e-6);
        }
    }

    private static double sampledSurfaceV(int rotation, float[] surfaceTransform) {
        double radians = Math.toRadians(rotation);
        double cos = Math.cos(radians);
        double sin = Math.sin(radians);
        double vertexX = sin;
        double vertexY = cos;
        double u = (vertexX + 1) / 2;
        double v = (1 - vertexY) / 2;
        return surfaceTransform[1] * u + surfaceTransform[5] * v
                + surfaceTransform[13];
    }

    @Test public void actualRendererKeepsOldFitThenDrawsOnlyCurrentNonrewindingNativeFeed() {
        MainRenderer renderer = ReflectionHelpers.getField(this, "renderer");
        SurfaceTexture photo = ReflectionHelpers.getField(this, "texture");
        SurfaceTexture video = mock(SurfaceTexture.class);
        GLPreview preview = ReflectionHelpers.getField(this, "preview");
        MockedStatic<GLES20> gl = ReflectionHelpers.getField(this, "gl");
        ReflectionHelpers.setField(renderer, "secondaryTexture", video);
        ReflectionHelpers.setField(renderer, "hTex", new int[]{11, 12});
        renderer.activateDualPreview(true, 0);
        renderer.setSharpRect(new Rect(0, 0, 1440, 1920));
        when(photo.getTimestamp()).thenReturn(200L);
        renderer.onFrameAvailable(photo);
        renderer.onDrawFrame(null);
        long generation = renderer.beginLiveImageChange(1, 1080, 1920);
        renderer.setSharpRect(new Rect(180, 0, 1260, 1920));
        when(photo.getTimestamp()).thenReturn(201L);
        when(video.getTimestamp()).thenReturn(100L);
        renderer.onFrameAvailable(photo);
        renderer.onFrameAvailable(video);
        renderer.admitLiveImage(generation, 100, 7, 9, 1000);
        gl.clearInvocations();
        renderer.onDrawFrame(null);
        assertTrue(renderer.liveImageChangePending());
        gl.verify(() -> GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 11));
        verify(preview).livePreviewDrawn(eq(generation), eq(201L), eq(false), eq(true),
                eq(0L), eq(-1), eq(0L), anyLong());
        when(video.getTimestamp()).thenReturn(202L);
        renderer.onFrameAvailable(video);
        renderer.admitLiveImage(generation, 202, 7, 9, 1000);
        gl.clearInvocations();
        renderer.onDrawFrame(null);
        assertFalse(renderer.liveImageChangePending());
        gl.verify(() -> GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 12));
        verify(preview).livePreviewDrawn(eq(generation), eq(202L), eq(true), eq(true),
                eq(7L), eq(9), eq(1000L), anyLong());
        when(video.getTimestamp()).thenReturn(203L);
        renderer.onFrameAvailable(video);
        renderer.onDrawFrame(null);
        verify(preview).livePreviewDrawn(eq(generation), eq(203L), eq(false), eq(true),
                eq(0L), eq(-1), eq(0L), anyLong());
        assertEquals(0, renderer.getBlackPreviewDraws());
        verify(photo, never()).setDefaultBufferSize(anyInt(), anyInt());
        verify(video, never()).setDefaultBufferSize(anyInt(), anyInt());
        verify(photo, never()).release();
        verify(video, never()).release();
        assertEquals(1440, (int) ReflectionHelpers.getField(renderer, "mViewW"));
        assertEquals(1920, (int) ReflectionHelpers.getField(renderer, "mViewH"));
    }

    @Test public void bothLandscapeDirectionsKeepOldFeedFittedAndRetainNativeConsumersUntilExactTargetDraw() {
        MainRenderer renderer = ReflectionHelpers.getField(this, "renderer");
        SurfaceTexture photo = ReflectionHelpers.getField(this, "texture");
        SurfaceTexture video = mock(SurfaceTexture.class);
        MockedStatic<GLES20> gl = ReflectionHelpers.getField(this, "gl");
        ReflectionHelpers.setField(renderer, "secondaryTexture", video);
        ReflectionHelpers.setField(renderer, "hTex", new int[]{11, 12});
        renderer.activateDualPreview(true, 0);
        renderer.setPreviewGeometry(new Rect(0, 0, 1440, 1920), new Rect(0, 0, 1440, 1920));
        when(photo.getTimestamp()).thenReturn(200L);
        renderer.onFrameAvailable(photo);
        renderer.onDrawFrame(null);
        long generation = renderer.beginLiveImageChange(1, 1080, 1920);
        when(video.getTimestamp()).thenReturn(202L);
        renderer.onFrameAvailable(video);
        for (int display : new int[]{1, 3, 0}) {
            int width = display == 0 ? 1440 : 1920, height = display == 0 ? 1920 : 1440;
            renderer.onSurfaceChanged(null, width, height);
            renderer.setDisplayOrientation(90, display);
            Rect viewport = new Rect(0, 0, width, height);
            Rect target = display == 0 ? new Rect(180, 0, 1260, 1920) : new Rect(0, 180, 1920, 1260);
            renderer.setPreviewGeometry(target, viewport);
            gl.clearInvocations();
            renderer.onDrawFrame(null);
            assertTrue(renderer.liveImageChangePending());
            gl.verify(() -> GLES20.glViewport(0, 0, width, height), atLeastOnce());
            gl.verify(() -> GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, 11));
            float[] matrix = ReflectionHelpers.getField(renderer, "mTexRotateMatrix");
            assertEquals(display == android.view.Surface.ROTATION_0 ? 180 : 90,
                    com.particlesdevs.photoncamera.control.SubjectFrameMapping.rotationOf(matrix));
            assertSame(photo, renderer.getmSTexture());
            assertSame(video, renderer.getSecondaryTexture());
        }
        renderer.admitLiveImage(generation, 202, 7, 9, 1000);
        renderer.onDrawFrame(null);
        assertFalse(renderer.liveImageChangePending());
        verify(photo, never()).release();
        verify(video, never()).release();
        verify(photo, never()).setDefaultBufferSize(anyInt(), anyInt());
        verify(video, never()).setDefaultBufferSize(anyInt(), anyInt());
    }

    @Test public void sharpAndBlurMirrorUniformsFollowScreenHorizontalAxisInEveryDisplayRotation() {
        MainRenderer renderer = ReflectionHelpers.getField(this, "renderer");
        SurfaceTexture texture = ReflectionHelpers.getField(this, "texture");
        MockedStatic<GLES20> gl = ReflectionHelpers.getField(this, "gl");
        ReflectionHelpers.setField(renderer, "mirror", 77);
        ReflectionHelpers.setField(renderer, "uOesMirror", 78);
        when(texture.getTimestamp()).thenReturn(200L);
        renderer.onFrameAvailable(texture);
        try (MockedStatic<android.opengl.GLES30> gl30 = mockStatic(android.opengl.GLES30.class)) {
            for (int sensor : new int[]{90, 270}) {
                for (int display = 0; display < 4; display++) {
                    for (boolean front : new boolean[]{true, false}) {
                        renderer.setDisplayOrientation(sensor, display);
                        renderer.setMirror(front);
                        int expected = front ? (display % 2 == 0 ? 1 : 2) : 0;
                        gl.clearInvocations();
                        renderer.onDrawFrame(null);
                        gl.verify(() -> GLES20.glUniform1i(77, expected));
                        renderer.runBlurPasses(32f, 0, 0, 1440, 1920, 1);
                        gl.verify(() -> GLES20.glUniform1i(78, expected));
                    }
                }
            }
        }
    }

    @Test public void consumerRetirementReleasesBothAndLateFramesCannotRearmDrawing() {
        MainRenderer renderer = ReflectionHelpers.getField(this, "renderer");
        SurfaceTexture photo = ReflectionHelpers.getField(this, "texture");
        SurfaceTexture video = mock(SurfaceTexture.class);
        ReflectionHelpers.setField(renderer, "secondaryTexture", video);
        renderer.activateDualPreview(true, 0);
        renderer.beginLiveImageChange(1, 1080, 1920);
        renderer.releaseConsumers();
        renderer.onFrameAvailable(photo);
        renderer.onFrameAvailable(video);
        renderer.onDrawFrame(null);
        verify(photo).setOnFrameAvailableListener(null);
        verify(video).setOnFrameAvailableListener(null);
        verify(photo).release();
        verify(video).release();
        assertNull(renderer.getmSTexture());
        assertNull(renderer.getSecondaryTexture());
        assertFalse(renderer.canSwitchLivePreview());
        assertFalse(renderer.liveImageChangePending());
    }

    @Test public void gridUsesFittedViewDimensionsNotTheLargerSharedWindowCanvas() {
        MockedStatic<PreferenceKeys> preferences = ReflectionHelpers.getField(this, "preferences");
        preferences.when(PreferenceKeys::getGridValue).thenReturn(1);
        SurfaceViewOverViewfinder grid = new SurfaceViewOverViewfinder(RuntimeEnvironment.getApplication(), null);
        grid.layout(0, 0, 1080, 1920);
        Canvas canvas = mock(Canvas.class);
        when(canvas.getWidth()).thenReturn(1440);
        when(canvas.getHeight()).thenReturn(2560);
        grid.onDraw(canvas);
        verify(canvas).drawLine(eq(360f), eq(0f), eq(360f), eq(1920f), any(Paint.class));
        verify(canvas).drawLine(eq(720f), eq(0f), eq(720f), eq(1920f), any(Paint.class));
        verify(canvas).drawLine(eq(0f), eq(640f), eq(1080f), eq(640f), any(Paint.class));
        assertFalse(android.view.SurfaceView.class.isAssignableFrom(grid.getClass()));
    }

    @Test public void requestInvalidationBetweenSelectionAndSubmissionSerializesAfterSharpDraw() throws Exception {
        assertMidDrawOwnershipChange(0);
    }

    @Test public void rapidReversalBetweenSelectionAndSubmissionSerializesAfterSharpDraw() throws Exception {
        assertMidDrawOwnershipChange(1);
    }

    @Test public void consumerRetirementBetweenSelectionAndSubmissionCannotReleaseInUseTexture() throws Exception {
        assertMidDrawOwnershipChange(2);
    }

    @Test public void rotationBetweenSelectionAndSubmissionSerializesAfterSharpDraw() throws Exception {
        assertMidDrawOwnershipChange(3);
    }

    private void assertMidDrawOwnershipChange(int change) throws Exception {
        MainRenderer renderer = ReflectionHelpers.getField(this, "renderer");
        SurfaceTexture photo = ReflectionHelpers.getField(this, "texture");
        SurfaceTexture video = mock(SurfaceTexture.class);
        GLPreview preview = ReflectionHelpers.getField(this, "preview");
        ReflectionHelpers.setField(renderer, "secondaryTexture", video);
        ReflectionHelpers.setField(renderer, "hTex", new int[]{11, 12});
        renderer.activateDualPreview(true, 0);
        renderer.setSharpRect(new Rect(0, 0, 1440, 1920));
        when(photo.getTimestamp()).thenReturn(200L);
        renderer.onFrameAvailable(photo);
        renderer.onDrawFrame(null);
        long generation = renderer.beginLiveImageChange(1, 1080, 1920);
        renderer.setSharpRect(new Rect(180, 0, 1260, 1920));
        when(video.getTimestamp()).thenReturn(202L);
        renderer.onFrameAvailable(video);
        renderer.admitLiveImage(generation, 202, 7, 9, 1000);
        CountDownLatch selected = new CountDownLatch(1), submit = new CountDownLatch(1);
        CountDownLatch mutationStarted = new CountDownLatch(1);
        List<String> order = Collections.synchronizedList(new ArrayList<>());
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicLong nextGeneration = new AtomicLong(generation);
        Settings settings = ReflectionHelpers.getField(this, "settings");
        doAnswer(call -> {
            assertFalse("Controller callback must run outside renderer ownership", Thread.holdsLock(renderer));
            order.add("callback");
            return null;
        }).when(preview).livePreviewDrawn(anyLong(), anyLong(), anyBoolean(), anyBoolean(),
                anyLong(), anyInt(), anyLong(), anyLong());
        Thread drawing = new Thread(() -> {
            try (MockedStatic<GLES20> workerGl = mockStatic(GLES20.class);
                 MockedStatic<PhotonCamera> workerApp = mockStatic(PhotonCamera.class)) {
                workerApp.when(PhotonCamera::getSettings).thenReturn(settings);
                workerGl.when(() -> GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)).thenAnswer(call -> {
                    selected.countDown();
                    assertTrue(submit.await(5, TimeUnit.SECONDS));
                    return null;
                });
                workerGl.when(() -> GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4))
                        .thenAnswer(call -> { order.add("sharp"); return null; });
                renderer.onDrawFrame(null);
            } catch (Throwable error) {
                failure.compareAndSet(null, error);
            }
        }, "preview-draw-check");
        Thread changing = new Thread(() -> {
            mutationStarted.countDown();
            try {
                if (change == 0) renderer.invalidateLiveImageAdmission(generation);
                else if (change == 1) nextGeneration.set(renderer.beginLiveImageChange(0, 1440, 1920));
                else if (change == 2) renderer.releaseConsumers();
                else renderer.setDisplayOrientation(90, 1);
                order.add("mutated");
            } catch (Throwable error) {
                failure.compareAndSet(null, error);
            }
        }, "preview-owner-check");
        drawing.start();
        try {
            assertTrue(selected.await(5, TimeUnit.SECONDS));
            changing.start();
            assertTrue(mutationStarted.await(5, TimeUnit.SECONDS));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (changing.getState() != Thread.State.BLOCKED && changing.isAlive()
                    && System.nanoTime() < deadline) Thread.yield();
            assertEquals(Thread.State.BLOCKED, changing.getState());
            assertEquals(MainRenderer.class.getName(), changing.getStackTrace()[0].getClassName());
            assertFalse(order.contains("sharp"));
            assertFalse(order.contains("mutated"));
            verify(photo, never()).release();
            verify(video, never()).release();
        } finally {
            submit.countDown();
            drawing.join(5000);
            if (changing.getState() != Thread.State.NEW) changing.join(5000);
        }
        assertFalse(drawing.isAlive());
        assertFalse(changing.isAlive());
        if (failure.get() != null) throw new AssertionError("Concurrent renderer operation failed", failure.get());
        assertTrue(order.indexOf("sharp") >= 0);
        assertTrue(order.indexOf("sharp") < order.indexOf("mutated"));
        assertTrue(order.contains("callback"));
        if (change == 2) {
            verify(photo).release();
            verify(video).release();
            assertNull(renderer.getmSTexture());
            assertNull(renderer.getSecondaryTexture());
            MockedStatic<GLES20> gl = ReflectionHelpers.getField(this, "gl");
            gl.clearInvocations();
            renderer.onDrawFrame(null);
            gl.verify(() -> GLES20.glDrawArrays(anyInt(), anyInt(), anyInt()), never());
        } else if (change == 3) {
            assertFalse(renderer.liveImageChangePending());
            assertNull(renderer.getSubjectFrameMapping());
            assertEquals(90, com.particlesdevs.photoncamera.control.SubjectFrameMapping.rotationOf(
                    ReflectionHelpers.getField(renderer, "mTexRotateMatrix")));
            verify(photo, never()).release();
            verify(video, never()).release();
        } else {
            assertTrue(renderer.liveImageChangePending());
            SurfaceTexture target = change == 1 ? photo : video;
            renderer.setSharpRect(change == 1 ? new Rect(0, 0, 1440, 1920)
                    : new Rect(180, 0, 1260, 1920));
            when(target.getTimestamp()).thenReturn(203L);
            renderer.onFrameAvailable(target);
            renderer.admitLiveImage(nextGeneration.get(), 203, 8, 10, 1001);
            renderer.onDrawFrame(null);
            assertFalse(renderer.liveImageChangePending());
        }
    }
}
