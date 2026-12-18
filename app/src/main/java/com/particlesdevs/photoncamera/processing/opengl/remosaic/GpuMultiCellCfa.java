package com.particlesdevs.photoncamera.processing.opengl.remosaic;

import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES30;

import com.particlesdevs.photoncamera.processing.MultiCellCfa;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;

/**
 * OpenGL ES 3 port of {@link MultiCellCfa#binCells} and {@link MultiCellCfa#remosaic} with the
 * same math. Owns a private EGL context on the calling thread (restoring any previously current
 * one on close); not thread safe. Remosaic runs three passes per tile: per-colour horizontal
 * p-tap sums of the white-balanced samples (alpha = the sample itself) into RGBA32F, vertical
 * p-row sums of those (one texel = one p x p window), then the edge-directed pass that reads
 * one texel per window. Outputs pack two 16-bit pixels per
 * RGBA8 texel so readback is always GL_RGBA/GL_UNSIGNED_BYTE. Tiles are pipelined: inputs and
 * outputs are double buffered and read back asynchronously through two pixel-pack buffers, so
 * the GPU renders tile k while the CPU uploads tile k+1 and copies tile k-1 out.
 */
public final class GpuMultiCellCfa implements AutoCloseable {
    static final int CORE_W = 4096, CORE_H = 1024;
    private static final int MAX_GAINS = 64;

    private static final String VERTEX = "#version 300 es\n"
            + "void main() {\n"
            + "  vec2 p = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2));\n"
            + "  gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);\n"
            + "}\n";

    private static final String COMMON = "#version 300 es\n"
            + "precision highp float;\nprecision highp int;\n"
            + "precision highp usampler2D;\nprecision highp sampler2D;\n"
            + "out vec4 oColor;\n"
            + "int color(ivec2 g, int cell) {\n"
            + "  int bx = (g.x / cell) & 1, by = (g.y / cell) & 1;\n"
            + "  return bx == by ? (bx == 0 ? 0 : 2) : 1;\n"
            + "}\n"
            + "vec4 pack2(int a, int b) {\n"
            + "  return vec4(float(a & 255), float(a >> 8), float(b & 255), float(b >> 8)) / 255.0;\n"
            + "}\n";

    private static final String BIN = COMMON
            + "uniform usampler2D uIn;\n"
            + "uniform ivec2 uInOrg;\nuniform ivec2 uOutOrg;\nuniform int uOutW;\n"
            + "uniform int uCell;\nuniform float uBlack;\nuniform int uWhite;\n"
            + "uniform float uGain[" + MAX_GAINS + "];\n"
            + "float f(ivec2 g) {\n"
            + "  int p = 2 * uCell;\n"
            + "  return (float(texelFetch(uIn, g - uInOrg, 0).r) - uBlack) * uGain[(g.y % p) * p + g.x % p];\n"
            + "}\n"
            + "int bin(ivec2 o) {\n"
            + "  if (o.x >= uOutW) return 0;\n"
            + "  ivec2 i = 2 * o;\n"
            + "  float s = f(i) + f(i + ivec2(1, 0)) + f(i + ivec2(0, 1)) + f(i + ivec2(1, 1));\n"
            + "  return clamp(int(floor(uBlack + s * 0.25 + 0.5)), 0, uWhite);\n"
            + "}\n"
            + "void main() {\n"
            + "  ivec2 o = uOutOrg + ivec2(2 * int(gl_FragCoord.x), int(gl_FragCoord.y));\n"
            + "  oColor = pack2(bin(o), bin(o + ivec2(1, 0)));\n"
            + "}\n";

