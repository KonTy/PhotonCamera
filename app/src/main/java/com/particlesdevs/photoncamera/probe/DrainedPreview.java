package com.particlesdevs.photoncamera.probe;

import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.GLES20;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.Surface;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * A preview surface whose frames are consumed. An undrained SurfaceTexture stalls the camera after
 * its first buffers, which made constrained high-speed probes report zero frames.
 */
final class DrainedPreview implements AutoCloseable {
    private final HandlerThread thread = new HandlerThread("probe-preview");
    private final Handler handler;
    private EGLDisplay display = EGL14.EGL_NO_DISPLAY;
    private EGLContext context = EGL14.EGL_NO_CONTEXT;
    private EGLSurface pbuffer = EGL14.EGL_NO_SURFACE;
    private SurfaceTexture texture;
    private Surface surface;

    DrainedPreview(int width, int height) {
        thread.start();
        handler = new Handler(thread.getLooper());
        CountDownLatch ready = new CountDownLatch(1);
        handler.post(() -> {
            try {
                display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
                int[] v = new int[2];
                EGL14.eglInitialize(display, v, 0, v, 1);
                EGLConfig[] cfg = new EGLConfig[1];
                int[] n = new int[1];
                EGL14.eglChooseConfig(display, new int[]{EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
                        EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE}, 0, cfg, 0, 1, n, 0);
                context = EGL14.eglCreateContext(display, cfg[0], EGL14.EGL_NO_CONTEXT,
                        new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE}, 0);
                pbuffer = EGL14.eglCreatePbufferSurface(display, cfg[0],
                        new int[]{EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE}, 0);
                EGL14.eglMakeCurrent(display, pbuffer, pbuffer, context);
                int[] tex = new int[1];
                GLES20.glGenTextures(1, tex, 0);
                texture = new SurfaceTexture(tex[0]);
                texture.setDefaultBufferSize(width, height);
                texture.setOnFrameAvailableListener(t -> {
                    try { t.updateTexImage(); } catch (RuntimeException ignored) { }
                }, handler);
                surface = new Surface(texture);
            } finally {
                ready.countDown();
            }
        });
        try {
            ready.await(2, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Null when no EGL context could be created. */
    Surface surface() { return surface; }

    @Override public void close() {
        CountDownLatch done = new CountDownLatch(1);
        handler.post(() -> {
            try {
                if (surface != null) surface.release();
                if (texture != null) texture.release();
                if (display != EGL14.EGL_NO_DISPLAY) {
                    EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                    if (pbuffer != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, pbuffer);
                    if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context);
                    EGL14.eglTerminate(display);
                }
            } finally {
                done.countDown();
            }
        });
        try {
            done.await(2, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        thread.quitSafely();
    }
}
