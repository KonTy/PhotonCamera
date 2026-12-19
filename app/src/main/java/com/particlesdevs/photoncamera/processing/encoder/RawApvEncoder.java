package com.particlesdevs.photoncamera.processing.encoder;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLSurface;
import android.opengl.EGLExt;
import android.opengl.GLES30;
import android.os.Build;
import android.view.Surface;

import com.particlesdevs.photoncamera.util.Log;

import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/** Single-writer RAW-derived SDR APV stream, separate from the MediaRecorder YUV route. */
public final class RawApvEncoder implements AutoCloseable {
    public static final int WIDTH = 1280;
    public static final int HEIGHT = 720;
    public static final int FPS = 30;
    public static final boolean CAMERA_QUALIFIED = false;
    private static final String ENCODER = "c2.android.apv.encoder";
    private final Thread owner = Thread.currentThread();
    private final boolean p210Input;
    private MediaCodec codec;
    private MediaMuxer muxer;
    private Surface input;
    private EGLDisplay display = EGL14.EGL_NO_DISPLAY;
    private EGLContext context = EGL14.EGL_NO_CONTEXT;
    private EGLSurface surface = EGL14.EGL_NO_SURFACE;
    private int program;
    private int texture;
    private int framebuffer;
    private int p210Readback;
    private final int[] p210Textures = new int[2];
    private int sourceWidth;
    private int sourceHeight;
    private int sourceCfa;
    private int track = -1;
    private boolean codecStarted;
    private boolean muxerStarted;
    private boolean closed;
    private boolean eos;
    private long firstTimestamp = Long.MIN_VALUE;
    private long lastTimestamp = Long.MIN_VALUE;
    private long submitted;
    private long encoded;
    private long bytes;
    private long lastOutputUs = Long.MIN_VALUE;
    private long lastSubmittedUs = Long.MIN_VALUE;
    private Runnable pendingCompletion;
    private long pendingUploadWallNs;
    private long pendingSubmitWallNs;

    public static void requireAvailable() {
        requireAvailable(false);
    }

