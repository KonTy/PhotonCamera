import android.graphics.ImageFormat;
import android.media.Image;
import android.media.ImageWriter;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.opengl.EGL14;
import android.opengl.EGLConfig;
import android.opengl.EGLContext;
import android.opengl.EGLDisplay;
import android.opengl.EGLExt;
import android.opengl.EGLSurface;
import android.opengl.GLES30;
import android.system.Os;
import android.system.OsConstants;
import android.view.Surface;
import java.io.File;
import java.io.FileDescriptor;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;

public final class CodecCapabilitiesProbe {
    public static void main(String[] args) throws Exception {
        if (args.length == 1 && "--describe-p210-buffer".equals(args[0])) {
            describeP210Buffer();
            return;
        }
        if (args.length == 2 && ("--encode-p210".equals(args[0])
                || "--encode-rgb10".equals(args[0]))) {
            try {
                encodeProbe(args[1], "--encode-rgb10".equals(args[0]));
            } catch (Exception failure) {
                failure.printStackTrace(System.err);
                throw failure;
            }
            return;
        }
        if (args.length != 0) {
            throw new IllegalArgumentException("Usage: CodecCapabilitiesProbe"
                    + " [--describe-p210-buffer"
                    + " | --encode-p210|--encode-rgb10 /data/local/tmp/photon-apv-<unique>.mp4]");
        }
        JSONArray encoders = new JSONArray();
        for (MediaCodecInfo info : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) {
            if (!info.isEncoder()) continue;
            for (String type : info.getSupportedTypes()) {
                if (!type.startsWith("video/")) continue;
                MediaCodecInfo.CodecCapabilities caps = info.getCapabilitiesForType(type);
                JSONObject encoder = new JSONObject();
                encoder.put("name", info.getName());
                encoder.put("mime", type);
                encoder.put("hardware", info.isHardwareAccelerated());
                encoder.put("software", info.isSoftwareOnly());
                JSONArray formats = new JSONArray();
                for (int format : caps.colorFormats) formats.put(String.format("0x%08x", format));
                encoder.put("colorFormats", formats);
                JSONArray profiles = new JSONArray();
                for (MediaCodecInfo.CodecProfileLevel profile : caps.profileLevels) {
                    JSONObject entry = new JSONObject();
                    entry.put("profile", profile.profile);
                    entry.put("level", profile.level);
                    profiles.put(entry);
                }
                encoder.put("profiles", profiles);
                MediaCodecInfo.VideoCapabilities video = caps.getVideoCapabilities();
                if (video != null) {
                    encoder.put("widthRange", video.getSupportedWidths().toString());
                    encoder.put("heightRange", video.getSupportedHeights().toString());
                    encoder.put("frameRateRange", video.getSupportedFrameRates().toString());
                    encoder.put("bitrateRange", video.getBitrateRange().toString());
                    encoder.put("720p30", video.areSizeAndRateSupported(1280, 720, 30));
                    encoder.put("1080p30", video.areSizeAndRateSupported(1920, 1080, 30));
                    encoder.put("4k30", video.areSizeAndRateSupported(3840, 2160, 30));
                }
                encoders.put(encoder);
            }
        }
        System.out.println(new JSONObject().put("regularEncoders", encoders).toString(2));
    }

    private static final int WIDTH = 1280;
    private static final int HEIGHT = 720;
    private static final int FRAMES = 30;
    private static final long MAX_ENCODED_BYTES = 16L * 1024 * 1024;
    private static final String APV_ENCODER = "c2.android.apv.encoder";

