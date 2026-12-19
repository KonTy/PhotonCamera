package com.particlesdevs.photoncamera.processing.supersteady;

import android.graphics.SurfaceTexture;
import android.opengl.EGL14;
import android.opengl.EGLExt;
import android.opengl.GLES11Ext;
import android.opengl.GLES30;
import android.os.Handler;
import android.os.Looper;
import android.view.Surface;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Owns the decoder SurfaceTexture and the encoder EGL surface. One decoded
 * frame is analyzed at 512x384, then rendered through the admitted dynamic
 * crop without keeping another full-resolution frame in Java memory.
 */
final class SuperSteadySurfaceGraph implements AutoCloseable {
    private static android.opengl.EGLDisplay sharedDisplay =
            EGL14.EGL_NO_DISPLAY;
    private static final long FRAME_TIMEOUT_SECONDS = 30L;
    private static final String VERTEX_SHADER =
            "#version 300 es\n"
                    + "out vec2 vTex;\n"
                    + "void main() {\n"
                    + "  vec2 p = vec2(float((gl_VertexID << 1) & 2),"
                    + " float(gl_VertexID & 2));\n"
                    + "  vTex = p;\n"
                    + "  gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);\n"
                    + "}\n";
    private static final String FRAGMENT_SHADER =
            "#version 300 es\n"
                    + "#extension GL_OES_EGL_image_external_essl3 : require\n"
                    + "precision highp float;\n"
                    + "in vec2 vTex;\n"
                    + "uniform samplerExternalOES uTexture;\n"
                    + "uniform mat4 uTransform;\n"
                    + "uniform vec4 uCrop;\n"
                    + "uniform vec2 uSourceSize;\n"
                    + "uniform mat2 uInverse;\n"
                    + "uniform vec2 uCenterCorrection;\n"
                    + "uniform vec2 uTopCorrection;\n"
                    + "uniform vec2 uBottomCorrection;\n"
                    + "out vec4 oColor;\n"
                    + "void main() {\n"
                    + "  vec2 relative = (vTex - 0.5) * uCrop.zw;\n"
                    + "  vec2 rowCorrection = mix(uTopCorrection, uBottomCorrection, vTex.y);\n"
                    + "  vec2 sourcePixel = uCrop.xy + 0.5 * uCrop.zw\n"
                    + "      + uInverse * relative + uCenterCorrection + rowCorrection;\n"
                    + "  vec2 sourceUv = sourcePixel / uSourceSize;\n"
                    + "  vec4 sampled = vec4(sourceUv, 0.0, 1.0);\n"
                    + "  oColor = texture(uTexture, (uTransform * sampled).st);\n"
                    + "}\n";

    private android.opengl.EGLDisplay display = EGL14.EGL_NO_DISPLAY;
    private android.opengl.EGLContext context = EGL14.EGL_NO_CONTEXT;
    private android.opengl.EGLSurface outputEglSurface = EGL14.EGL_NO_SURFACE;
    private final int sourceWidth;
    private final int sourceHeight;
    private final int outputWidth;
    private final int outputHeight;
    private final int analysisWidth;
    private final int analysisHeight;
    private int program;
    private int sourceTexture;
    private int analysisTexture;
    private int analysisFramebuffer;
    private int transformUniform;
    private int cropUniform;
    private int sourceSizeUniform;
    private int inverseUniform;
    private int centerCorrectionUniform;
    private int topCorrectionUniform;
    private int bottomCorrectionUniform;
    private SurfaceTexture decoderTexture;
    private Surface decoderSurface;
    private CountDownLatch pendingFrame;
    private volatile boolean closed;
    private final float[] surfaceTransform = new float[16];
    private ByteBuffer analysisRgba;
    private final FloatBuffer[] analysisFlow = new FloatBuffer[2];
    private int analysisFlowIndex;

    static SuperSteadySurfaceGraph create(
            Surface encoderInput,
            int sourceWidth,
            int sourceHeight,
            int outputWidth,
            int outputHeight,
            int analysisWidth,
            int analysisHeight) {
        Objects.requireNonNull(encoderInput, "encoderInput");
        return new SuperSteadySurfaceGraph(
                encoderInput, sourceWidth, sourceHeight, outputWidth, outputHeight,
                analysisWidth, analysisHeight);
    }

