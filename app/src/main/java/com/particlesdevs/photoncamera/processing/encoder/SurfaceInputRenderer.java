package com.particlesdevs.photoncamera.processing.encoder;

import android.opengl.EGL14;
import android.opengl.EGLExt;
import android.opengl.GLES30;
import android.view.Surface;

import com.particlesdevs.photoncamera.processing.hyperlapse.HyperlapseCropTransform;

import java.nio.ByteBuffer;

/**
 * Minimal EGL renderer that feeds a {@code MediaCodec} input surface from a
 * tightly packed RGBA8888 buffer in a matching 8-bit EGL window surface.
 *
 * <p>Hardware HEVC encoders accept frames through an input surface and
 * perform the YCbCr conversion themselves. This renders a full-size quad so
 * the encoder does that conversion. Rendering is ES3 with a cheap fullscreen
 * triangle and no vertex buffers.
 */
final class SurfaceInputRenderer {

    private static final String VERTEX_SHADER =
            "#version 300 es\n"
                    + "out vec2 vTex;\n"
                    + "void main() {\n"
                    + "  vec2 p = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2));\n"
                    // Sources are top-down (bitmap row 0 is the image top), so
                    // t=0 must sample at the viewport top.
                    + "  vTex = vec2(p.x, 1.0 - p.y);\n"
                    + "  gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);\n"
                    + "}\n";

    private static final String FRAGMENT_SHADER =
            "#version 300 es\n"
                    + "precision highp float;\n"
                    + "in vec2 vTex;\n"
                    + "uniform sampler2D uTex;\n"
                    + "uniform vec2 uImageSize;\n"
                    + "uniform mat2 uInverse;\n"
                    + "uniform vec2 uCorrection;\n"
                    + "uniform float uCropScale;\n"
                    + "out vec4 oColor;\n"
                    + "void main() {\n"
                    + "  vec2 outputCentered = (vTex - 0.5) * uImageSize * uCropScale;\n"
                    + "  vec2 sourceCentered = uInverse * (outputCentered - uCorrection);\n"
                    + "  vec2 sourceUv = sourceCentered / uImageSize + 0.5;\n"
                    + "  oColor = texture(uTex, clamp(sourceUv, 0.0, 1.0));\n"
                    + "}\n";

    /** Shared process-wide display: EGL init/terminate is expensive. */
    private static android.opengl.EGLDisplay sDisplay = EGL14.EGL_NO_DISPLAY;

    private android.opengl.EGLDisplay display = EGL14.EGL_NO_DISPLAY;
    private android.opengl.EGLContext context = EGL14.EGL_NO_CONTEXT;
    private android.opengl.EGLSurface surface = EGL14.EGL_NO_SURFACE;
    private boolean ten;
    private int program = 0;
    private int texture = 0;
    private int textureUniform = -1;
    private int imageSizeUniform = -1;
    private int inverseUniform = -1;
    private int correctionUniform = -1;
    private int cropUniform = -1;

    static synchronized android.opengl.EGLDisplay sharedDisplay() {
        if (sDisplay == EGL14.EGL_NO_DISPLAY) {
            android.opengl.EGLDisplay d = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            if (d == null || d == EGL14.EGL_NO_DISPLAY) {
                throw new IllegalStateException("No EGL display");
            }
            int[] version = new int[2];
            if (!EGL14.eglInitialize(d, version, 0, version, 1)) {
                throw new IllegalStateException("eglInitialize failed");
            }
            sDisplay = d;
        }
        return sDisplay;
    }

    /** Creates an 8-bit window surface over the codec surface. */
    void connect(Surface input) {
        connect(input, false);
    }

