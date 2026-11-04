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

    @Before public void initialiseCompiledRendererPath() {
        app = mockStatic(PhotonCamera.class);
        gl = mockStatic(GLES20.class);
        app.when(PhotonCamera::getSettings).thenReturn(mock(Settings.class));
        view = mock(GLPreview.class);
        when(view.getResources()).thenReturn(mock(Resources.class));
        when(view.getStartupTiming()).thenReturn(mock(CameraStartupTiming.class));
        renderer = new MainRenderer(view);
        texture = mock(SurfaceTexture.class);
        ReflectionHelpers.setField(renderer, "mSTexture", texture);
        ReflectionHelpers.setField(renderer, "hTex", new int[]{1});
        ReflectionHelpers.setField(renderer, "mGLInit", true);
        for (String field : new String[]{"mSharpProgram", "mBlurOesProgram", "mBlur2dProgram",
                "mPanelBlurProgram", "mEdgeBlurProgram"}) ReflectionHelpers.setField(renderer, field, 1);
        ReflectionHelpers.setField(renderer, "mViewW", 1440);
        ReflectionHelpers.setField(renderer, "mViewH", 1920);
        renderer.setSharpRect(new Rect(0, 0, 1440, 1920));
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