    private SuperSteadySurfaceGraph(
            Surface encoderInput,
            int sourceWidth,
            int sourceHeight,
            int outputWidth,
            int outputHeight,
            int analysisWidth,
            int analysisHeight) {
        if (sourceWidth <= 0 || sourceHeight <= 0 || outputWidth <= 0 || outputHeight <= 0
                || analysisWidth <= 0 || analysisHeight <= 0) {
            throw new IllegalArgumentException("Surface graph dimensions must be positive");
        }
        this.sourceWidth = sourceWidth;
        this.sourceHeight = sourceHeight;
        this.outputWidth = outputWidth;
        this.outputHeight = outputHeight;
        this.analysisWidth = analysisWidth;
        this.analysisHeight = analysisHeight;
        try {
            initialize(encoderInput);
        } catch (RuntimeException error) {
            try {
                close();
            } catch (RuntimeException cleanup) {
                error.addSuppressed(cleanup);
            }
            throw error;
        }
    }

    Surface decoderSurface() {
        if (closed || decoderSurface == null)
            throw new IllegalStateException("Super Steady decoder surface is unavailable");
        return decoderSurface;
    }

    synchronized void expectFrame() {
        if (pendingFrame != null)
            throw new IllegalStateException("A Super Steady decoded frame is already pending");
        pendingFrame = new CountDownLatch(1);
    }

    void awaitFrame() throws InterruptedException {
        CountDownLatch latch;
        synchronized (this) {
            latch = pendingFrame;
        }
        if (latch == null)
            throw new IllegalStateException("No Super Steady decoded frame was requested");
        if (!latch.await(FRAME_TIMEOUT_SECONDS, TimeUnit.SECONDS))
            throw new IllegalStateException("Timed out waiting for the decoded Super Steady frame");
        synchronized (this) {
            if (pendingFrame == latch) pendingFrame = null;
        }
        ensureCurrent();
        decoderTexture.updateTexImage();
        decoderTexture.getTransformMatrix(surfaceTransform);
    }