    /** {@code ten}: 10:10:10:2 window surface fed by RGBA1010102 pixels. */
    void connect(Surface input, boolean ten) {
        this.ten = ten;
        final int cb = ten ? 10 : 8;
        final int ab = ten ? 2 : 8;
        display = sharedDisplay();
        // 8-bit requests an alpha channel so the window buffers are
        // RGBA_8888; RGBX_8888 (no alpha) is rejected by some encoders'
        // surface-to-YUV converters.
        int[] configAttribs = {
                EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                EGL14.EGL_RED_SIZE, cb,
                EGL14.EGL_GREEN_SIZE, cb,
                EGL14.EGL_BLUE_SIZE, cb,
                EGL14.EGL_ALPHA_SIZE, ab,
                EGL14.EGL_NONE
        };
        android.opengl.EGLConfig[] configs = new android.opengl.EGLConfig[1];
        int[] numConfigs = new int[1];
        if (!EGL14.eglChooseConfig(display, configAttribs, 0, configs, 0, 1,
                numConfigs, 0) || numConfigs[0] == 0) {
            throw new IllegalStateException("No 8-bit EGL config");
        }
        int[] redBits = new int[1];
        EGL14.eglGetConfigAttrib(display, configs[0], EGL14.EGL_RED_SIZE, redBits, 0);
        if (redBits[0] < cb) {
            throw new IllegalStateException("EGL config is not 8-bit (R="
                    + redBits[0] + ")");
        }
        context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
                new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE}, 0);
        if (context == null || context == EGL14.EGL_NO_CONTEXT) {
            throw new IllegalStateException("eglCreateContext failed");
        }
        surface = EGL14.eglCreateWindowSurface(display, configs[0], input,
                new int[]{EGL14.EGL_NONE}, 0);
        if (surface == null || surface == EGL14.EGL_NO_SURFACE) {
            throw new IllegalStateException("eglCreateWindowSurface failed for 8-bit RGB");
        }
        if (!EGL14.eglMakeCurrent(display, surface, surface, context)) {
            throw new IllegalStateException("eglMakeCurrent failed");
        }
        program = buildProgram(VERTEX_SHADER, FRAGMENT_SHADER);
        textureUniform = GLES30.glGetUniformLocation(program, "uTex");
        imageSizeUniform = GLES30.glGetUniformLocation(program, "uImageSize");
        inverseUniform = GLES30.glGetUniformLocation(program, "uInverse");
        correctionUniform = GLES30.glGetUniformLocation(program, "uCorrection");
        cropUniform = GLES30.glGetUniformLocation(program, "uCropScale");
        int[] textures = new int[1];
        GLES30.glGenTextures(1, textures, 0);
        texture = textures[0];
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
    }

    /** Renders one 8-bit frame from a tightly packed RGBA buffer. */
    void renderRgba(ByteBuffer rgba, int width, int height, long presentationTimeNs) {
        renderRgba(rgba, width, height, presentationTimeNs, null);
    }

    /** Renders one frame with a crop-safe inverse affine stabilization map. */
    void renderRgba(ByteBuffer rgba, int width, int height, long presentationTimeNs,
                    HyperlapseCropTransform crop) {
        if (crop != null && (crop.width() != width || crop.height() != height))
            throw new IllegalArgumentException("Hyperlapse crop dimensions do not match the frame");
        rgba.position(0);
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1);
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ROW_LENGTH, 0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture);
        if (ten) {
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGB10_A2,
                    width, height, 0, GLES30.GL_RGBA,
                    GLES30.GL_UNSIGNED_INT_2_10_10_10_REV, rgba);
        } else {
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8,
                    width, height, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, rgba);
        }
        GLES30.glViewport(0, 0, width, height);
        GLES30.glUseProgram(program);
        GLES30.glUniform1i(textureUniform, 0);
        GLES30.glUniform2f(imageSizeUniform, width, height);
        if (crop == null) {
            GLES30.glUniformMatrix2fv(inverseUniform, 1, false,
                    new float[]{1, 0, 0, 1}, 0);
            GLES30.glUniform2f(correctionUniform, 0, 0);
            GLES30.glUniform1f(cropUniform, 1);
        } else {
            float[] rowMajor = crop.inverseMatrix();
            GLES30.glUniformMatrix2fv(inverseUniform, 1, false,
                    new float[]{rowMajor[0], rowMajor[2], rowMajor[1], rowMajor[3]}, 0);
            GLES30.glUniform2f(correctionUniform,
                    crop.translationX(), crop.translationY());
            GLES30.glUniform1f(cropUniform, crop.cropScale());
        }
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3);
        EGLExt.eglPresentationTimeANDROID(display, surface, presentationTimeNs);
        if (!EGL14.eglSwapBuffers(display, surface)) {
            throw new IllegalStateException("eglSwapBuffers failed");
        }
    }

    void release() {
        // Delete GL objects while the context is current, then tear the
        // window surface/context down. The EGLDisplay is process-wide and
        // deliberately not terminated.
        if (display != EGL14.EGL_NO_DISPLAY && surface != EGL14.EGL_NO_SURFACE
                && context != EGL14.EGL_NO_CONTEXT) {
            try {
                EGL14.eglMakeCurrent(display, surface, surface, context);
            } catch (Exception ignored) {
            }
        }
        if (program != 0) {
            try {
                GLES30.glDeleteProgram(program);
            } catch (Exception ignored) {
            }
            program = 0;
        }
        if (texture != 0) {
            try {
                GLES30.glDeleteTextures(1, new int[]{texture}, 0);
            } catch (Exception ignored) {
            }
            texture = 0;
        }
        if (display != EGL14.EGL_NO_DISPLAY) {
            try {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE,
                        EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            } catch (Exception ignored) {
            }
            if (surface != EGL14.EGL_NO_SURFACE) {
                try {
                    EGL14.eglDestroySurface(display, surface);
                } catch (Exception ignored) {
                }
            }
            if (context != EGL14.EGL_NO_CONTEXT) {
                try {
                    EGL14.eglDestroyContext(display, context);
                } catch (Exception ignored) {
                }
            }
        }
        display = EGL14.EGL_NO_DISPLAY;
        context = EGL14.EGL_NO_CONTEXT;
        surface = EGL14.EGL_NO_SURFACE;
    }

    private static int buildProgram(String vertexSrc, String fragmentSrc) {
        int vertex = compile(GLES30.GL_VERTEX_SHADER, vertexSrc);
        int fragment = compile(GLES30.GL_FRAGMENT_SHADER, fragmentSrc);
        int prog = GLES30.glCreateProgram();
        GLES30.glAttachShader(prog, vertex);
        GLES30.glAttachShader(prog, fragment);
        GLES30.glLinkProgram(prog);
        int[] linked = new int[1];
        GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, linked, 0);
        GLES30.glDeleteShader(vertex);
        GLES30.glDeleteShader(fragment);
        if (linked[0] == 0) {
            String log = GLES30.glGetProgramInfoLog(prog);
            GLES30.glDeleteProgram(prog);
            throw new IllegalStateException("surface program link failed: " + log);
        }
        return prog;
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
            throw new IllegalStateException("surface shader failed: " + log);
        }
        return shader;
    }
}
