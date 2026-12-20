package com.particlesdevs.photoncamera.processing.autoframe;

import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES11Ext;
import android.opengl.GLES30;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import android.view.Surface;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import com.particlesdevs.photoncamera.processing.encoder.RecorderClock;

/**
 * Camera to encoder stage for Auto Framing. The camera renders full-resolution (8K) frames into a
 * SurfaceTexture; each frame is cropped by the {@link AutoFramePath} window and scaled straight
 * into the smaller encoder surface. There is no frame ring: the path is causal, so no 8K frame is
 * ever copied or held. Only encoder presentation times are converted to monotonic time.
 */
public final class AutoFrameGlRenderer {
    /** Supplies the tracked subject centre in upright-normalised coordinates, or null. */
    public interface SubjectSource {
        double[] subject();
    }

    private static final String TAG = "AutoFrameGl";
    private static final int EGL_RECORDABLE_ANDROID = 0x3142;

    private static final String VERTEX = "#version 300 es\n"
            + "out vec2 vUv;\n"
            + "void main() {\n"
            + "  vec2 p = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2));\n"
            + "  vUv = p;\n"
            + "  gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);\n"
            + "}\n";

    // Output uv (y down) -> upright crop point -> sensor point -> texture coordinate.
    private static final String FRAGMENT = "#version 300 es\n"
            + "#extension GL_OES_EGL_image_external_essl3 : require\n"
            + "precision highp float;\n"
            + "in vec2 vUv;\n"
            + "uniform samplerExternalOES uTex;\n"
            + "uniform mat4 uStm;\n"
            + "uniform vec4 uCrop;\n" // left, top, width, height
            + "uniform vec2 uRot;\n"  // cos, sin
            + "out vec4 oColor;\n"
            + "void main() {\n"
            + "  vec2 p = uCrop.xy + vec2(vUv.x, 1.0 - vUv.y) * uCrop.zw - 0.5;\n"
            + "  vec2 s = vec2(uRot.x * p.x + uRot.y * p.y, -uRot.y * p.x + uRot.x * p.y) + 0.5;\n"
            + "  oColor = texture(uTex, (uStm * vec4(s.x, 1.0 - s.y, 0.0, 1.0)).xy);\n"
            + "}\n";

    private final Surface target;
    private final long sensorOffsetNs;
    private final int srcW, srcH, rotation;
    private final AutoFramePath path;
    private final SubjectSource subjects;
    private final HandlerThread thread = new HandlerThread("autoframe-gl");
    private Handler handler;

    private EGLDisplay display = EGL14.EGL_NO_DISPLAY;
    private EGLContext context = EGL14.EGL_NO_CONTEXT;
    private EGLSurface eglSurface = EGL14.EGL_NO_SURFACE;
    private SurfaceTexture cameraTexture;
    private Surface inputSurface;
    private int oesTexture, program, stmU, cropU, rotU;
    private final float[] stm = new float[16];
    private volatile boolean stopped;
    private int framesOut;
    private long firstTs, lastTs;

    public AutoFrameGlRenderer(Surface encoderSurface, int srcW, int srcH, int rotationDegrees,
                               boolean realtime, AutoFramePath path, SubjectSource subjects) {
        sensorOffsetNs = RecorderClock.sensorOffsetNs(realtime);
        this.target = encoderSurface;
        this.srcW = srcW;
        this.srcH = srcH;
        this.rotation = rotationDegrees;
        this.path = path;
        this.subjects = subjects;
    }

