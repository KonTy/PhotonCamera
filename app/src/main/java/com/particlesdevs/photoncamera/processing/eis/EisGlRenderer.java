package com.particlesdevs.photoncamera.processing.eis;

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

import com.particlesdevs.photoncamera.processing.encoder.RecorderClock;

import java.util.ArrayDeque;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * GPU stage between the camera and the encoder surface. Camera frames land in a
 * SurfaceTexture, are copied into a small ring of RGBA textures, and are warped by the
 * {@link EisPlanner} correction once the planner has looked far enough ahead. Output
 * frames use the capture instant converted to MediaRecorder's monotonic time base.
 *
 * <p>Everything runs on one private thread; all public methods are thread safe. Nothing is
 * created until {@link #start()} and everything is released by {@link #stop()}.
 */
public final class EisGlRenderer {
    private static final String TAG = "EisGl";
    private static final int EGL_RECORDABLE_ANDROID = 0x3142;

    private static final String VERTEX = "#version 300 es\n"
            + "out vec2 vUv;\n"
            + "void main() {\n"
            + "  vec2 p = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2));\n"
            + "  vUv = p;\n"
            + "  gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);\n"
            + "}\n";

    private static final String COPY_FRAGMENT = "#version 300 es\n"
            + "#extension GL_OES_EGL_image_external_essl3 : require\n"
            + "precision highp float;\n"
            + "in vec2 vUv;\n"
            + "uniform samplerExternalOES uTex;\n"
            + "uniform mat4 uStm;\n"
            + "out vec4 oColor;\n"
            + "void main() { oColor = texture(uTex, (uStm * vec4(vUv, 0.0, 1.0)).xy); }\n";

    // Output pixel -> per-row rotation -> source pixel. Row 0 is the image top.
    private static final String WARP_FRAGMENT = "#version 300 es\n"
            + "precision highp float;\n"
            + "uniform sampler2D uTex;\n"
            + "uniform mat3 uRows[17];\n"
            + "uniform vec2 uSize;\n"
            + "uniform vec4 uCam;\n" // fx, fy, cx, cy
            + "uniform float uZoom;\n"
            + "out vec4 oColor;\n"
            + "void main() {\n"
            + "  float u = gl_FragCoord.x;\n"
            + "  float v = uSize.y - gl_FragCoord.y;\n"
            + "  float f = clamp(v / uSize.y, 0.0, 1.0) * 16.0;\n"
            + "  int i = min(int(f), 15);\n"
            + "  mat3 m = uRows[i] * (1.0 - (f - float(i))) + uRows[i + 1] * (f - float(i));\n"
            + "  vec3 d = vec3((u - uCam.z) / (uCam.x * uZoom), (v - uCam.w) / (uCam.y * uZoom), 1.0);\n"
            // Row-major planner data uploaded as GLSL columns: multiply from the left.
            + "  vec3 r = d * m;\n"
            + "  if (r.z <= 1e-4) { oColor = vec4(0.0, 0.0, 0.0, 1.0); return; }\n"
            + "  vec2 s = vec2(uCam.z + uCam.x * r.x / r.z, uCam.w + uCam.y * r.y / r.z);\n"
            + "  oColor = texture(uTex, vec2(s.x / uSize.x, 1.0 - s.y / uSize.y));\n"
            + "}\n";

    // Direct single-pass OES warp used when lookahead == 0 (above 4K, e.g. 8K60):
    // skips the RGBA8 ring buffer and copy pass and uses axis-aligned uTexScale/uTexOffset.
    private static final String DIRECT_WARP_FRAGMENT = "#version 300 es\n"
            + "#extension GL_OES_EGL_image_external_essl3 : require\n"
            + "precision highp float;\n"
            + "uniform samplerExternalOES uTex;\n"
            + "uniform vec2 uTexScale;\n"
            + "uniform vec2 uTexOffset;\n"
            + "uniform mat3 uRows[17];\n"
            + "uniform vec2 uSize;\n"
            + "uniform vec4 uCam;\n" // fx, fy, cx, cy
            + "uniform float uZoom;\n"
            + "out vec4 oColor;\n"
            + "void main() {\n"
            + "  float u = gl_FragCoord.x;\n"
            + "  float v = uSize.y - gl_FragCoord.y;\n"
            + "  float f = clamp(v / uSize.y, 0.0, 1.0) * 16.0;\n"
            + "  int i = min(int(f), 15);\n"
            + "  mat3 m = uRows[i] * (1.0 - (f - float(i))) + uRows[i + 1] * (f - float(i));\n"
            + "  vec3 d = vec3((u - uCam.z) / (uCam.x * uZoom), (v - uCam.w) / (uCam.y * uZoom), 1.0);\n"
            + "  vec3 r = d * m;\n"
            + "  if (r.z <= 1e-4) { oColor = vec4(0.0, 0.0, 0.0, 1.0); return; }\n"
            + "  vec2 s = vec2(uCam.z + uCam.x * r.x / r.z, uCam.w + uCam.y * r.y / r.z);\n"
            + "  vec2 tc = vec2(s.x / uSize.x, 1.0 - s.y / uSize.y) * uTexScale + uTexOffset;\n"
            + "  oColor = texture(uTex, tc);\n"
            + "}\n";

    private static final float[] IDENTITY_ROWS = buildIdentityRows();

    private static float[] buildIdentityRows() {
        float[] rows = new float[EisPlanner.ROW_KNOTS * 9];
        for (int i = 0; i < EisPlanner.ROW_KNOTS; i++) {
            rows[i * 9] = rows[i * 9 + 4] = rows[i * 9 + 8] = 1f;
        }
        return rows;
    }

    private static final class Held {
        final long timestampNs;
        final int slot;

        Held(long timestampNs, int slot) {
            this.timestampNs = timestampNs;
            this.slot = slot;
        }
    }

    private final EisPlanner planner;
    private final WarpModel model;
    private final Surface target;
    // EisCapture requires SENSOR_INFO_TIMESTAMP_SOURCE_REALTIME for gyro matching.
    private final long sensorOffsetNs = RecorderClock.sensorOffsetNs(true);
    private final int slots;
    private final boolean direct;
    private long lastExposureNs, lastSkewNs;
    private final HandlerThread thread = new HandlerThread("eis-gl");
    private Handler handler;

    private EGLDisplay display = EGL14.EGL_NO_DISPLAY;
    private EGLContext context = EGL14.EGL_NO_CONTEXT;
    private EGLSurface eglSurface = EGL14.EGL_NO_SURFACE;
    private SurfaceTexture cameraTexture;
    private Surface inputSurface;
    private int oesTexture;
    private int[] ringTextures;
    private int[] ringFbos;
    private int copyProgram, warpProgram, fbo;
    private int stmUniform, texScaleUniform, texOffsetUniform, rowsUniform, sizeUniform, camUniform, zoomUniform;

    // Lock-free single-producer/single-consumer gyro ring buffer: sensor thread writes primitives
    // with zero per-sample allocations or Handler messages; GL thread drains once per frame.
    private static final int GYRO_RING = 256;
    private static final int GYRO_MASK = GYRO_RING - 1;
    private final long[] gyroT = new long[GYRO_RING];
    private final double[] gyroX = new double[GYRO_RING];
    private final double[] gyroY = new double[GYRO_RING];
    private final double[] gyroZ = new double[GYRO_RING];
    private final java.util.concurrent.atomic.AtomicInteger gyroWrite = new java.util.concurrent.atomic.AtomicInteger();
    private int gyroRead;

    private final ArrayDeque<Held> held = new ArrayDeque<>();
    private final ArrayDeque<Integer> freeSlots = new ArrayDeque<>();
    private final java.util.NavigableMap<Long, EisPlanner.FramePlan> plans = new java.util.TreeMap<>();
    private EisPlanner.FramePlan lastPlan;
    private int reusedPlans;
    private final float[] stm = new float[16];
    private volatile boolean stopped;
    private volatile boolean abortFlush;
    private volatile int framesOut;
    private int framesWarped;
    private double maxRowAngle;

    /** Look-ahead frames that fit a memory budget of RGBA8 frames; 0 selects direct single-pass OES warp above 4K. */
    public static int lookaheadFor(int width, int height, double fps, long budgetBytes) {
        if ((long) width * height > 3840L * 2160L) return 0;
        long perFrame = (long) width * height * 4L;
        int slots = (int) Math.max(4, Math.min(24, budgetBytes / Math.max(1, perFrame)));
        int wanted = (int) Math.round(0.3 * fps);
        return Math.max(2, Math.min(wanted, slots - 3));
    }

    public EisGlRenderer(EisPlanner.Config cfg, Surface encoderSurface) {
        this.planner = new EisPlanner(cfg);
        this.model = cfg.model;
        this.target = encoderSurface;
        this.direct = cfg.lookaheadFrames == 0;
        this.slots = direct ? 0 : cfg.lookaheadFrames + 3;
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
            if (!ready.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("EIS GL init timed out");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
        if (failure[0] != null) {
            stop();
            throw new IllegalStateException("EIS GL init failed", failure[0]);
        }
        return inputSurface;
    }

    public void onGyro(long tNs, double wx, double wy, double wz) {
        if (stopped) return;
        int w = gyroWrite.get();
        int idx = w & GYRO_MASK;
        gyroT[idx] = tNs;
        gyroX[idx] = wx;
        gyroY[idx] = wy;
        gyroZ[idx] = wz;
        gyroWrite.lazySet(w + 1);
    }

    private void drainGyro() {
        int w = gyroWrite.get();
        int count = w - gyroRead;
        if (count <= 0) return;
        if (count > GYRO_RING) gyroRead = w - GYRO_RING;
        while (gyroRead != w) {
            int idx = gyroRead & GYRO_MASK;
            planner.onGyroDevice(gyroT[idx], gyroX[idx], gyroY[idx], gyroZ[idx]);
            gyroRead++;
        }
    }

    public void onAccel(long tNs, double ax, double ay, double az) {
        post(() -> planner.onAccelDevice(tNs, ax, ay, az));
    }

    public void onFrameMeta(long timestampNs, long exposureNs, long skewNs) {
        post(() -> {
            lastExposureNs = exposureNs;
            lastSkewNs = skewNs;
            if (direct) return;
            drainGyro();
            planner.onFrame(new EisPlanner.FrameInfo(timestampNs, exposureNs, skewNs));
            collect(planner.takeReady());
            drain();
        });
    }

    public int framesWritten() {
        return framesOut;
    }

    /** Warps and writes every held frame, then releases all GL resources. Idempotent. */
    public void stop() {
        if (stopped) return;
        stopped = true;
        if (handler == null) {
            thread.quit();
            return;
        }
        CountDownLatch done = new CountDownLatch(1);
        handler.post(() -> {
            try {
                drainGyro();
                collect(planner.flush());
                while (!held.isEmpty() && !abortFlush) emitOldest();
                Log.i(TAG, "final frames=" + framesOut + " warped=" + framesWarped
                        + " reused=" + reusedPlans + " maxCorrectionDeg=" + Math.toDegrees(maxRowAngle));
            } catch (Throwable t) {
                Log.e(TAG, "EIS flush failed", t);
            }
            releaseGl();
            done.countDown();
        });
        try {
            if (!done.await(3, TimeUnit.SECONDS)) {
                abortFlush = true;
                Log.w(TAG, "EIS flush timed out; aborting remaining swaps");
            }
        } catch (InterruptedException e) {
            abortFlush = true;
            Thread.currentThread().interrupt();
        }
        thread.quitSafely();
    }

    private void post(Runnable r) {
        Handler h = handler;
        if (h != null && !stopped) h.post(r);
    }

    private void collect(List<EisPlanner.FramePlan> ready) {
        for (EisPlanner.FramePlan p : ready) plans.put(p.timestampNs, p);
        while (plans.size() > 2 * slots) plans.pollFirstEntry();
    }

    private void onCameraFrame() {
        if (stopped || cameraTexture == null) return;
        try {
            cameraTexture.updateTexImage();
        } catch (RuntimeException e) {
            return;
        }
        cameraTexture.getTransformMatrix(stm);
        if (framesOut == 0 && held.isEmpty()) Log.i(TAG, "camera transform=" + java.util.Arrays.toString(stm));
        sensorTextureTransform(stm);
        long ts = cameraTexture.getTimestamp();
        if (direct) {
            drainGyro();
            EisPlanner.FramePlan plan = planner.planImmediate(ts, lastExposureNs, lastSkewNs);
            drawWarpFrame(ts, plan, true);
            return;
        }
        Integer slot = freeSlots.poll();
        if (slot == null) {
            if (held.isEmpty()) return;
            slot = emitOldest();
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, ringFbos[slot]);
        GLES30.glViewport(0, 0, model.width, model.height);
        GLES30.glUseProgram(copyProgram);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexture);
        GLES30.glUniformMatrix4fv(stmUniform, 1, false, stm, 0);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3);
        held.add(new Held(ts, slot));
        drain();
    }

    // The camera's SurfaceTexture may already contain the display quarter-turn. The
    // warp needs unrotated sensor pixels; MediaRecorder applies orientation separately.
    // Preserve the producer's crop and GL bottom-up -> sensor top-down conversion.
    static void sensorTextureTransform(float[] m) {
        float left = m[12] + Math.min(0f, m[0]) + Math.min(0f, m[4]);
        float bottom = m[13] + Math.max(0f, m[1]) + Math.max(0f, m[5]);
        m[0] = Math.abs(m[0]) + Math.abs(m[4]);
        m[5] = -Math.abs(m[1]) - Math.abs(m[5]);
        m[1] = m[4] = 0f;
        m[12] = left;
        m[13] = bottom;
    }

    private void drain() {
        while (!held.isEmpty()) {
            Held h = held.peek();
            // Plans arrive in timestamp order. A missing result must not block all later frames.
            if (plans.isEmpty() || plans.lastKey() < h.timestampNs) return;
            freeSlots.add(emitOldest());
        }
    }

    private int emitOldest() {
        Held h = held.remove();
        EisPlanner.FramePlan plan = plans.get(h.timestampNs);
        plans.headMap(h.timestampNs, true).clear();
        if (plan != null) lastPlan = plan;
        else if (lastPlan != null && h.timestampNs - lastPlan.timestampNs < 100_000_000L) {
            // Avoid snapping back to the uncorrected optical centre for a single late result.
            plan = lastPlan;
            reusedPlans++;
        }
        drawWarp(h, plan);
        return h.slot;
    }

    private void drawWarp(Held h, EisPlanner.FramePlan plan) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        GLES30.glViewport(0, 0, model.width, model.height);
        GLES30.glUseProgram(warpProgram);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ringTextures[h.slot]);
        drawWarpFrame(h.timestampNs, plan, false);
    }

    private void drawWarpFrame(long timestampNs, EisPlanner.FramePlan plan, boolean directOes) {
        if (directOes) {
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
            GLES30.glViewport(0, 0, model.width, model.height);
            GLES30.glUseProgram(warpProgram);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexture);
            GLES30.glUniform2f(texScaleUniform, stm[0], stm[5]);
            GLES30.glUniform2f(texOffsetUniform, stm[12], stm[13]);
        }
        float[] rows = plan != null ? plan.rowMatrices : IDENTITY_ROWS;
        if (plan != null) framesWarped++;
        GLES30.glUniformMatrix3fv(rowsUniform, EisPlanner.ROW_KNOTS, false, rows, 0);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3);
        EGLExt.eglPresentationTimeANDROID(display, eglSurface, timestampNs - sensorOffsetNs);
        if (!EGL14.eglSwapBuffers(display, eglSurface)) {
            Log.e(TAG, "eglSwapBuffers failed");
        } else {
            int out = framesOut + 1;
            framesOut = out;
            if (out % 60 == 0) {
                if (plan != null) {
                    double[] c = plan.correction.log();
                    maxRowAngle = Math.max(maxRowAngle, Math.sqrt(c[0] * c[0] + c[1] * c[1] + c[2] * c[2]));
                }
                Log.i(TAG, "frames=" + out + " warped=" + framesWarped
                        + " maxCorrectionDeg=" + Math.toDegrees(maxRowAngle));
            }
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
        eglSurface = EGL14.eglCreateWindowSurface(display, configs[0], target,
                new int[]{EGL14.EGL_NONE}, 0);
        if (context == EGL14.EGL_NO_CONTEXT || eglSurface == EGL14.EGL_NO_SURFACE
                || !EGL14.eglMakeCurrent(display, eglSurface, eglSurface, context)) {
            throw new IllegalStateException("EGL context/surface setup failed");
        }
        if (direct) {
            warpProgram = program(VERTEX, DIRECT_WARP_FRAGMENT);
            texScaleUniform = GLES30.glGetUniformLocation(warpProgram, "uTexScale");
            texOffsetUniform = GLES30.glGetUniformLocation(warpProgram, "uTexOffset");
        } else {
            copyProgram = program(VERTEX, COPY_FRAGMENT);
            warpProgram = program(VERTEX, WARP_FRAGMENT);
            stmUniform = GLES30.glGetUniformLocation(copyProgram, "uStm");
        }
        rowsUniform = GLES30.glGetUniformLocation(warpProgram, "uRows");
        sizeUniform = GLES30.glGetUniformLocation(warpProgram, "uSize");
        camUniform = GLES30.glGetUniformLocation(warpProgram, "uCam");
        zoomUniform = GLES30.glGetUniformLocation(warpProgram, "uZoom");
        GLES30.glUseProgram(warpProgram);
        GLES30.glUniform1i(GLES30.glGetUniformLocation(warpProgram, "uTex"), 0);
        GLES30.glUniform2f(sizeUniform, model.width, model.height);
        GLES30.glUniform4f(camUniform, (float) model.fx, (float) model.fy, (float) model.cx, (float) model.cy);
        GLES30.glUniform1f(zoomUniform, (float) model.zoom);
        if (!direct) {
            GLES30.glUseProgram(copyProgram);
            GLES30.glUniform1i(GLES30.glGetUniformLocation(copyProgram, "uTex"), 0);
        }

        int[] tex = new int[1];
        GLES30.glGenTextures(1, tex, 0);
        oesTexture = tex[0];
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexture);
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
        GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);

        if (!direct) {
            ringTextures = new int[slots];
            ringFbos = new int[slots];
            GLES30.glGenTextures(slots, ringTextures, 0);
            GLES30.glGenFramebuffers(slots, ringFbos, 0);
            for (int i = 0; i < slots; i++) {
                GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, ringTextures[i]);
                GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, model.width, model.height, 0,
                        GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null);
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR);
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
                GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, ringFbos[i]);
                GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0,
                        GLES30.GL_TEXTURE_2D, ringTextures[i], 0);
                if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE) {
                    throw new IllegalStateException("EIS ring framebuffer incomplete");
                }
                freeSlots.add(i);
            }
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        }

        cameraTexture = new SurfaceTexture(oesTexture);
        cameraTexture.setDefaultBufferSize(model.width, model.height);
        cameraTexture.setOnFrameAvailableListener(t -> onCameraFrame(), handler);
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
                if (ringFbos != null) GLES30.glDeleteFramebuffers(ringFbos.length, ringFbos, 0);
                if (ringTextures != null) GLES30.glDeleteTextures(ringTextures.length, ringTextures, 0);
                GLES30.glDeleteTextures(1, new int[]{oesTexture}, 0);
                if (copyProgram != 0) GLES30.glDeleteProgram(copyProgram);
                if (warpProgram != 0) GLES30.glDeleteProgram(warpProgram);
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
                if (eglSurface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, eglSurface);
                if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context);
            }
        } catch (RuntimeException e) {
            Log.e(TAG, "EIS GL release failed", e);
        }
        display = EGL14.EGL_NO_DISPLAY;
        held.clear();
        plans.clear();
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
        if (ok[0] == 0) throw new IllegalStateException("EIS link: " + GLES30.glGetProgramInfoLog(p));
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
        if (ok[0] == 0) throw new IllegalStateException("EIS shader: " + GLES30.glGetShaderInfoLog(s));
        return s;
    }
}