    private static final String HSUM = COMMON
            + "uniform usampler2D uIn;\n"
            + "uniform ivec2 uInOrg;\nuniform ivec2 uHOrg;\nuniform ivec2 uSize;\n"
            + "uniform int uCell;\nuniform float uBlack;\nuniform vec3 uInv;\n"
            + "uniform float uGain[" + MAX_GAINS + "];\n"
            + "void main() {\n"
            + "  ivec2 o = ivec2(gl_FragCoord.xy) + uHOrg;\n"
            + "  int p = 2 * uCell;\n"
            + "  vec4 r = vec4(0.0);\n"
            + "  if (o.y >= 0 && o.y < uSize.y) {\n"
            + "    for (int i = 0; i < p; i++) {\n"
            + "      ivec2 g = ivec2(o.x + i, o.y);\n"
            + "      if (g.x < 0 || g.x >= uSize.x) continue;\n"
            + "      int c = color(g, uCell);\n"
            + "      float n = (float(texelFetch(uIn, g - uInOrg, 0).r) - uBlack)\n"
            + "          * uGain[(g.y % p) * p + g.x % p] * uInv[c];\n"
            + "      r[c] += n;\n"
            + "      if (i == 0) r.a = n;\n"
            + "    }\n"
            + "  }\n"
            + "  oColor = r;\n"
            + "}\n";

    /** Vertical p-row sums of the horizontal sums: rgb = per-colour p x p window sums, a = luminance. */
    private static final String VSUM = COMMON
            + "uniform sampler2D uH;\n"
            + "uniform ivec2 uTexSize;\nuniform int uCell;\n"
            + "void main() {\n"
            + "  ivec2 o = ivec2(gl_FragCoord.xy);\n"
            + "  int p = 2 * uCell;\n"
            + "  vec3 s = vec3(0.0);\n"
            + "  for (int i = 0; i < p; i++) {\n"
            + "    int y = o.y + i;\n"
            + "    if (y < uTexSize.y) s += texelFetch(uH, ivec2(o.x, y), 0).rgb;\n"
            + "  }\n"
            + "  oColor = vec4(s, texelFetch(uH, o, 0).a);\n"
            + "}\n";

    private static final String FINAL = COMMON
            + "uniform sampler2D uH;\n"
            + "uniform ivec2 uHOrg;\nuniform ivec2 uOutOrg;\nuniform ivec2 uSize;\n"
            + "uniform int uCell;\nuniform float uBlack;\nuniform int uWhite;\nuniform vec3 uMean;\n"
            + "int cnt(int end, int bit) {\n"
            + "  int p = 2 * uCell;\n"
            + "  int z = (end / p) * uCell + min(end % p, uCell);\n"
            + "  return bit == 0 ? z : end - z;\n"
            + "}\n"
            + "int cnt2(int a, int b, int bit) { return cnt(b, bit) - cnt(a, bit); }\n"
            + "float colorCount(int x0, int x1, int y0, int y1, int c) {\n"
            + "  if (c == 0) return float(cnt2(x0, x1, 0) * cnt2(y0, y1, 0));\n"
            + "  if (c == 2) return float(cnt2(x0, x1, 1) * cnt2(y0, y1, 1));\n"
            + "  return float(cnt2(x0, x1, 1) * cnt2(y0, y1, 0) + cnt2(x0, x1, 0) * cnt2(y0, y1, 1));\n"
            + "}\n"
            + "float lumAt(ivec2 g) {\n"
            + "  g = clamp(g, ivec2(0), uSize - 1);\n"
            + "  return texelFetch(uH, g - uHOrg, 0).a;\n"
            + "}\n"
            + "float ratio(int wx, int wy, int c, int t) {\n"
            + "  int p = 2 * uCell;\n"
            + "  int x0 = max(0, wx), y0 = max(0, wy);\n"
            + "  int x1 = min(uSize.x, wx + p), y1 = min(uSize.y, wy + p);\n"
            + "  if (x1 - x0 < uCell || y1 - y0 < uCell) return 1.0;\n"
            + "  float nt = colorCount(x0, x1, y0, y1, t);\n"
            + "  float na = colorCount(x0, x1, y0, y1, c);\n"
            + "  if (nt == 0.0 || na == 0.0) return 1.0;\n"
            + "  vec3 s = texelFetch(uH, ivec2(wx, wy) - uHOrg, 0).rgb;\n"
            + "  float sa = s[c], st = s[t];\n"
            + "  if (sa <= 1e-6 * na) return 1.0;\n"
            + "  return max(0.0, (st / nt) / (sa / na));\n"
            + "}\n"
            + "int site(ivec2 g) {\n"
            + "  if (g.x >= uSize.x) return 0;\n"
            + "  int c = color(g, uCell), t = color(g, 1);\n"
            + "  float lum = lumAt(g);\n"
            + "  float v;\n"
            + "  if (c == t) {\n"
            + "    v = uBlack + lum * uMean[c];\n"
            + "  } else {\n"
            + "    float gh = abs(lumAt(g + ivec2(-1, 0)) - lumAt(g + ivec2(1, 0)))\n"
            + "        + abs(lumAt(g + ivec2(-2, 0)) - lumAt(g + ivec2(2, 0)));\n"
            + "    float gv = abs(lumAt(g + ivec2(0, -1)) - lumAt(g + ivec2(0, 1)))\n"
            + "        + abs(lumAt(g + ivec2(0, -2)) - lumAt(g + ivec2(0, 2)));\n"
            + "    float wh = 1.0 / (gh + 1e-3), wv = 1.0 / (gv + 1e-3);\n"
            + "    int h = uCell;\n"
            + "    float rh = 0.5 * (ratio(g.x - uCell - h, g.y - h, c, t) + ratio(g.x + uCell - h, g.y - h, c, t));\n"
            + "    float rv = 0.5 * (ratio(g.x - h, g.y - uCell - h, c, t) + ratio(g.x - h, g.y + uCell - h, c, t));\n"
            + "    float r = (wh * rh + wv * rv) / (wh + wv);\n"
            + "    v = uBlack + lum * r * uMean[t];\n"
            + "  }\n"
            + "  return clamp(int(floor(v + 0.5)), 0, uWhite);\n"
            + "}\n"
            + "void main() {\n"
            + "  ivec2 g = uOutOrg + ivec2(2 * int(gl_FragCoord.x), int(gl_FragCoord.y));\n"
            + "  oColor = pack2(site(g), site(g + ivec2(1, 0)));\n"
            + "}\n";