    /** Creates the GL thread and returns the Surface the camera must render to. */
    public Surface start() {
        thread.start();
        handler = new Handler(thread.getLooper());
        CountDownLatch ready = new CountDownLatch(1);
        Throwable[] failure = new Throwable[1];
        handler.post(() -> {
            try {
                initGl();
            } catch (Throwable t) {
                failure[0] = t;
            }
            ready.countDown();
        });
        try {
            if (!ready.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("AutoFrame GL init timed out");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
        if (failure[0] != null) {
            stop();
            throw new IllegalStateException("AutoFrame GL init failed", failure[0]);
        }
        return inputSurface;
    }

    public int framesWritten() {
        return framesOut;
    }

    /** Average output fps so far, for encoder-budget measurements. */
    public double averageFps() {
        return lastTs > firstTs ? (framesOut - 1) * 1e9 / (lastTs - firstTs) : 0;
    }

    public void stop() {
        if (stopped) return;
        stopped = true;
        if (handler == null) {
            thread.quit();
            return;
        }
        CountDownLatch done = new CountDownLatch(1);
        handler.post(() -> {
            releaseGl();
            done.countDown();
        });
        try {
            done.await(3, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        thread.quitSafely();
    }

    private void onCameraFrame() {
        if (stopped || cameraTexture == null) return;
        try {
            cameraTexture.updateTexImage();
        } catch (RuntimeException e) {
            return;
        }
        cameraTexture.getTransformMatrix(stm);
        long ts = cameraTexture.getTimestamp();
        AutoFramePath.Crop c = path.update(ts, subjects.subject());
        double rad = Math.toRadians(rotation);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        GLES30.glUseProgram(program);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexture);
        GLES30.glUniformMatrix4fv(stmU, 1, false, stm, 0);
        GLES30.glUniform4f(cropU, (float) c.left(), (float) c.top(), (float) c.w, (float) c.h);
        GLES30.glUniform2f(rotU, (float) Math.cos(rad), (float) Math.sin(rad));
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3);
        EGLExt.eglPresentationTimeANDROID(display, eglSurface, ts - sensorOffsetNs);
        if (!EGL14.eglSwapBuffers(display, eglSurface)) {
            Log.e(TAG, "eglSwapBuffers failed");
            return;
        }
        if (framesOut++ == 0) firstTs = ts;
        lastTs = ts;
        if (framesOut % 60 == 0) {
            Log.i(TAG, "frames=" + framesOut + " fps=" + String.format(java.util.Locale.US, "%.1f", averageFps())
                    + String.format(java.util.Locale.US, " crop=%.3f,%.3f", c.cx, c.cy));
        }
    }

    private void initGl() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        int[] version = new int[2];
        if (display == null || !EGL14.eglInitialize(display, version, 0, version, 1)) {
            throw new IllegalStateException("eglInitialize failed");
        }
        int[] attribs = {
                EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                EGL_RECORDABLE_ANDROID, 1,
                EGL14.EGL_NONE};
        EGLConfig[] configs = new EGLConfig[1];
        int[] count = new int[1];
        if (!EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, count, 0) || count[0] == 0) {
            throw new IllegalStateException("No recordable EGL config");
        }
        context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
                new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE}, 0);
        eglSurface = EGL14.eglCreateWindowSurface(display, configs[0], target, new int[]{EGL14.EGL_NONE}, 0);
        if (context == EGL14.EGL_NO_CONTEXT || eglSurface == EGL14.EGL_NO_SURFACE
                || !EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)) {
            throw new IllegalStateException("EGL context/surface setup failed");
        }
        program = program(VERTEX, FRAGMENT);
        stmU = GLES30.glGetUniformLocation(program, "uStm");
        cropU = GLES30.glGetUniformLocation(program, "uCrop");
        rotU = GLES30.glGetUniformLocation(program, "uRot");
        GLES30.glUseProgram(program);
        GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "uTex"), 0);

        int[] tex = new int[1];
        GLES30.glGenTextures(1, tex, 0);
        oesTexture = tex[0];
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexture);
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);

        cameraTexture = new SurfaceTexture(oesTexture);
        cameraTexture.setDefaultBufferSize(srcW, srcH);
        cameraTexture.setOnFrameAvailableListener(t -> {
            Handler h = handler;
            if (h != null && !stopped) h.post(this::onCameraFrame);
        }, handler);
        inputSurface = new Surface(cameraTexture);
    }

    private void releaseGl() {
        try {
            if (inputSurface != null) inputSurface.release();
            if (cameraTexture != null) {
                cameraTexture.setOnFrameAvailableListener(null);
                cameraTexture.release();
            }
            if (display != EGL14.EGL_NO_DISPLAY) {
                GLES30.glDeleteTextures(1, new int[]{oesTexture}, 0);
                GLES30.glDeleteProgram(program);
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, eglSurface);
                if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context);
                EGL14.eglTerminate(display);
            }
        } catch (RuntimeException e) {
            Log.e(TAG, "AutoFrame GL release failed", e);
        }
        display = EGL14.EGL_NO_DISPLAY;
        target.release();
    }

    private static int program(String vertex, String fragment) {
        int vs = shader(GLES30.GL_VERTEX_SHADER, vertex);
        int fs = shader(GLES30.GL_FRAGMENT_SHADER, fragment);
        int p = GLES30.glCreateProgram();
        GLES30.glAttachShader(p, vs);
        GLES30.glAttachShader(p, fs);
        GLES30.glLinkProgram(p);
        int[] ok = new int[1];
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) throw new IllegalStateException("AutoFrame link: " + GLES30.glGetProgramInfoLog(p));
        GLES30.glDeleteShader(vs);
        GLES30.glDeleteShader(fs);
        return p;
    }

    private static int shader(int type, String source) {
        int s = GLES30.glCreateShader(type);
        GLES30.glShaderSource(s, source);
        GLES30.glCompileShader(s);
        int[] ok = new int[1];
        GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) throw new IllegalStateException("AutoFrame shader: " + GLES30.glGetShaderInfoLog(s));
        return s;
    }
}