    public static void requireAvailable(boolean p210Input) {
        if (Build.VERSION.SDK_INT < 36) {
            throw new IllegalArgumentException("RAW APV requires Android16");
        }
        for (MediaCodecInfo info : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
            if (!ENCODER.equals(info.getName()) || !info.isEncoder()
                    || !info.isSoftwareOnly() || info.isHardwareAccelerated()) continue;
            MediaCodecInfo.CodecCapabilities caps = info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_APV);
            boolean profile = false;
            boolean input = false;
            for (MediaCodecInfo.CodecProfileLevel candidate : caps.profileLevels) {
                if (candidate.profile == MediaCodecInfo.CodecProfileLevel.APVProfile422_10) profile = true;
            }
            for (int color : caps.colorFormats) {
                if (color == (p210Input ? MediaCodecInfo.CodecCapabilities.COLOR_FormatYUVP210
                        : MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)) input = true;
            }
            if (profile && input && caps.getVideoCapabilities() != null
                    && caps.getVideoCapabilities().areSizeAndRateSupported(WIDTH, HEIGHT, FPS)
                    && caps.getVideoCapabilities().getBitrateRange().contains(98_000_000)) return;
        }
        throw new IllegalArgumentException("No admitted software APV42210 encoder for720p30/"
                + (p210Input ? "P210" : "RGB10 surface"));
    }

    public RawApvEncoder(Path directory, int rotation) throws IOException {
        this(directory, rotation, false);
    }

    public RawApvEncoder(Path directory, int rotation, boolean p210Input) throws IOException {
        this.p210Input = p210Input;
        requireAvailable(p210Input);
        if (rotation != 0 && rotation != 90 && rotation != 180 && rotation != 270) {
            throw new IllegalArgumentException("RAW APV requires a right-angle orientation");
        }
        try {
            Path file = Files.createFile(directory.resolve("RAW_APV.mp4"));
            try (FileOutputStream output = new FileOutputStream(file.toFile())) {
                muxer = new MediaMuxer(output.getFD(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            }
            muxer.setOrientationHint(rotation);
            codec = MediaCodec.createByCodecName(ENCODER);
            MediaFormat format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_APV, WIDTH, HEIGHT);
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, p210Input
                    ? MediaCodecInfo.CodecCapabilities.COLOR_FormatYUVP210
                    : MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
            format.setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.APVProfile422_10);
            format.setInteger(MediaFormat.KEY_FRAME_RATE, FPS);
            format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 0);
            format.setInteger(MediaFormat.KEY_BIT_RATE, 98_000_000);
            format.setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709);
            format.setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO);
            format.setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED);
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            if (!p210Input) input = codec.createInputSurface();
            codec.start();
            codecStarted = true;
            if (p210Input) requireP210Format(codec.getInputFormat());
            initialiseEgl();
        } catch (IOException | RuntimeException | LinkageError error) {
            release(error);
            throw error;
        }
    }

    public void frame(RawVideoColorTransform frame, Runnable completion) {
        requireOwner();
        java.util.Objects.requireNonNull(completion, "Encoded frame completion");
        long beganNs = System.nanoTime();
        if (closed || frame.timestampNs <= lastTimestamp) {
            throw new IllegalStateException("RAW APV is closed or received a non-increasing timestamp");
        }
        if (frame.width < WIDTH + 4 || frame.height < HEIGHT + 4) {
            throw new IllegalArgumentException("RAW APV cannot derive720p from a smaller Bayer image");
        }
        if (firstTimestamp == Long.MIN_VALUE) {
            firstTimestamp = frame.timestampNs;
            sourceWidth = frame.width;
            sourceHeight = frame.height;
            sourceCfa = frame.cfa;
            int[] maximum = new int[1];
            GLES30.glGetIntegerv(GLES30.GL_MAX_TEXTURE_SIZE, maximum, 0);
            if (frame.width > maximum[0] || frame.height > maximum[0]) {
                throw new IllegalArgumentException("RAW APV input exceeds the device texture limit");
            }
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_R16UI, sourceWidth,
                    sourceHeight, 0, GLES30.GL_RED_INTEGER, GLES30.GL_UNSIGNED_SHORT, null);
            requireGl("RAW texture allocation");
        } else if (frame.width != sourceWidth || frame.height != sourceHeight || frame.cfa != sourceCfa) {
            throw new IllegalArgumentException("RAW APV geometry/CFA changed within one recording");
        }
        long ptsUs = (frame.timestampNs - firstTimestamp) / 1000;
        if (submitted > 0 && ptsUs <= lastSubmittedUs) {
            throw new IllegalArgumentException("RAW APV timestamps collide after microsecond conversion");
        }
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 2);
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ROW_LENGTH, frame.rowLength);
        try {
            GLES30.glTexSubImage2D(GLES30.GL_TEXTURE_2D, 0, 0, 0, sourceWidth, sourceHeight,
                    GLES30.GL_RED_INTEGER, GLES30.GL_UNSIGNED_SHORT, frame.pixels());
        } finally {
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ROW_LENGTH, 0);
            GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 4);
        }
        requireGl("RAW16 upload");
        long uploadedNs = System.nanoTime();
        GLES30.glUniform2i(uniform("rawSize"), sourceWidth, sourceHeight);
        GLES30.glUniform1i(uniform("cfa"), sourceCfa);
        GLES30.glUniform1f(uniform("white"), frame.white);
        GLES30.glUniform4fv(uniform("black"), 1, frame.black(), 0);
        GLES30.glUniform4fv(uniform("gains"), 1, frame.gains(), 0);
        float[] rowMajor = frame.matrix();
        float[] columnMajor = new float[9];
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 3; column++) {
                columnMajor[column * 3 + row] = rowMajor[row * 3 + column];
            }
        }
        GLES30.glUniformMatrix3fv(uniform("correction"), 1, false, columnMajor, 0);
        GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3);
        requireGl("RAW demosaic/color/OETF draw");
        long previousCompletionWallNs = 0;
        if (p210Input) {
            previousCompletionWallNs = submitP210(ptsUs);
        } else if (!EGLExt.eglPresentationTimeANDROID(display, surface, ptsUs * 1000)
                || !EGL14.eglSwapBuffers(display, surface)) {
            throw new IllegalStateException("RAW APV surface submission failed: " + EGL14.eglGetError());
        }
        lastTimestamp = frame.timestampNs;
        lastSubmittedUs = ptsUs;
        submitted++;
        long submittedNs = System.nanoTime();
        if (p210Input) {
            if (pendingCompletion != null) {
                throw new IllegalStateException("RAW APV retained more than one P210 completion");
            }
            pendingCompletion = completion;
            pendingUploadWallNs = uploadedNs - beganNs;
            pendingSubmitWallNs = submittedNs - uploadedNs - previousCompletionWallNs;
        } else {
            drain(false, ptsUs);
            logTiming(frame.timestampNs, uploadedNs - beganNs, submittedNs - uploadedNs,
                    System.nanoTime() - submittedNs);
            completion.run();
        }
    }

    private void logTiming(long timestampNs, long uploadWallNs, long submitWallNs, long drainWallNs) {
        Log.d("RawApvEncoder", "RAW APV timing: sourceTimestamp=" + timestampNs
                + " input=" + (p210Input ? "p210" : "rgb10")
                + " uploadAndSetupWallNs=" + uploadWallNs
                + " colorAndSubmitWallNs=" + submitWallNs
                + " codecDrainWallNs=" + drainWallNs);
    }

    private long completePending() {
        long beganNs = System.nanoTime();
        if (pendingCompletion == null) {
            if (encoded != submitted) {
                throw new IllegalStateException("RAW APV lost its pending P210 completion");
            }
            return System.nanoTime() - beganNs;
        }
        if (encoded + 1 != submitted) {
            throw new IllegalStateException("RAW APV P210 completion bound changed");
        }
        drain(false, lastSubmittedUs);
        long drainedNs = System.nanoTime();
        Runnable completion = pendingCompletion;
        pendingCompletion = null;
        logTiming(lastTimestamp, pendingUploadWallNs, pendingSubmitWallNs, drainedNs - beganNs);
        completion.run();
        return System.nanoTime() - beganNs;
    }

    public long frames() { return encoded; }
    public long bytes() { return bytes; }

    private static void requireP210Format(MediaFormat format) {
        if (!MediaFormat.MIMETYPE_VIDEO_RAW.equals(format.getString(MediaFormat.KEY_MIME))
                || format.getInteger(MediaFormat.KEY_COLOR_FORMAT)
                != MediaCodecInfo.CodecCapabilities.COLOR_FormatYUVP210
                || format.getInteger(MediaFormat.KEY_WIDTH) != WIDTH
                || format.getInteger(MediaFormat.KEY_HEIGHT) != HEIGHT
                || format.getInteger(MediaFormat.KEY_STRIDE) != WIDTH * 2
                || format.getInteger(MediaFormat.KEY_SLICE_HEIGHT) != HEIGHT
                || format.getInteger(MediaFormat.KEY_COLOR_STANDARD) != MediaFormat.COLOR_STANDARD_BT709
                || format.getInteger(MediaFormat.KEY_COLOR_TRANSFER)
                != MediaFormat.COLOR_TRANSFER_SDR_VIDEO
                || format.getInteger(MediaFormat.KEY_COLOR_RANGE) != MediaFormat.COLOR_RANGE_LIMITED
                || format.getInteger("crop-left") != 0 || format.getInteger("crop-top") != 0
                || format.getInteger("crop-right") != WIDTH - 1
                || format.getInteger("crop-bottom") != HEIGHT - 1) {
            throw new IllegalStateException("RAW APV requires the admitted tightly packed P210 input: "
                    + format);
        }
    }

    private long submitP210(long ptsUs) {
        int planeBytes = WIDTH * HEIGHT * 2;
        int index;
        long previousCompletionWallNs;
        GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, p210Readback);
        try {
            for (int plane = 0; plane < 2; plane++) {
                GLES30.glReadBuffer(GLES30.GL_COLOR_ATTACHMENT0 + plane);
                GLES30.glReadPixels(0, 0, WIDTH / 2, HEIGHT, GLES30.GL_RGBA,
                        GLES30.GL_UNSIGNED_BYTE, plane * planeBytes);
                requireGl("P210 plane " + plane + " staged readback");
            }
            // Let the previous codec frame finish while this GPU readback is in flight.
            GLES30.glFlush();
            requireGl("P210 staged readback submission");
            previousCompletionWallNs = completePending();
            index = codec.dequeueInputBuffer(3_000_000);
            if (index < 0) throw new IllegalStateException("RAW APV P210 input stalled: " + index);
            ByteBuffer buffer = codec.getInputBuffer(index);
            requireP210Format(codec.getInputFormat());
            if (buffer == null || !buffer.isDirect() || buffer.isReadOnly()
                    || buffer.position() != 0 || buffer.remaining() != planeBytes * 2) {
                throw new IllegalStateException("RAW APV P210 input has unadmitted storage or padding");
            }
            // Resolve both packed planes before touching codec-owned memory.
            Buffer mapped = GLES30.glMapBufferRange(GLES30.GL_PIXEL_PACK_BUFFER, 0,
                    planeBytes * 2, GLES30.GL_MAP_READ_BIT);
            if (mapped == null) {
                requireGl("P210 staged readback mapping");
                throw new IllegalStateException("P210 staged readback mapping is unavailable");
            }
            try {
                requireGl("P210 staged readback mapping");
                if (!(mapped instanceof ByteBuffer)) {
                    throw new IllegalStateException("P210 staged readback is not byte-addressable");
                }
                ByteBuffer data = (ByteBuffer) mapped;
                if (!data.isDirect() || data.position() != 0 || data.remaining() != planeBytes * 2) {
                    throw new IllegalStateException("P210 staged readback bounds changed");
                }
                buffer.duplicate().put(data);
            } finally {
                if (!GLES30.glUnmapBuffer(GLES30.GL_PIXEL_PACK_BUFFER)) {
                    throw new IllegalStateException("P210 staged readback storage became invalid");
                }
                requireGl("P210 staged readback unmapping");
            }
        } finally {
            GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0);
        }
        codec.queueInputBuffer(index, 0, planeBytes * 2, ptsUs, 0);
        return previousCompletionWallNs;
    }

    public long firstFrameTimestampNs() {
        requireOwner();
        if (encoded == 0) throw new IllegalStateException("RAW APV has no encoded camera origin");
        return firstTimestamp;
    }

    private void drain(boolean finishing, long expectedPtsUs) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        while (encoded < submitted || (finishing && !eos)) {
            if (System.nanoTime() >= deadline) {
                throw new IllegalStateException("RAW APV output stalled; frames=" + encoded + "/" + submitted);
            }
            int index = codec.dequeueOutputBuffer(info, 10_000);
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (muxerStarted) throw new IllegalStateException("RAW APV output format changed twice");
                MediaFormat actual = codec.getOutputFormat();
                if (!MediaFormat.MIMETYPE_VIDEO_APV.equals(actual.getString(MediaFormat.KEY_MIME))
                        || actual.getInteger(MediaFormat.KEY_WIDTH) != WIDTH
                        || actual.getInteger(MediaFormat.KEY_HEIGHT) != HEIGHT
                        || (actual.containsKey(MediaFormat.KEY_PROFILE)
                        && actual.getInteger(MediaFormat.KEY_PROFILE)
                        != MediaCodecInfo.CodecProfileLevel.APVProfile422_10)) {
                    throw new IllegalStateException("RAW APV output contract changed: " + actual);
                }
                track = muxer.addTrack(actual);
                muxer.start();
                muxerStarted = true;
            } else if (index >= 0) {
                try {
                    if (info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        if (!muxerStarted || encoded >= submitted || info.size > 16 * 1024 * 1024
                                || info.presentationTimeUs <= lastOutputUs
                                || info.presentationTimeUs != expectedPtsUs
                                || (info.flags & MediaCodec.BUFFER_FLAG_PARTIAL_FRAME) != 0) {
                            throw new IllegalStateException("RAW APV output frame/timestamp contract failed");
                        }
                        java.nio.ByteBuffer data = codec.getOutputBuffer(index);
                        if (data == null || info.offset < 0 || info.size > data.capacity() - info.offset) {
                            throw new IllegalStateException("RAW APV output buffer bounds are invalid");
                        }
                        data.position(info.offset).limit(info.offset + info.size);
                        muxer.writeSampleData(track, data, info);
                        encoded++;
                        bytes += info.size;
                        lastOutputUs = info.presentationTimeUs;
                    }
                    eos |= (info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0;
                    if (eos && !finishing) throw new IllegalStateException("RAW APV ended before Stop");
                } finally {
                    codec.releaseOutputBuffer(index, false);
                }
            } else if (index != MediaCodec.INFO_TRY_AGAIN_LATER
                    && index != MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED) {
                throw new IllegalStateException("Unexpected RAW APV output status " + index);
            }
        }
    }

    private void initialiseEgl() {
        display = SurfaceInputRenderer.sharedDisplay();
        int[] values = new int[2];
        if (display == EGL14.EGL_NO_DISPLAY || !EGL14.eglInitialize(display, values, 0, values, 1)) {
            throw new IllegalStateException("RAW APV EGL initialization failed");
        }
        EGLConfig[] configurations = new EGLConfig[1];
        int bits = p210Input ? 8 : 10;
        int alpha = p210Input ? 8 : 2;
        int[] attributes = p210Input
                ? new int[]{EGL14.EGL_RED_SIZE, bits, EGL14.EGL_GREEN_SIZE, bits,
                    EGL14.EGL_BLUE_SIZE, bits, EGL14.EGL_ALPHA_SIZE, alpha,
                    EGL14.EGL_RENDERABLE_TYPE, 0x0040,
                    EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE}
                : new int[]{EGL14.EGL_RED_SIZE, bits, EGL14.EGL_GREEN_SIZE, bits,
                EGL14.EGL_BLUE_SIZE, bits, EGL14.EGL_ALPHA_SIZE, alpha,
                EGL14.EGL_RENDERABLE_TYPE, 0x0040,
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT, 0x3142, 1, EGL14.EGL_NONE};
        if (!EGL14.eglChooseConfig(display, attributes, 0, configurations, 0, 1, values, 0)
                || values[0] != 1 || configurations[0] == null) {
            throw new IllegalStateException("RAW APV ES3 input configuration unavailable");
        }
        for (int component : new int[]{EGL14.EGL_RED_SIZE, EGL14.EGL_GREEN_SIZE,
                EGL14.EGL_BLUE_SIZE, EGL14.EGL_ALPHA_SIZE}) {
            if (!EGL14.eglGetConfigAttrib(display, configurations[0], component, values, 0)
                    || values[0] != (component == EGL14.EGL_ALPHA_SIZE ? alpha : bits)) {
                throw new IllegalStateException("RAW APV EGL component precision changed");
            }
        }
        context = EGL14.eglCreateContext(display, configurations[0], EGL14.EGL_NO_CONTEXT,
                new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE}, 0);
        surface = p210Input
                ? EGL14.eglCreatePbufferSurface(display, configurations[0],
                    new int[]{EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE}, 0)
                : EGL14.eglCreateWindowSurface(display, configurations[0], input,
                    new int[]{EGL14.EGL_NONE}, 0);
        if (context == EGL14.EGL_NO_CONTEXT || surface == EGL14.EGL_NO_SURFACE
                || !EGL14.eglMakeCurrent(display, surface, surface, context)) {
            throw new IllegalStateException("RAW APV could not bind its input renderer");
        }
        for (int dimension : new int[]{EGL14.EGL_WIDTH, EGL14.EGL_HEIGHT}) {
            if (!EGL14.eglQuerySurface(display, surface, dimension, values, 0)
                    || values[0] != (p210Input ? 1 : dimension == EGL14.EGL_WIDTH ? WIDTH : HEIGHT)) {
                throw new IllegalStateException("RAW APV codec surface has unexpected dimensions");
            }
        }
        program = createProgram(p210Input ? P210_FRAGMENT : FRAGMENT);
        GLES30.glUseProgram(program);
        int[] textures = new int[1];
        GLES30.glGenTextures(1, textures, 0);
        texture = textures[0];
        if (texture == 0) throw new IllegalStateException("RAW APV texture creation failed");
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_NEAREST);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_NEAREST);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
        GLES30.glUniform1i(uniform("raw"), 0);
        if (p210Input) initialiseP210Targets();
        GLES30.glViewport(0, 0, p210Input ? WIDTH / 2 : WIDTH, HEIGHT);
        GLES30.glDisable(GLES30.GL_DITHER);
        GLES30.glDisable(GLES30.GL_BLEND);
        requireGl("RAW APV input setup");
    }

    private void initialiseP210Targets() {
        int[] framebuffers = new int[1];
        GLES30.glGenFramebuffers(1, framebuffers, 0);
        framebuffer = framebuffers[0];
        if (framebuffer == 0) throw new IllegalStateException("P210 framebuffer allocation failed");
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, framebuffer);
        GLES30.glGenTextures(2, p210Textures, 0);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1);
        for (int plane = 0; plane < 2; plane++) {
            if (p210Textures[plane] == 0) throw new IllegalStateException("P210 plane allocation failed");
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, p210Textures[plane]);
            // Each texel packs two 16-bit components as bytes, not 8-bit RGB color.
            GLES30.glTexStorage2D(GLES30.GL_TEXTURE_2D, 1, GLES30.GL_RGBA8, WIDTH / 2, HEIGHT);
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0 + plane,
                    GLES30.GL_TEXTURE_2D, p210Textures[plane], 0);
        }
        GLES30.glDrawBuffers(2, new int[]{GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_COLOR_ATTACHMENT1}, 0);
        if (GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) != GLES30.GL_FRAMEBUFFER_COMPLETE) {
            throw new IllegalStateException("P210 plane framebuffer is incomplete");
        }
        int[] buffers = new int[1];
        GLES30.glGenBuffers(1, buffers, 0);
        p210Readback = buffers[0];
        if (p210Readback == 0) throw new IllegalStateException("P210 readback allocation failed");
        GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, p210Readback);
        try {
            int bytes = WIDTH * HEIGHT * 4;
            GLES30.glBufferData(GLES30.GL_PIXEL_PACK_BUFFER, bytes, null, GLES30.GL_STREAM_READ);
            int[] size = new int[1];
            GLES30.glGetBufferParameteriv(GLES30.GL_PIXEL_PACK_BUFFER, GLES30.GL_BUFFER_SIZE, size, 0);
            requireGl("P210 staged readback allocation");
            if (size[0] != bytes) throw new IllegalStateException("P210 readback allocation size changed");
        } finally {
            GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0);
        }
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texture);
    }

    private int uniform(String name) {
        int location = GLES30.glGetUniformLocation(program, name);
        if (location < 0) throw new IllegalStateException("RAW APV shader is missing " + name);
        return location;
    }

    private static int createProgram(String fragmentSource) {
        int vertex = shader(GLES30.GL_VERTEX_SHADER, "#version 300 es\n"
                + "void main(){vec2 p=gl_VertexID==0?vec2(-1.,-1.):"
                + "(gl_VertexID==1?vec2(3.,-1.):vec2(-1.,3.));gl_Position=vec4(p,0.,1.);}");
        try {
            int fragment = shader(GLES30.GL_FRAGMENT_SHADER, fragmentSource);
            try {
                int program = GLES30.glCreateProgram();
                if (program == 0) throw new IllegalStateException("RAW APV GL program allocation failed");
                GLES30.glAttachShader(program, vertex);
                GLES30.glAttachShader(program, fragment);
                GLES30.glLinkProgram(program);
                int[] status = new int[1];
                GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, status, 0);
                if (status[0] == 0) {
                    String log = GLES30.glGetProgramInfoLog(program);
                    GLES30.glDeleteProgram(program);
                    throw new IllegalStateException("RAW APV shader link failed: " + log);
                }
                return program;
            } finally {
                GLES30.glDeleteShader(fragment);
            }
        } finally {
            GLES30.glDeleteShader(vertex);
        }
    }

    private static int shader(int type, String source) {
        int shader = GLES30.glCreateShader(type);
        if (shader == 0) throw new IllegalStateException("RAW APV GL shader allocation failed");
        GLES30.glShaderSource(shader, source);
        GLES30.glCompileShader(shader);
        int[] status = new int[1];
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0);
        if (status[0] == 0) {
            String log = GLES30.glGetShaderInfoLog(shader);
            GLES30.glDeleteShader(shader);
            throw new IllegalStateException("RAW APV shader compilation failed: " + log);
        }
        return shader;
    }

    private static void requireGl(String operation) {
        int error = GLES30.glGetError();
        if (error != GLES30.GL_NO_ERROR) throw new IllegalStateException(operation + " failed: GL" + error);
    }

    private void requireOwner() {
        if (Thread.currentThread() != owner) throw new IllegalStateException("RAW APV writer changed threads");
    }

    @Override public void close() {
        requireOwner();
        if (closed) return;
        RuntimeException failure = null;
        try {
            if (submitted == 0) throw new IllegalStateException("RAW APV stopped without a calibrated frame");
            if (p210Input) {
                completePending();
                int index = codec.dequeueInputBuffer(3_000_000);
                if (index < 0) throw new IllegalStateException("RAW APV P210 EOS input stalled: " + index);
                codec.queueInputBuffer(index, 0, 0, Math.addExact(lastSubmittedUs, 1),
                        MediaCodec.BUFFER_FLAG_END_OF_STREAM);
            } else {
                codec.signalEndOfInputStream();
            }
            drain(true, lastSubmittedUs);
            if (!eos || encoded != submitted) throw new IllegalStateException("RAW APV did not drain exactly");
        } catch (RuntimeException | LinkageError error) {
            failure = error instanceof RuntimeException ? (RuntimeException) error
                    : new IllegalStateException("RAW APV native finalization failed", error);
        } finally {
            closed = true;
            failure = release(failure);
        }
        if (failure != null) throw failure;
    }

    private RuntimeException release(Throwable primary) {
        pendingCompletion = null;
        RuntimeException failure = primary instanceof RuntimeException ? (RuntimeException) primary : null;
        Runnable[] cleanup = {
            () -> {
                if (context != EGL14.EGL_NO_CONTEXT && context.equals(EGL14.eglGetCurrentContext())) {
                    if (program != 0) GLES30.glDeleteProgram(program);
                    if (p210Readback != 0) GLES30.glDeleteBuffers(1, new int[]{p210Readback}, 0);
                    if (framebuffer != 0) GLES30.glDeleteFramebuffers(1, new int[]{framebuffer}, 0);
                    GLES30.glDeleteTextures(2, p210Textures, 0);
                    if (texture != 0) GLES30.glDeleteTextures(1, new int[]{texture}, 0);
                    requireGl("RAW APV GL retirement");
                }
            },
            () -> {
                if (display != EGL14.EGL_NO_DISPLAY) requireEgl(EGL14.eglMakeCurrent(display,
                        EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT), "detach");
            },
            () -> {
                if (surface != EGL14.EGL_NO_SURFACE) {
                    requireEgl(EGL14.eglDestroySurface(display, surface), "surface retirement");
                }
            },
            () -> {
                if (context != EGL14.EGL_NO_CONTEXT) {
                    requireEgl(EGL14.eglDestroyContext(display, context), "context retirement");
                }
            },
            // The canonical preview/encoder display is process-wide; never terminate it here.
            () -> { if (display != EGL14.EGL_NO_DISPLAY) requireEgl(EGL14.eglReleaseThread(), "thread release"); },
            () -> { if (codecStarted) codec.stop(); },
            () -> { if (codec != null) codec.release(); },
            () -> { if (input != null) input.release(); },
            () -> { if (muxerStarted) muxer.stop(); },
            () -> { if (muxer != null) muxer.release(); }
        };
        for (Runnable action : cleanup) {
            try {
                action.run();
            } catch (RuntimeException | LinkageError error) {
                if (primary != null) primary.addSuppressed(error);
                else if (failure != null) failure.addSuppressed(error);
                else failure = error instanceof RuntimeException ? (RuntimeException) error
                        : new IllegalStateException("RAW APV native retirement failed", error);
            }
        }
        return failure;
    }

    private static void requireEgl(boolean acknowledged, String operation) {
        if (!acknowledged) {
            throw new IllegalStateException("RAW APV EGL " + operation + " failed: " + EGL14.eglGetError());
        }
    }

    private static final String RAW_FRAGMENT_FUNCTIONS =
            "precision highp float;precision highp int;precision highp usampler2D;\n"
            + "uniform usampler2D raw;uniform ivec2 rawSize;uniform int cfa;"
            + "uniform vec4 black,gains;uniform float white;uniform mat3 correction;\n"
            + "float sampleRaw(ivec2 p){int i=(p.y&1)*2+(p.x&1);int channel=i^cfa;"
            + "float gain=channel==0?gains.x:channel==3?gains.w:(p.y&1)==0?gains.y:gains.z;"
            + "return (float(texelFetch(raw,p,0).r)-black[i])/(white-black[i])*gain;}\n"
            + "vec3 demosaic(ivec2 p){float v=sampleRaw(p);int channel=((p.y&1)*2+(p.x&1))^cfa;"
            + "float h=(sampleRaw(p+ivec2(-1,0))+sampleRaw(p+ivec2(1,0)))*.5;"
            + "float q=(sampleRaw(p+ivec2(0,-1))+sampleRaw(p+ivec2(0,1)))*.5;"
            + "if(channel==1)return vec3(h,v,q);if(channel==2)return vec3(q,v,h);"
            + "float d=(sampleRaw(p+ivec2(-1,-1))+sampleRaw(p+ivec2(1,-1))"
            + "+sampleRaw(p+ivec2(-1,1))+sampleRaw(p+ivec2(1,1)))*.25;"
            + "return channel==0?vec3(v,(h+q)*.5,d):vec3(d,(h+q)*.5,v);}\n"
            + "vec3 calibrated(vec2 uv){vec2 available=vec2(rawSize-ivec2(4));"
            + "vec2 crop=available.x/available.y>1280./720.?"
            + "vec2(available.y*1280./720.,available.y):vec2(available.x,available.x*720./1280.);"
            + "vec2 origin=floor((vec2(rawSize)-crop)*.25)*2.;"
            + "vec2 pos=origin+uv*crop-vec2(.5);"
            + "ivec2 p=clamp(ivec2(floor(pos)),ivec2(1),rawSize-ivec2(3));vec2 f=fract(pos);"
            + "vec3 rgb=mix(mix(demosaic(p),demosaic(p+ivec2(1,0)),f.x),"
            + "mix(demosaic(p+ivec2(0,1)),demosaic(p+ivec2(1,1)),f.x),f.y);"
            + "rgb=clamp(correction*rgb,0.,1.);"
            + "return mix(4.5*rgb,1.099*pow(rgb,vec3(.45))-.099,"
            + "step(vec3(.018),rgb));}\n";

    private static final String FRAGMENT = "#version 300 es\n" + RAW_FRAGMENT_FUNCTIONS
            + "out vec4 color;void main(){color=vec4(calibrated("
            + "vec2(gl_FragCoord.x/1280.,1.-gl_FragCoord.y/720.)),1.);}\n";

    private static final String P210_FRAGMENT = "#version 300 es\n" + RAW_FRAGMENT_FUNCTIONS
            + "layout(location=0)out vec4 luma;layout(location=1)out vec4 chroma;\n"
            + "vec4 pack210(vec2 code){uvec2 v=uvec2(floor(code+.5))<<6;"
            + "return vec4(v.x&255u,v.x>>8,v.y&255u,v.y>>8)/255.;}\n"
            + "void main(){vec2 p=vec2(floor(gl_FragCoord.x)*2.+.5,gl_FragCoord.y);"
            + "vec3 a=calibrated(p/vec2(1280.,720.)),"
            + "b=calibrated((p+vec2(1.,0.))/vec2(1280.,720.));"
            + "float ya=dot(a,vec3(.2126,.7152,.0722)),yb=dot(b,vec3(.2126,.7152,.0722));"
            + "luma=pack210(clamp(vec2(ya,yb)*876.+64.,64.,940.));"
            + "vec3 rgb=(a+b)*.5;float y=(ya+yb)*.5;"
            + "chroma=pack210(clamp(vec2((rgb.b-y)/1.8556,(rgb.r-y)/1.5748)"
            + "*896.+512.,64.,960.));}\n";
}