    private final EGLDisplay prevDisplay;
    private final EGLContext prevContext;
    private final EGLSurface prevDraw, prevRead;
    private EGLDisplay display = EGL14.EGL_NO_DISPLAY;
    private EGLContext context = EGL14.EGL_NO_CONTEXT;
    private EGLSurface surface = EGL14.EGL_NO_SURFACE;
    private final int maxTexture;
    private final int[] vao = new int[1];
    private int binProg, hProg, vProg, finalProg;
    /** Upload / wait-for-GPU+readback / copy-out times of the last call, for the logs. */
    private long uploadNs, waitNs, copyNs;

    public String lastTimings() {
        return String.format(java.util.Locale.US, "upload=%d wait=%d copy=%d ms",
                uploadNs / 1_000_000, waitNs / 1_000_000, copyNs / 1_000_000);
    }

    public GpuMultiCellCfa() {
        prevDisplay = EGL14.eglGetCurrentDisplay();
        prevContext = EGL14.eglGetCurrentContext();
        prevDraw = EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW);
        prevRead = EGL14.eglGetCurrentSurface(EGL14.EGL_READ);
        try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
            int[] version = new int[2];
            if (display == EGL14.EGL_NO_DISPLAY || !EGL14.eglInitialize(display, version, 0, version, 1)) {
                throw new IllegalStateException("EGL init failed");
            }
            int[] attribs = {
                    EGL14.EGL_RENDERABLE_TYPE, EGLExt.EGL_OPENGL_ES3_BIT_KHR,
                    EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                    EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8,
                    EGL14.EGL_ALPHA_SIZE, 8,
                    EGL14.EGL_NONE
            };
            EGLConfig[] configs = new EGLConfig[1];
            int[] count = new int[1];
            if (!EGL14.eglChooseConfig(display, attribs, 0, configs, 0, 1, count, 0) || count[0] == 0) {
                throw new IllegalStateException("No ES3 EGL config");
            }
            context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT,
                    new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE}, 0);
            if (context == null || context == EGL14.EGL_NO_CONTEXT) throw new IllegalStateException("No ES3 context");
            surface = EGL14.eglCreatePbufferSurface(display, configs[0],
                    new int[]{EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE}, 0);
            if (surface == null || surface == EGL14.EGL_NO_SURFACE) throw new IllegalStateException("No pbuffer");
            if (!EGL14.eglMakeCurrent(display, surface, surface, context)) {
                throw new IllegalStateException("eglMakeCurrent failed");
            }
            String ext = GLES30.glGetString(GLES30.GL_EXTENSIONS);
            if (ext == null || !ext.contains("GL_EXT_color_buffer_float")) {
                throw new UnsupportedOperationException("GL_EXT_color_buffer_float missing");
            }
            int[] v = new int[2];
            GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, v, 0);
            int max = v[0];
            GLES30.glGetIntegerv(GLES30.GL_MAX_VIEWPORT_DIMS, v, 0);
            maxTexture = Math.min(max, Math.min(v[0], v[1]));
            GLES30.glGenVertexArrays(1, vao, 0);
            GLES30.glBindVertexArray(vao[0]);
            check("init");
        } catch (RuntimeException | Error e) {
            close();
            throw e;
        }
    }

    public int maxTextureSize() {
        return maxTexture;
    }

    public void binCells(ShortBuffer in, int width, int height, int stride, MultiCellCfa.Stats stats,
                         int black, int white, ShortBuffer out) {
        int ow = width / 2, oh = height / 2;
        if (out.capacity() < (long) ow * oh) throw new IllegalArgumentException("output too small");
        if (stats.gains.length > MAX_GAINS) throw new UnsupportedOperationException("cell " + stats.cell);
        if (binProg == 0) binProg = program(BIN);
        int tw = TilePlan.coreSize(CORE_W, maxTexture / 2, 0), th = TilePlan.coreSize(CORE_H, maxTexture / 2, 0);
        int[] texIn = {texture(GLES30.GL_R16UI, 2 * tw, 2 * th), texture(GLES30.GL_R16UI, 2 * tw, 2 * th)};
        int[] texOut = {texture(GLES30.GL_RGBA8, (tw + 1) / 2, th), texture(GLES30.GL_RGBA8, (tw + 1) / 2, th)};
        int[] fbo = {framebuffer(texOut[0]), framebuffer(texOut[1])};
        Readback rb = new Readback((tw + 1) / 2 * 4 * th);
        resetTimings();
        try {
            GLES30.glUseProgram(binProg);
            GLES30.glUniform1i(loc(binProg, "uIn"), 0);
            GLES30.glUniform1i(loc(binProg, "uOutW"), ow);
            GLES30.glUniform1i(loc(binProg, "uCell"), stats.cell);
            GLES30.glUniform1f(loc(binProg, "uBlack"), black);
            GLES30.glUniform1i(loc(binProg, "uWhite"), white);
            GLES30.glUniform1fv(loc(binProg, "uGain"), stats.gains.length, stats.gains, 0);
            int k = 0;
            for (int[] t : TilePlan.tiles(ow, oh, tw, th)) {
                int b = k++ & 1;
                int cw = t[2] - t[0], ch = t[3] - t[1];
                upload(texIn[b], in, stride, 2 * t[0], 2 * t[1], 2 * cw, 2 * ch);
                GLES30.glUseProgram(binProg);
                GLES30.glUniform2i(loc(binProg, "uInOrg"), 2 * t[0], 2 * t[1]);
                GLES30.glUniform2i(loc(binProg, "uOutOrg"), t[0], t[1]);
                draw(fbo[b], (cw + 1) / 2, ch);
                rb.read(b, (cw + 1) / 2, ch, out, ow, t[0], t[1], cw);
            }
            rb.drain();
            check("binCells");
        } finally {
            rb.close();
            release(new int[]{texIn[0], texIn[1], texOut[0], texOut[1]}, fbo[0], fbo[1]);
        }
    }

    public void remosaic(ShortBuffer in, int width, int height, int stride, MultiCellCfa.Stats stats,
                         int black, int white, ShortBuffer out) {
        if (out.capacity() < (long) width * height) throw new IllegalArgumentException("output too small");
        if (stats.gains.length > MAX_GAINS) throw new UnsupportedOperationException("cell " + stats.cell);
        int cell = stats.cell, p = 2 * cell, m = p + 3;
        if (hProg == 0) hProg = program(HSUM);
        if (vProg == 0) vProg = program(VSUM);
        if (finalProg == 0) finalProg = program(FINAL);
        int tw = TilePlan.coreSize(CORE_W, maxTexture, 2 * m + p), th = TilePlan.coreSize(CORE_H, maxTexture, 2 * m);
        int[] texIn = {texture(GLES30.GL_R16UI, tw + 2 * m + p, th + 2 * m),
                texture(GLES30.GL_R16UI, tw + 2 * m + p, th + 2 * m)};
        int texH = texture(GLES30.GL_RGBA32F, tw + 2 * m, th + 2 * m);
        int texV = texture(GLES30.GL_RGBA32F, tw + 2 * m, th + 2 * m);
        int[] texOut = {texture(GLES30.GL_RGBA8, (tw + 1) / 2, th), texture(GLES30.GL_RGBA8, (tw + 1) / 2, th)};
        int fboH = 0, fboV = 0;
        int[] fboOut = new int[2];
        Readback rb = new Readback((tw + 1) / 2 * 4 * th);
        resetTimings();
        float[] mean = stats.colorMean;
        try {
            fboH = framebuffer(texH);
            fboV = framebuffer(texV);
            fboOut[0] = framebuffer(texOut[0]);
            fboOut[1] = framebuffer(texOut[1]);
            GLES30.glUseProgram(hProg);
            GLES30.glUniform1i(loc(hProg, "uIn"), 0);
            GLES30.glUniform2i(loc(hProg, "uSize"), width, height);
            GLES30.glUniform1i(loc(hProg, "uCell"), cell);
            GLES30.glUniform1f(loc(hProg, "uBlack"), black);
            GLES30.glUniform3f(loc(hProg, "uInv"), 1f / Math.max(1e-3f, mean[0]),
                    1f / Math.max(1e-3f, mean[1]), 1f / Math.max(1e-3f, mean[2]));
            GLES30.glUniform1fv(loc(hProg, "uGain"), stats.gains.length, stats.gains, 0);
            GLES30.glUseProgram(vProg);
            GLES30.glUniform1i(loc(vProg, "uH"), 0);
            GLES30.glUniform1i(loc(vProg, "uCell"), cell);
            GLES30.glUseProgram(finalProg);
            GLES30.glUniform1i(loc(finalProg, "uH"), 0);
            GLES30.glUniform2i(loc(finalProg, "uSize"), width, height);
            GLES30.glUniform1i(loc(finalProg, "uCell"), cell);
            GLES30.glUniform1f(loc(finalProg, "uBlack"), black);
            GLES30.glUniform1i(loc(finalProg, "uWhite"), white);
            GLES30.glUniform3f(loc(finalProg, "uMean"), mean[0], mean[1], mean[2]);
            int k = 0;
            for (int[] t : TilePlan.tiles(width, height, tw, th)) {
                int b = k++ & 1;
                int hx0 = t[0] - m, hy0 = t[1] - m, hx1 = t[2] + m, hy1 = t[3] + m;
                int ix0 = Math.max(0, hx0), iy0 = Math.max(0, hy0);
                int ix1 = Math.min(width, hx1 + p), iy1 = Math.min(height, hy1);
                upload(texIn[b], in, stride, ix0, iy0, ix1 - ix0, iy1 - iy0);
                GLES30.glUseProgram(hProg);
                GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texIn[b]);
                GLES30.glUniform2i(loc(hProg, "uInOrg"), ix0, iy0);
                GLES30.glUniform2i(loc(hProg, "uHOrg"), hx0, hy0);
                draw(fboH, hx1 - hx0, hy1 - hy0);
                GLES30.glUseProgram(vProg);
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texH);
                GLES30.glUniform2i(loc(vProg, "uTexSize"), hx1 - hx0, hy1 - hy0);
                draw(fboV, hx1 - hx0, hy1 - hy0);
                GLES30.glUseProgram(finalProg);
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texV);
                GLES30.glUniform2i(loc(finalProg, "uHOrg"), hx0, hy0);
                GLES30.glUniform2i(loc(finalProg, "uOutOrg"), t[0], t[1]);
                int cw = t[2] - t[0], ch = t[3] - t[1];
                draw(fboOut[b], (cw + 1) / 2, ch);
                rb.read(b, (cw + 1) / 2, ch, out, width, t[0], t[1], cw);
            }
            rb.drain();
            check("remosaic");
        } finally {
            rb.close();
            release(new int[]{texIn[0], texIn[1], texH, texV, texOut[0], texOut[1]}, fboH, fboV, fboOut[0], fboOut[1]);
        }
    }

    private void resetTimings() {
        uploadNs = waitNs = copyNs = 0;
    }

    private void upload(int tex, ShortBuffer in, int stride, int x, int y, int w, int h) {
        long t0 = System.nanoTime();
        ShortBuffer src = in.duplicate();
        src.clear();
        src.position(y * stride + x);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, tex);
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 2);
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ROW_LENGTH, stride);
        GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, w, h,
                GLES30.GL_RED_INTEGER, GLES30.GL_UNSIGNED_SHORT, src);
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ROW_LENGTH, 0);
        uploadNs += System.nanoTime() - t0;
    }

    private void draw(int fbo, int w, int h) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo);
        GLES30.glViewport(0, 0, w, h);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3);
    }

    /**
     * Two pixel-pack buffers: read(k) starts an asynchronous glReadPixels of the current framebuffer
     * into buffer k and then copies the previous tile out of the other buffer, so the CPU only waits
     * for a tile the GPU finished one step earlier.
     */
    private final class Readback {
        private final int[] pbo = new int[2];
        private int[] pending;
        private ShortBuffer previousTarget;

        Readback(int bytes) {
            GLES30.glGenBuffers(2, pbo, 0);
            for (int b : pbo) {
                GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, b);
                GLES30.glBufferData(GLES30.GL_PIXEL_PACK_BUFFER, bytes, null, GLES30.GL_STREAM_READ);
            }
            GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0);
        }

        void read(int b, int texels, int rows, ShortBuffer out, int outStride, int x0, int y0, int cols) {
            GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, pbo[b]);
            GLES30.glPixelStorei(GLES30.GL_PACK_ALIGNMENT, 4);
            GLES30.glReadPixels(0, 0, texels, rows, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, 0);
            GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0);
            int[] previous = pending;
            ShortBuffer previousOut = previousTarget;
            pending = new int[]{b, texels, rows, outStride, x0, y0, cols};
            previousTarget = out;
            if (previous != null) copy(previous, previousOut);
        }

        void drain() {
            if (pending != null) copy(pending, previousTarget);
            pending = null;
        }

        private void copy(int[] j, ShortBuffer out) {
            int b = j[0], texels = j[1], rows = j[2], outStride = j[3], x0 = j[4], y0 = j[5], cols = j[6];
            long t0 = System.nanoTime();
            GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, pbo[b]);
            ByteBuffer mapped = (ByteBuffer) GLES30.glMapBufferRange(GLES30.GL_PIXEL_PACK_BUFFER, 0,
                    texels * 4 * rows, GLES30.GL_MAP_READ_BIT);
            long t1 = System.nanoTime();
            waitNs += t1 - t0;
            if (mapped == null) {
                GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0);
                throw new IllegalStateException("readback map failed: glError 0x"
                        + Integer.toHexString(GLES30.glGetError()));
            }
            ShortBuffer s = mapped.order(ByteOrder.nativeOrder()).asShortBuffer();
            ShortBuffer o = out.duplicate();
            o.clear();
            for (int r = 0; r < rows; r++) {
                s.limit(r * texels * 2 + cols).position(r * texels * 2);
                o.position((y0 + r) * outStride + x0);
                o.put(s);
            }
            GLES30.glUnmapBuffer(GLES30.GL_PIXEL_PACK_BUFFER);
            GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0);
            copyNs += System.nanoTime() - t1;
        }

        void close() {
            GLES30.glDeleteBuffers(2, pbo, 0);
        }
    }

    private static int loc(int prog, String name) {
        return GLES30.glGetUniformLocation(prog, name);
    }

    private static int texture(int internal, int w, int h) {
        int[] t = new int[1];
        GLES30.glGenTextures(1, t, 0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, t[0]);
        GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, internal, w, h);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
        int err = GLES30.glGetError();
        if (err != GLES30.GL_NO_ERROR) {
            GLES30.glDeleteTextures(1, t, 0);
            throw new IllegalStateException("texture " + w + "x" + h + " fmt 0x" + Integer.toHexString(internal)
                    + ": glError 0x" + Integer.toHexString(err));
        }
        return t[0];
    }

    private static int framebuffer(int tex) {
        int[] f = new int[1];
        GLES30.glGenFramebuffers(1, f, 0);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, f[0]);
        GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0,
                GLES30.GL_TEXTURE_2D, tex, 0);
        int status = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER);
        if (status != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            GLES30.glDeleteFramebuffers(1, f, 0);
            throw new IllegalStateException("framebuffer incomplete 0x" + Integer.toHexString(status));
        }
        return f[0];
    }

    private static void release(int[] textures, int... fbos) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        GLES30.glDeleteFramebuffers(fbos.length, fbos, 0);
        GLES30.glDeleteTextures(textures.length, textures, 0);
    }

    private static int shader(int type, String src) {
        int s = GLES30.glCreateShader(type);
        GLES30.glShaderSource(s, src);
        GLES30.glCompileShader(s);
        int[] ok = new int[1];
        GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) {
            String log = GLES30.glGetShaderInfoLog(s);
            GLES30.glDeleteShader(s);
            throw new IllegalStateException("shader compile: " + log);
        }
        return s;
    }

    private static int program(String fragment) {
        int vs = shader(GLES30.GL_VERTEX_SHADER, VERTEX);
        int fs;
        try {
            fs = shader(GLES30.GL_FRAGMENT_SHADER, fragment);
        } catch (RuntimeException e) {
            GLES30.glDeleteShader(vs);
            throw e;
        }
        int prog = GLES30.glCreateProgram();
        GLES30.glAttachShader(prog, vs);
        GLES30.glAttachShader(prog, fs);
        GLES30.glLinkProgram(prog);
        GLES30.glDeleteShader(vs);
        GLES30.glDeleteShader(fs);
        int[] ok = new int[1];
        GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) {
            String log = GLES30.glGetProgramInfoLog(prog);
            GLES30.glDeleteProgram(prog);
            throw new IllegalStateException("program link: " + log);
        }
        return prog;
    }

    private static void check(String op) {
        int err = GLES30.glGetError();
        if (err != GLES30.GL_NO_ERROR) {
            throw new IllegalStateException(op + ": glError 0x" + Integer.toHexString(err));
        }
    }

    @Override
    public void close() {
        if (display == EGL14.EGL_NO_DISPLAY) return;
        if (context != EGL14.EGL_NO_CONTEXT && EGL14.eglGetCurrentContext().equals(context)) {
            for (int prog : new int[]{binProg, hProg, vProg, finalProg}) if (prog != 0) GLES30.glDeleteProgram(prog);
            if (vao[0] != 0) GLES30.glDeleteVertexArrays(1, vao, 0);
        }
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
        if (surface != EGL14.EGL_NO_SURFACE && surface != null) EGL14.eglDestroySurface(display, surface);
        if (context != EGL14.EGL_NO_CONTEXT && context != null) EGL14.eglDestroyContext(display, context);
        if (prevContext != null && prevContext != EGL14.EGL_NO_CONTEXT && prevDisplay != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(prevDisplay, prevDraw, prevRead, prevContext);
        }
        display = EGL14.EGL_NO_DISPLAY;
        context = EGL14.EGL_NO_CONTEXT;
        surface = EGL14.EGL_NO_SURFACE;
    }
}