    private static void describeP210Buffer() throws Exception {
        Thread watchdog = new Thread(() -> {
            try {
                Thread.sleep(10_000);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            }
            System.err.println("P210 buffer description exceeded10seconds; terminating only this probe");
            Runtime.getRuntime().halt(124);
        }, "p210-description-watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
        try {
            JSONObject result;
            MediaCodec codec = MediaCodec.createByCodecName(APV_ENCODER);
            boolean started = false;
            try {
                MediaCodecInfo info = codec.getCodecInfo();
                MediaCodecInfo.CodecCapabilities caps =
                        info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_APV);
                boolean p210 = false;
                for (int color : caps.colorFormats) {
                    if (color == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUVP210) p210 = true;
                }
                if (!APV_ENCODER.equals(info.getName()) || !info.isSoftwareOnly()
                        || info.isHardwareAccelerated() || !p210
                        || caps.getVideoCapabilities() == null
                        || !caps.getVideoCapabilities().areSizeAndRateSupported(WIDTH, HEIGHT, 30)
                        || !caps.getVideoCapabilities().getBitrateRange().contains(98_000_000)) {
                    throw new IllegalStateException("Exact software APV P210 input contract unavailable");
                }
                MediaFormat format = MediaFormat.createVideoFormat(
                        MediaFormat.MIMETYPE_VIDEO_APV, WIDTH, HEIGHT);
                format.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                        MediaCodecInfo.CodecCapabilities.COLOR_FormatYUVP210);
                format.setInteger(MediaFormat.KEY_PROFILE,
                        MediaCodecInfo.CodecProfileLevel.APVProfile422_10);
                format.setInteger(MediaFormat.KEY_FRAME_RATE, 30);
                format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 0);
                format.setInteger(MediaFormat.KEY_BIT_RATE, 98_000_000);
                format.setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709);
                format.setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO);
                format.setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED);
                codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
                codec.start();
                started = true;
                int index = codec.dequeueInputBuffer(3_000_000);
                if (index < 0) throw new IllegalStateException("P210 input buffer unavailable: " + index);
                ByteBuffer buffer = codec.getInputBuffer(index);
                if (buffer == null || buffer.remaining() < WIDTH * HEIGHT * 4) {
                    throw new IllegalStateException("P210 input buffer cannot hold full-height42210");
                }
                int capacity = buffer.remaining();
                System.err.println("APV_P210_BUFFER " + new JSONObject()
                        .put("capacity", capacity).put("inputFormat", codec.getInputFormat().toString()));
                try (Image image = codec.getInputImage(index)) {
                    if (image == null) throw new IllegalStateException("P210 input image layout unavailable");
                    result = inspectP210Layout(image)
                            .put("qualification", "input-layout-only-not-camera-or-throughput-acceptance")
                            .put("encoder", APV_ENCODER).put("inputBufferCapacity", capacity)
                            .put("framesQueued", 0).put("filesCreated", 0)
                            .put("functionalAcceptanceQualified", false);
                }
            } finally {
                try {
                    if (started) codec.stop();
                } finally {
                    codec.release();
                }
            }
            System.out.println(result.put("codecReleased", true).toString(2));
        } finally {
            watchdog.interrupt();
        }
    }

    private static final class Output {
        int track = -1;
        int frames;
        boolean started;
        boolean eos;
        long bytes;
        long lastPtsUs = Long.MIN_VALUE;
        String format;
    }

    private static void encodeProbe(String path, boolean rgb10) throws Exception {
        File requested = new File(path);
        if (!requested.isAbsolute() || !"/data/local/tmp".equals(requested.getParent())
                || !requested.getName().startsWith("photon-apv-")
                || !requested.getName().endsWith(".mp4")) {
            throw new IllegalArgumentException("An exclusive photon-apv-*.mp4 scratch path is required");
        }
        Thread watchdog = new Thread(() -> {
            try {
                Thread.sleep(30_000);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            }
            System.err.println("APV probe exceeded 30 seconds; terminating only this probe process");
            Runtime.getRuntime().halt(124);
        }, "apv-probe-watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
        try {
            runEncodeProbe(path, rgb10);
        } finally {
            watchdog.interrupt();
        }
    }

    private static void runEncodeProbe(String path, boolean rgb10) throws Exception {
        long startedNs = System.nanoTime();
        Output output = new Output();
        FileDescriptor fd = Os.open(path, OsConstants.O_WRONLY | OsConstants.O_CREAT
                | OsConstants.O_EXCL | OsConstants.O_CLOEXEC, 0600);
        System.err.println("APV_SCRATCH_CREATED " + path);
        MediaMuxer muxer;
        try {
            muxer = new MediaMuxer(fd, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        } finally {
            Os.close(fd);
        }
        try {
            MediaCodec codec = MediaCodec.createByCodecName(APV_ENCODER);
            Surface surface = null;
            boolean codecStarted = false;
            JSONObject layout = null;
            try {
                MediaCodecInfo selected = codec.getCodecInfo();
                if (!APV_ENCODER.equals(selected.getName()) || !selected.isSoftwareOnly()
                        || selected.isHardwareAccelerated()) {
                    throw new IllegalStateException("APV probe requires the exact software-only encoder");
                }
                MediaCodecInfo.CodecCapabilities capabilities =
                        selected.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_APV);
                boolean p210 = false;
                for (int color : capabilities.colorFormats) {
                    if (color == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUVP210) p210 = true;
                }
                if (!p210 || capabilities.getVideoCapabilities() == null
                        || !capabilities.getVideoCapabilities()
                        .areSizeAndRateSupported(WIDTH, HEIGHT, 30)) {
                    throw new IllegalStateException("The selected APV encoder does not admit P210720p30");
                }
                MediaFormat format = MediaFormat.createVideoFormat(
                        MediaFormat.MIMETYPE_VIDEO_APV, WIDTH, HEIGHT);
                format.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                        MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
                format.setInteger(MediaFormat.KEY_PROFILE,
                        MediaCodecInfo.CodecProfileLevel.APVProfile422_10);
                format.setInteger(MediaFormat.KEY_FRAME_RATE, 30);
                format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 0);
                format.setInteger(MediaFormat.KEY_BIT_RATE, 98_000_000);
                format.setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709);
                format.setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO);
                format.setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED);
                codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
                surface = codec.createInputSurface();
                if (rgb10) {
                    codec.start();
                    codecStarted = true;
                    layout = renderRgb10(codec, surface, muxer, output);
                } else try (ImageWriter writer = ImageWriter.newInstance(
                        surface, 2, ImageFormat.YCBCR_P210)) {
                    codec.start();
                    codecStarted = true;
                    byte[] lumaRow = new byte[WIDTH * 2];
                    ByteBuffer luma = ByteBuffer.wrap(lumaRow).order(ByteOrder.LITTLE_ENDIAN);
                    for (int x = 0; x < WIDTH; x++) {
                        luma.putShort((short) ((64 + x * 876 / (WIDTH - 1)) << 6));
                    }
                    for (int frame = 0; frame < FRAMES; frame++) {
                        Image image = writer.dequeueInputImage();
                        try {
                            layout = fillP210(image, lumaRow);
                            image.setTimestamp(1_000_000_000L + frame * 1_000_000_000L / 30);
                            writer.queueInputImage(image);
                            image = null;
                        } finally {
                            if (image != null) image.close();
                        }
                        drain(codec, muxer, output, frame + 1, false);
                    }
                    codec.signalEndOfInputStream();
                    drain(codec, muxer, output, FRAMES, true);
                }
            } finally {
                try {
                    if (codecStarted) codec.stop();
                } finally {
                    try {
                        codec.release();
                    } finally {
                        if (surface != null) surface.release();
                    }
                }
            }
            if (output.frames != FRAMES || !output.eos) {
                throw new IllegalStateException("APV output did not retain all frames and EOS");
            }
            output.started = false;
            muxer.stop();
            JSONObject result = new JSONObject();
            result.put("qualification", "synthetic-ingress-only-not-camera-acceptance");
            result.put("encoder", APV_ENCODER);
            result.put("path", path);
            result.put("inputLayout", layout);
            result.put("outputFormat", output.format);
            result.put("frames", output.frames);
            result.put("encodedBytes", output.bytes);
            result.put("lastPtsUs", output.lastPtsUs);
            result.put("elapsedMs", (System.nanoTime() - startedNs) / 1_000_000.0);
            result.put("pattern", rgb10
                    ? "bottom320 rows64x16 neutral RGB10 patches20px each; next40 rows ramp;"
                            + " top half alternating blue rows"
                    : "10-bit limited luma ramp; alternating Cb128/896 rows; Cr512");
            result.put("requiresIndependentDecode", true);
            System.out.println(result.toString(2));
        } finally {
            try {
                if (output.started) muxer.stop();
            } finally {
                muxer.release();
            }
        }
    }

    private static JSONObject renderRgb10(MediaCodec codec, Surface input,
                                          MediaMuxer muxer, Output output) throws Exception {
        EGLDisplay display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY);
        if (display == EGL14.EGL_NO_DISPLAY) {
            throw new IllegalStateException("No EGL display");
        }
        EGLContext context = EGL14.EGL_NO_CONTEXT;
        EGLSurface surface = EGL14.EGL_NO_SURFACE;
        int program = 0;
        int[] values = new int[2];
        if (!EGL14.eglInitialize(display, values, 0, values, 1)) {
            throw new IllegalStateException("EGL initialization failed: " + EGL14.eglGetError());
        }
        try {
            EGLConfig[] configurations = new EGLConfig[1];
            int[] attributes = {
                    EGL14.EGL_RED_SIZE, 10, EGL14.EGL_GREEN_SIZE, 10,
                    EGL14.EGL_BLUE_SIZE, 10, EGL14.EGL_ALPHA_SIZE, 2,
                    EGL14.EGL_RENDERABLE_TYPE, 0x0040,
                    EGL14.EGL_SURFACE_TYPE, EGL14.EGL_WINDOW_BIT,
                    0x3142, 1, EGL14.EGL_NONE
            };
            if (!EGL14.eglChooseConfig(display, attributes, 0, configurations, 0, 1, values, 0)
                    || values[0] != 1 || configurations[0] == null) {
                throw new IllegalStateException("No recordable ES3 RGB10_A2 window configuration");
            }
            int[] components = {EGL14.EGL_RED_SIZE, EGL14.EGL_GREEN_SIZE,
                    EGL14.EGL_BLUE_SIZE, EGL14.EGL_ALPHA_SIZE};
            JSONArray bits = new JSONArray();
            for (int component : components) {
                if (!EGL14.eglGetConfigAttrib(display, configurations[0], component, values, 0)
                        || values[0] != (component == EGL14.EGL_ALPHA_SIZE ? 2 : 10)) {
                    throw new IllegalStateException("EGL did not select exact RGB10_A2");
                }
                bits.put(values[0]);
            }
            context = EGL14.eglCreateContext(display, configurations[0], EGL14.EGL_NO_CONTEXT,
                    new int[] {EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE}, 0);
            if (context == EGL14.EGL_NO_CONTEXT) {
                throw new IllegalStateException("ES3 context creation failed: " + EGL14.eglGetError());
            }
            surface = EGL14.eglCreateWindowSurface(display, configurations[0], input,
                    new int[] {EGL14.EGL_NONE}, 0);
            if (surface == EGL14.EGL_NO_SURFACE
                    || !EGL14.eglMakeCurrent(display, surface, surface, context)) {
                throw new IllegalStateException("RGB10 codec surface failed: " + EGL14.eglGetError());
            }
            for (int dimension : new int[] {EGL14.EGL_WIDTH, EGL14.EGL_HEIGHT}) {
                if (!EGL14.eglQuerySurface(display, surface, dimension, values, 0)
                        || values[0] != (dimension == EGL14.EGL_WIDTH ? WIDTH : HEIGHT)) {
                    throw new IllegalStateException("RGB10 codec surface has unexpected dimensions");
                }
            }
            program = rgb10Program();
            GLES30.glUseProgram(program);
            GLES30.glViewport(0, 0, WIDTH, HEIGHT);
            GLES30.glDisable(GLES30.GL_DITHER);
            GLES30.glDisable(GLES30.GL_BLEND);
            ByteBuffer readback = ByteBuffer.allocateDirect(WIDTH * 320 * 4)
                    .order(ByteOrder.nativeOrder());
            for (int frame = 0; frame < FRAMES; frame++) {
                GLES30.glDrawArrays(GLES30.GL_TRIANGLES, 0, 3);
                requireGlSuccess("draw");
                if (frame == 0) {
                    GLES30.glReadPixels(0, 0, WIDTH, 320, GLES30.GL_RGBA,
                            GLES30.GL_UNSIGNED_INT_2_10_10_10_REV, readback);
                    requireGlSuccess("RGB10 readback");
                    for (int x = 0; x < 1024; x++) {
                        int column = (x % 64) * 20 + 10;
                        int row = (x / 64) * 20 + 10;
                        int packed = readback.getInt((row * WIDTH + column) * 4);
                        if ((packed & 1023) != x || ((packed >>> 10) & 1023) != x
                                || ((packed >>> 20) & 1023) != x || (packed >>> 30) != 3) {
                            throw new IllegalStateException("RGB10 framebuffer precision mismatch at " + x);
                        }
                    }
                    System.err.println("APV_RGB10_FRAMEBUFFER "
                            + new JSONObject().put("componentBits", bits)
                            .put("exactNeutralLevelsVerified", 1024)
                            .put("width", WIDTH).put("height", HEIGHT));
                }
                if (!EGLExt.eglPresentationTimeANDROID(display, surface,
                        1_000_000_000L + frame * 1_000_000_000L / 30)
                        || !EGL14.eglSwapBuffers(display, surface)) {
                    throw new IllegalStateException("RGB10 surface submission failed: "
                            + EGL14.eglGetError());
                }
                drain(codec, muxer, output, frame + 1, false);
            }
            codec.signalEndOfInputStream();
            drain(codec, muxer, output, FRAMES, true);
            return new JSONObject().put("route", "synthetic-EGL-RGB10_A2-not-camera-P210")
                    .put("componentBits", bits).put("exactFramebufferLevelsVerified", 1024)
                    .put("encodedPrecisionQualified", false)
                    .put("width", WIDTH).put("height", HEIGHT);
        } finally {
            if (program != 0) GLES30.glDeleteProgram(program);
            EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE,
                    EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT);
            if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface);
            if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context);
            EGL14.eglTerminate(display);
            EGL14.eglReleaseThread();
        }
    }

    private static int rgb10Program() {
        int vertex = compileShader(GLES30.GL_VERTEX_SHADER,
                "#version 300 es\n"
                + "void main(){ vec2 p=gl_VertexID==0?vec2(-1.,-1.):"
                + "(gl_VertexID==1?vec2(3.,-1.):vec2(-1.,3.)); gl_Position=vec4(p,0.,1.); }");
        try {
            int fragment = compileShader(GLES30.GL_FRAGMENT_SHADER,
                    "#version 300 es\nprecision highp float;\nprecision highp int;\n"
                    + "out vec4 color;\nvoid main(){ uvec2 p=uvec2(gl_FragCoord.xy);"
                    + "uint code=p.y<320u?(p.y/20u)*64u+p.x/20u:min(p.x,1023u);"
                    + "float g=float(code)/1023.;"
                    + "color=p.y<360u?vec4(g,g,g,1.):"
                    + "vec4(.75,.25,(p.y&1u)==0u?.25:.75,1.); }");
            try {
                int program = GLES30.glCreateProgram();
                if (program == 0) throw new IllegalStateException("GL program creation failed");
                try {
                    GLES30.glAttachShader(program, vertex);
                    GLES30.glAttachShader(program, fragment);
                    GLES30.glLinkProgram(program);
                    int[] linked = new int[1];
                    GLES30.glGetProgramiv(program, GLES30.GL_LINK_STATUS, linked, 0);
                    if (linked[0] == 0) {
                        throw new IllegalStateException("RGB10 shader link failed: "
                                + GLES30.glGetProgramInfoLog(program));
                    }
                    return program;
                } catch (RuntimeException failure) {
                    GLES30.glDeleteProgram(program);
                    throw failure;
                }
            } finally {
                GLES30.glDeleteShader(fragment);
            }
        } finally {
            GLES30.glDeleteShader(vertex);
        }
    }

    private static int compileShader(int type, String source) {
        int shader = GLES30.glCreateShader(type);
        if (shader == 0) throw new IllegalStateException("GL shader creation failed");
        GLES30.glShaderSource(shader, source);
        GLES30.glCompileShader(shader);
        int[] compiled = new int[1];
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, compiled, 0);
        if (compiled[0] == 0) {
            String log = GLES30.glGetShaderInfoLog(shader);
            GLES30.glDeleteShader(shader);
            throw new IllegalStateException("RGB10 shader compilation failed: " + log);
        }
        return shader;
    }

    private static void requireGlSuccess(String stage) {
        int error = GLES30.glGetError();
        if (error != GLES30.GL_NO_ERROR) {
            throw new IllegalStateException("GL " + stage + " failed: " + error);
        }
    }

    private static JSONObject inspectP210Layout(Image image) throws Exception {
        System.err.println("APV_INPUT_IMAGE " + new JSONObject()
                .put("format", image.getFormat()).put("width", image.getWidth())
                .put("height", image.getHeight()).put("dataSpace", image.getDataSpace()));
        Image.Plane[] planes = image.getPlanes();
        if (image.getFormat() != ImageFormat.YCBCR_P210
                || image.getWidth() != WIDTH || image.getHeight() != HEIGHT
                || planes.length != 3) {
            throw new IllegalStateException("Input did not return full-size P210: format="
                    + image.getFormat() + ", width=" + image.getWidth()
                    + ", height=" + image.getHeight() + ", planes=" + planes.length);
        }
        JSONArray strides = new JSONArray();
        for (int plane = 0; plane < planes.length; plane++) {
            int columns = plane == 0 ? WIDTH : WIDTH / 2;
            int pixelStride = plane == 0 ? 2 : 4;
            int rowStride = planes[plane].getRowStride();
            ByteBuffer buffer = planes[plane].getBuffer().slice().order(ByteOrder.LITTLE_ENDIAN);
            long required = (long) (HEIGHT - 1) * rowStride
                    + (long) (columns - 1) * pixelStride + 2;
            if (planes[plane].getPixelStride() != pixelStride || rowStride < WIDTH * 2
                    || required > buffer.remaining()) {
                throw new IllegalStateException("P210 plane lacks full-height chroma or valid strides");
            }
            strides.put(new JSONObject().put("row", rowStride).put("pixel", pixelStride)
                    .put("capacity", buffer.remaining()));
        }
        return new JSONObject().put("format", image.getFormat()).put("width", WIDTH)
                .put("height", HEIGHT).put("planes", strides).put("dataSpace", image.getDataSpace());
    }

    private static JSONObject fillP210(Image image, byte[] lumaRow) throws Exception {
        JSONObject layout = inspectP210Layout(image);
        Image.Plane[] planes = image.getPlanes();
        ByteBuffer[] buffers = new ByteBuffer[3];
        for (int plane = 0; plane < planes.length; plane++) {
            buffers[plane] = planes[plane].getBuffer().slice().order(ByteOrder.LITTLE_ENDIAN);
        }
        for (int y = 0; y < HEIGHT; y++) {
            buffers[0].position(y * planes[0].getRowStride());
            buffers[0].put(lumaRow);
            short cb = (short) (((y & 1) == 0 ? 128 : 896) << 6);
            for (int x = 0; x < WIDTH / 2; x++) {
                buffers[1].putShort(y * planes[1].getRowStride() + x * 4, cb);
                buffers[2].putShort(y * planes[2].getRowStride() + x * 4, (short) (512 << 6));
            }
        }
        return layout;
    }

    private static void drain(MediaCodec codec, MediaMuxer muxer, Output output,
                              int targetFrames, boolean requireEos) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        while (output.frames < targetFrames || (requireEos && !output.eos)) {
            if (System.nanoTime() >= deadline) {
                throw new IllegalStateException("APV output stalled at frame " + output.frames);
            }
            int index = codec.dequeueOutputBuffer(info, 10_000);
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (output.started) throw new IllegalStateException("APV format changed twice");
                MediaFormat actual = codec.getOutputFormat();
                if (!MediaFormat.MIMETYPE_VIDEO_APV.equals(actual.getString(MediaFormat.KEY_MIME))
                        || actual.getInteger(MediaFormat.KEY_WIDTH) != WIDTH
                        || actual.getInteger(MediaFormat.KEY_HEIGHT) != HEIGHT) {
                    throw new IllegalStateException("Unexpected APV output format: " + actual);
                }
                output.format = actual.toString();
                output.track = muxer.addTrack(actual);
                muxer.start();
                output.started = true;
            } else if (index >= 0) {
                try {
                    if (info.size > 0 && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                        if (!output.started || info.presentationTimeUs <= output.lastPtsUs
                                || output.bytes + info.size > MAX_ENCODED_BYTES
                                || (info.flags & MediaCodec.BUFFER_FLAG_PARTIAL_FRAME) != 0) {
                            throw new IllegalStateException("Invalid APV output ordering or size budget");
                        }
                        ByteBuffer encoded = codec.getOutputBuffer(index);
                        if (encoded == null || info.offset < 0
                                || info.offset > encoded.capacity() - info.size) {
                            throw new IllegalStateException("Invalid APV output buffer bounds");
                        }
                        muxer.writeSampleData(output.track, encoded, info);
                        output.lastPtsUs = info.presentationTimeUs;
                        output.bytes += info.size;
                        output.frames++;
                    }
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        output.eos = true;
                        if (output.frames != FRAMES) {
                            throw new IllegalStateException("Premature APV EOS at " + output.frames);
                        }
                    }
                } finally {
                    codec.releaseOutputBuffer(index, false);
                }
            }
        }
    }
}
