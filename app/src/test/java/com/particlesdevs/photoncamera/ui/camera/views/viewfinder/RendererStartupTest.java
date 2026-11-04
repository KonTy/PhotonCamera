package com.particlesdevs.photoncamera.ui.camera.views.viewfinder;

import android.content.res.Resources;
import android.graphics.SurfaceTexture;
import android.opengl.GLES20;

import androidx.core.content.ContextCompat;

import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.util.AssetLoader;
import com.particlesdevs.photoncamera.util.CameraStartupTiming;

import org.junit.Test;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class RendererStartupTest {
    @Test public void textureIsPublishedBeforeShadersButNoDrawCanRunDuringInitialization() throws Exception {
        GLPreview view = mock(GLPreview.class);
        when(view.getResources()).thenReturn(mock(Resources.class));
        when(view.getStartupTiming()).thenReturn(new CameraStartupTiming());
        AssetLoader assets = mock(AssetLoader.class);
        List<String> events = new ArrayList<>();
        when(assets.getString(anyString())).thenAnswer(call -> {
            events.add("shader");
            return "void main() {}";
        });
        try (MockedStatic<PhotonCamera> app = mockStatic(PhotonCamera.class);
             MockedStatic<GLES20> gl = mockStatic(GLES20.class);
             MockedStatic<ContextCompat> colors = mockStatic(ContextCompat.class);
             MockedConstruction<SurfaceTexture> textures = mockConstruction(SurfaceTexture.class)) {
            app.when(PhotonCamera::getAssetLoader).thenReturn(assets);
            app.when(PhotonCamera::getSettings).thenReturn(mock(Settings.class));
            gl.when(GLES20::glCreateProgram).thenReturn(11, 12, 13, 14, 15);
            gl.when(() -> GLES20.glGetShaderiv(anyInt(), eq(GLES20.GL_COMPILE_STATUS), any(int[].class), eq(0)))
                    .thenAnswer(call -> { ((int[]) call.getArgument(2))[0] = 1; return null; });
            gl.when(() -> GLES20.glGetProgramiv(anyInt(), eq(GLES20.GL_LINK_STATUS), any(int[].class), eq(0)))
                    .thenAnswer(call -> { ((int[]) call.getArgument(2))[0] = 1; return null; });
            MainRenderer renderer = new MainRenderer(view);
            doAnswer(call -> {
                events.add("texture");
                assertSame(renderer.getmSTexture(), call.getArgument(0));
                renderer.onDrawFrame(null);
                gl.verify(() -> GLES20.glDrawArrays(anyInt(), anyInt(), anyInt()), never());
                return null;
            }).when(view).fireOnSurfaceTextureAvailable(any(SurfaceTexture.class), eq(0), eq(0));
            renderer.onSurfaceCreated(null, null);
            assertEquals("texture", events.get(0));
            assertTrue(events.subList(1, events.size()).stream().allMatch("shader"::equals));
            gl.verify(GLES20::glCreateProgram, times(5));
            assertTrue((boolean) field(renderer, "mGLInit"));
            assertEquals(11, field(renderer, "mSharpProgram"));
            renderer.onFrameAvailable(textures.constructed().get(0));
            renderer.onDrawFrame(null);
            verify(textures.constructed().get(0)).updateTexImage();
            gl.verify(() -> GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4));
            gl.clearInvocations();
            renderer.onSurfaceCreated(null, null);
            assertEquals(4, textures.constructed().size());
            assertSame(textures.constructed().get(2), renderer.getmSTexture());
            gl.verify(GLES20::glCreateProgram, times(5));
            assertEquals("texture", events.get(9));
            verify(view).fireOnSurfaceTextureAvailable(textures.constructed().get(2), 0, 0);
        }
    }

    @Test public void failedShaderDoesNotReportSuccessfulProgramsOrSharpDraw() {
        GLPreview view = mock(GLPreview.class);
        when(view.getResources()).thenReturn(mock(Resources.class));
        CameraStartupTiming timing = mock(CameraStartupTiming.class);
        when(view.getStartupTiming()).thenReturn(timing);
        AssetLoader assets = mock(AssetLoader.class);
        when(assets.getString(anyString())).thenReturn("void main() {}");
        try (MockedStatic<PhotonCamera> app = mockStatic(PhotonCamera.class);
             MockedStatic<GLES20> gl = mockStatic(GLES20.class);
             MockedConstruction<SurfaceTexture> textures = mockConstruction(SurfaceTexture.class)) {
            app.when(PhotonCamera::getAssetLoader).thenReturn(assets);
            app.when(PhotonCamera::getSettings).thenReturn(mock(Settings.class));
            MainRenderer renderer = new MainRenderer(view);
            renderer.onSurfaceCreated(null, null);
            renderer.onFrameAvailable(textures.constructed().get(0));
            renderer.onDrawFrame(null);
            verify(timing, never()).mark(CameraStartupTiming.GL_PROGRAMS_READY);
            verify(timing, never()).mark(anyLong(), eq(CameraStartupTiming.SHARP_DRAW_SUBMITTED));
            verify(view).fireOnSurfaceTextureAvailable(textures.constructed().get(0), 0, 0);
        }
    }

    private static Object field(Object owner, String name) throws Exception {
        Field field = MainRenderer.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(owner);
    }
}