    FloatBuffer analysisFrame() {
        ensureCurrent();
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, analysisFramebuffer);
        GLES30.glViewport(0, 0, analysisWidth, analysisHeight);
        draw(1f, 0f, 0f, 0f, sourceWidth, sourceHeight,
                0f, 0f, 0f, 0f, 0f, 0f);
        GLES30.glReadBuffer(GLES30.GL_COLOR_ATTACHMENT0);
        GLES30.glReadPixels(
                0, 0, analysisWidth, analysisHeight,
                GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, analysisRgba);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        analysisRgba.position(0).limit(analysisWidth * analysisHeight * 4);
        FloatBuffer output = analysisFlow[analysisFlowIndex];
        analysisFlowIndex = (analysisFlowIndex + 1) & 1;
        output.clear();
        for (int index = 0; index < analysisWidth * analysisHeight; index++) {
            output.put(analysisRgba.get(index * 4 + 2) & 0xff);
            output.put(analysisRgba.get(index * 4 + 1) & 0xff);
            output.put(analysisRgba.get(index * 4) & 0xff);
            output.put(analysisRgba.get(index * 4 + 3) & 0xff);
        }
        output.flip();
        return output.asReadOnlyBuffer();
    }

    void renderOutput(SuperSteadyFrameTransform transform) {
        Objects.requireNonNull(transform, "transform");
        if (transform.outputSize().width != outputWidth
                || transform.outputSize().height != outputHeight)
            throw new IllegalArgumentException("Super Steady output transform dimensions changed");
        SuperSteadyFrameTransform.Crop crop = transform.crop();
        ensureCurrent();
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        GLES30.glViewport(0, 0, outputWidth, outputHeight);
        double cos = Math.cos(-transform.horizonCorrectionRad() - transform.rollCorrectionRad());
        double sin = Math.sin(-transform.horizonCorrectionRad() - transform.rollCorrectionRad());
        draw(
                (float) cos, (float) sin,
                crop.left, crop.top, crop.width, crop.height,
                (float) transform.centerTranslationX(),
                (float) transform.centerTranslationY(),
                (float) transform.topTranslationX(),
                (float) transform.topTranslationY(),
                (float) transform.bottomTranslationX(),
                (float) transform.bottomTranslationY());
        EGLExt.eglPresentationTimeANDROID(
                display, outputEglSurface, transform.outputTimestampNs());
        if (!EGL14.eglSwapBuffers(display, outputEglSurface))
            throw new IllegalStateException("Super Steady encoder eglSwapBuffers failed");
    }

    private void draw(
            float cosine, float sine,
            float cropLeft, float cropTop, float cropWidth, float cropHeight,
            float centerX, float centerY,
            float topX, float topY,
            float bottomX, float bottomY) {
        GLES30.glUseProgram(program);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, sourceTexture);
        GLES30.glUniformMatrix4fv(transformUniform, 1, false, surfaceTransform, 0);
        GLES30.glUniform4f(cropUniform, cropLeft, cropTop, cropWidth, cropHeight);
        GLES30.glUniform2f(sourceSizeUniform, sourceWidth, sourceHeight);
        GLES30.glUniformMatrix2fv(
                inverseUniform, 1, false,
                new float[]{cosine, sine, -sine, cosine}, 0);
        GLES30.glUniform2f(centerCorrectionUniform, centerX, centerY);
        GLES30.glUniform2f(topCorrectionUniform, topX, topY);
        GLES30.glUniform2f(bottomCorrectionUniform, bottomX, bottomY);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3);
    }

    private void initialize(Surface encoderInput) {
        display = display();
        int[] attributes = {
                EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_NONE
        };
        android.opengl.EGLConfig[] configs = new android.opengl.EGLConfig[1];
        int[] count = new int[1];
        if (!EGL14.eglChooseConfig(display, attributes, 0, configs, 0, 1, count, 0)
                || count[0] == 0) {
            throw new IllegalStateException("Super Steady has no 8-bit EGL configuration");
        }
        context = EGL14.eglCreateContext(
                display, configs[0], EGL14.EGL_NO_CONTEXT,
                new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE}, 0);
        if (context == null || context == EGL14.EGL_NO_CONTEXT)
            throw new IllegalStateException("Super Steady eglCreateContext failed");
        outputEglSurface = EGL14.eglCreateWindowSurface(
                display, configs[0], encoderInput, new int[]{EGL14.EGL_NONE}, 0);
        if (outputEglSurface == null || outputEglSurface == EGL14.EGL_NO_SURFACE)
            throw new IllegalStateException("Super Steady eglCreateWindowSurface failed");
        ensureCurrent();
        program = buildProgram(VERTEX_SHADER, FRAGMENT_SHADER);
        GLES30.glUseProgram(program);
        GLES30.glUniform1i(GLES30.glGetUniformLocation(program, "uTexture"), 0);
        transformUniform = GLES30.glGetUniformLocation(program, "uTransform");
        cropUniform = GLES30.glGetUniformLocation(program, "uCrop");
        sourceSizeUniform = GLES30.glGetUniformLocation(program, "uSourceSize");
        inverseUniform = GLES30.glGetUniformLocation(program, "uInverse");
        centerCorrectionUniform = GLES30.glGetUniformLocation(program, "uCenterCorrection");
        topCorrectionUniform = GLES30.glGetUniformLocation(program, "uTopCorrection");
        bottomCorrectionUniform = GLES30.glGetUniformLocation(program, "uBottomCorrection");

        int[] textures = new int[1];
        GLES30.glGenTextures(1, textures, 0);
        sourceTexture = textures[0];
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, sourceTexture);
        GLES30.glTexParameteri(
                GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(
                GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(
                GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
        GLES30.glTexParameteri(
                GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
        decoderTexture = new SurfaceTexture(sourceTexture);
        decoderTexture.setDefaultBufferSize(sourceWidth, sourceHeight);
        decoderTexture.setOnFrameAvailableListener(
                ignored -> {
                    CountDownLatch latch;
                    synchronized (SuperSteadySurfaceGraph.this) {
                        latch = pendingFrame;
                    }
                    if (latch != null) latch.countDown();
                },
                new Handler(Looper.getMainLooper()));
        decoderSurface = new Surface(decoderTexture);

        GLES30.glGenTextures(1, textures, 0);
        analysisTexture = textures[0];
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, analysisTexture);
        GLES30.glTexParameteri(
                GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(
                GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8,
                analysisWidth, analysisHeight, 0,
                GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null);
        int[] framebuffers = new int[1];
        GLES30.glGenFramebuffers(1, framebuffers, 0);
        analysisFramebuffer = framebuffers[0];
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, analysisFramebuffer);
        GLES30.glFramebufferTexture2D(
                GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0,
                GLES30.GL_TEXTURE_2D, analysisTexture, 0);
        if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER)
                != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("Super Steady analysis framebuffer is incomplete");
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        analysisRgba = ByteBuffer.allocateDirect(analysisWidth * analysisHeight * 4)
                .order(ByteOrder.nativeOrder());
        for (int index = 0; index < analysisFlow.length; index++) {
            analysisFlow[index] = ByteBuffer
                    .allocateDirect(analysisWidth * analysisHeight * 4 * Float.BYTES)
                    .order(ByteOrder.nativeOrder()).asFloatBuffer();
        }
    }

    private void ensureCurrent() {
        if (closed || display == EGL14.EGL_NO_DISPLAY
                || context == EGL14.EGL_NO_CONTEXT || outputEglSurface == EGL14.EGL_NO_SURFACE)
            throw new IllegalStateException("Super Steady EGL graph is closed");
        if (!EGL14.eglMakeCurrent(display, outputEglSurface, outputEglSurface, context))
            throw new IllegalStateException("Super Steady eglMakeCurrent failed");
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        if (decoderSurface != null) {
            decoderSurface.release();
            decoderSurface = null;
        }
        if (decoderTexture != null) {
            decoderTexture.release();
            decoderTexture = null;
        }
        if (display != EGL14.EGL_NO_DISPLAY && context != EGL14.EGL_NO_CONTEXT
                && outputEglSurface != EGL14.EGL_NO_SURFACE) {
            try {
                EGL14.eglMakeCurrent(display, outputEglSurface, outputEglSurface, context);
            } catch (RuntimeException ignored) {
            }
        }
        if (analysisFramebuffer != 0) GLES30.glDeleteFramebuffers(1, new int[]{analysisFramebuffer}, 0);
        if (analysisTexture != 0) GLES30.glDeleteTextures(1, new int[]{analysisTexture}, 0);
        if (sourceTexture != 0) GLES30.glDeleteTextures(1, new int[]{sourceTexture}, 0);
        if (program != 0) GLES30.glDeleteProgram(program);
        if (display != EGL14.EGL_NO_DISPLAY) {
            try {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE,
                        EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            } catch (RuntimeException ignored) {
            }
            if (outputEglSurface != EGL14.EGL_NO_SURFACE)
                EGL14.eglDestroySurface(display, outputEglSurface);
            if (context != EGL14.EGL_NO_CONTEXT)
                EGL14.eglDestroyContext(display, context);
        }
        analysisFramebuffer = 0;
        analysisTexture = 0;
        sourceTexture = 0;
        program = 0;
        outputEglSurface = EGL14.EGL_NO_SURFACE;
        context = EGL14.EGL_NO_CONTEXT;
        display = EGL14.EGL_NO_DISPLAY;
    }

    private static synchronized android.opengl.EGLDisplay display() {
        if (sharedDisplay == EGL14.EGL_NO_DISPLAY) {
            android.opengl.EGLDisplay candidate =
                    EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            if (candidate == null || candidate == EGL14.EGL_NO_DISPLAY)
                throw new IllegalStateException("Super Steady has no EGL display");
            int[] version = new int[2];
            if (!EGL14.eglInitialize(candidate, version, 0, version, 1))
                throw new IllegalStateException("Super Steady eglInitialize failed");
            sharedDisplay = candidate;
        }
        return sharedDisplay;
    }

    private static int buildProgram(String vertex, String fragment) {
        int vertexShader = compile(GLES30.GL_VERTEX_SHADER, vertex);
        int fragmentShader = compile(GLES30.GL_FRAGMENT_SHADER, fragment);
        int result = GLES30.glCreateProgram();
        GLES30.glAttachShader(result, vertexShader);
        GLES30.glAttachShader(result, fragmentShader);
        GLES30.glLinkProgram(result);
        int[] linked = new int[1];
        GLES30.glGetProgramiv(result, GLES30.GL_LINK_STATUS, linked, 0);
        GLES30.glDeleteShader(vertexShader);
        GLES30.glDeleteShader(fragmentShader);
        if (linked[0] == 0) {
            String log = GLES30.glGetProgramInfoLog(result);
            GLES30.glDeleteProgram(result);
            throw new IllegalStateException("Super Steady EGL program link failed: " + log);
        }
        return result;
    }

    private static int compile(int type, String source) {
        int shader = GLES30.glCreateShader(type);
        GLES30.glShaderSource(shader, source);
        GLES30.glCompileShader(shader);
        int[] compiled = new int[1];
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, compiled, 0);
        if (compiled[0] == 0) {
            String log = GLES30.glGetShaderInfoLog(shader);
            GLES30.glDeleteShader(shader);
            throw new IllegalStateException("Super Steady EGL shader failed: " + log);
        }
        return shader;
    }
}
