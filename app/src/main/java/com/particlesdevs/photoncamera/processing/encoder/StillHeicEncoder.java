package com.particlesdevs.photoncamera.processing.encoder;

import android.graphics.Bitmap;
import android.media.Image;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.os.Build;

import com.particlesdevs.photoncamera.util.Allocator;
import com.particlesdevs.photoncamera.util.Log;

import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * HEIC item encoder for every Ultra HDR HEIC piece: the SDR base, the Ultra
 * HDR base and the gain map. All encodes are 8-bit; the platform still
 * encoder on this class of devices cannot be driven to Main10 (see the
 * bring-up notes in the repository history), so the pixel depth is fixed.
 *
 * <p>{@code androidx.heifwriter} cannot use the still-image HEIC encoder on
 * devices where {@code getVideoCapabilities()} is null for the image MIME
 * (it throws and falls back to video HEVC in 512px tiles), so this encoder
 * drives {@link MediaCodec} directly and resolves candidates from
 * {@link HeicSupport}. Only the still-image encoder
 * ({@link HeicSupport#MIME_STILL}) is used, always fed one full-size frame.
 * The codec may itself emit a tile grid (the QTI still encoder declares
 * 512px tiles plus grid dimensions in its output format, which is passed to
 * the muxer); no video-encoder or tiled-video fallback is attempted. A device
 * whose still encoder cannot encode the frame saves JPEG instead.
 *
 * <p>Sources: an ARGB_8888/software bitmap converted to YUV420 by
 * {@link Allocator#rgbaToYuv420Tile} for buffer candidates, or rendered into
 * an EGL window surface by {@link SurfaceInputRenderer}.
 *
 * <p>Muxing mirrors {@code HeifEncoder.HevcEncoderCallback}: the codec output
 * format is rewritten to the HEIC MIME with the full image dimensions before
 * {@link MediaMuxer#addTrack}. Every candidate is attempted with the full
 * format keys, a minimal key set, and finally bitrate mode, because OEM
 * encoders differ in which parts they reject at {@code MediaCodec.start()}.
 * Every failure throws so callers fall back to JPEG; a structurally invalid
 * output cannot be accepted because the container's primary ispe is checked.
 * Failures that cannot improve on retry (unsupported configuration, unusable
 * input/output) are remembered per process so later shots skip them.
 */
public final class StillHeicEncoder {

    private static final String TAG = "StillHeicEncoder";
    /** HEVC quality matching {@code ImageSaver.JPG_QUALITY} (98). */
    public static final int HEIC_QUALITY = 98;
    private static final int DEQUEUE_TIMEOUT_US = 10_000;
    /** Caps a stalled encoder at ~10 s per queue side instead of hanging the shot. */
    private static final int MAX_STALL_LOOPS = 1000;
    /** Full stack traces per failed attempt are only useful while bring-up. */
    private static final boolean DEBUG_STACKS = false;
    /** C2 reports unsupported configurations as CodecException code 1100. */
    private static final int ERROR_UNSUPPORTED = 1100;
    /** Single-frame presentation time; HeifWriter uses 132us for stills. */
    private static final long PRESENTATION_TIME_US = 132;
    /** Format key levels, most descriptive first (OEM encoders reject subsets). */
    private static final int KEYS_EXTENDED = 1;
    private static final int KEYS_MINIMAL = 0;

    private StillHeicEncoder() {}

    /**
     * Encodes one full-size 8-bit HEIC item.
     *
     * @param sdr         source (required); never recycled here
     * @param exifPayload raw {@code Exif\0\0 + TIFF} payload for the injected
     *                   Exif item, or null (pixi/colr are still written)
     * @param attachExif true for SDR items; false when a merge adds the Exif
     * @throws UnsupportedOperationException when no candidate could encode
     */
    public static void encodeToFile(Path dest, Bitmap sdr, int width, int height,
            byte[] exifPayload, boolean attachExif) throws Exception {
        encodeToFile(dest, sdr, width, height, exifPayload, attachExif, false);
    }

    /** Colour format constant COLOR_FormatYUVP010 (API 33), inlined for older SDKs. */
    static final int COLOR_P010 = 54;
    /** Bit depth written by the most recent {@link #encodeToFile} call. */
    static volatile int sLastBitDepth = 8;
    private static final int PROFILE_MAIN10 = 2;
    private static final int[] TEN_BIT_PROFILES = {2, -1, 0x1000,
            0x6000, 0x6001, 0x6002, 0x6003};
    private static volatile boolean sTenSurface;
    private static volatile int sP010Profile = PROFILE_MAIN10;
    private static final int PROFILE_MAIN10_STILL = 0x1000;
    private static volatile boolean sTenBitBroken;

    /** True when a P010-capable still encoder exists and 10-bit has not failed this process. */
    public static boolean tenBitAvailable() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || sTenBitBroken) {
            return false;
        }
        try {
            for (HeicSupport.HeicCandidate c : HeicSupport.candidates()) {
                if (supportsP010(c.codecName)) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /** Luma bit depth from the first hvcC box, or -1 when absent. */
    static int hvcLumaBitDepth(byte[] f) {
        for (int i = 4; i + 4 < f.length; i++) {
            if (f[i] == 'h' && f[i + 1] == 'v' && f[i + 2] == 'c' && f[i + 3] == 'C') {
                int o = i + 4 + 13 + 4;
                return o < f.length ? (f[o] & 7) + 8 : -1;
            }
        }
        return -1;
    }

    private static boolean supportsP010(String codecName) {
        try {
            MediaCodecInfo.CodecCapabilities caps = null;
            for (MediaCodecInfo i : new android.media.MediaCodecList(
                    android.media.MediaCodecList.ALL_CODECS).getCodecInfos()) {
                if (i.getName().equals(codecName)) {
                    caps = i.getCapabilitiesForType(HeicSupport.MIME_STILL);
                }
            }
            if (caps == null) return false;
            for (int f : caps.colorFormats) {
                if (f == COLOR_P010) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /**
     * @param allow10Bit try a Main10 / P010 encode first (SDR stills only);
     *                   falls back to the 8-bit candidates on any failure.
     */
    public static void encodeToFile(Path dest, Bitmap sdr, int width, int height,
            byte[] exifPayload, boolean attachExif, boolean allow10Bit) throws Exception {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            throw new UnsupportedOperationException("HEIC encode needs API 28+");
        }
        if (width <= 0 || height <= 0) {
            throw new IllegalArgumentException("Bad size " + width + "x" + height);
        }
        if (sdr == null || sdr.isRecycled()) {
            throw new IllegalArgumentException("Null/recycled SDR bitmap");
        }

        sLastBitDepth = 8;
        sHighQuality = nightHighQuality();
        List<HeicSupport.HeicCandidate> candidates = HeicSupport.candidates();
        if (candidates.isEmpty()) {
            throw new UnsupportedOperationException(
                    "No HEIC still encoder for " + width + "x" + height);
        }

        boolean native10 = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && sdr.getConfig() == Bitmap.Config.RGBA_1010102;
        String tenReason = !allow10Bit ? "notRequested"
                : native10 ? "no10BitEncoder" : "source8bit";
        if (allow10Bit && native10 && !sTenBitBroken) {
            for (HeicSupport.HeicCandidate base : candidates) {
                if (!supportsP010(base.codecName)) {
                    continue;
                }
                HeicSupport.HeicCandidate c10 = new HeicSupport.HeicCandidate(
                        base.codecName, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface,
                        base.hardware, base.constantQuality);
                try (BitmapPixels pixels = BitmapPixels.open(sdr)) {
                    Throwable lastErr = null;
                    boolean ok = false;
                    sTenSurface = true;
                    for (int profile : TEN_BIT_PROFILES) {
                        sP010Profile = profile;
                        try {
                            try {
                                encodeAttempt(dest, pixels, width, height, c10, exifPayload,
                                        attachExif, KEYS_EXTENDED, false);
                            } catch (Throwable e) {
                                deleteQuietly(dest);
                                encodeAttempt(dest, pixels, width, height, c10, exifPayload,
                                        attachExif, KEYS_MINIMAL, false);
                            }
                            int[] size = UltraHdrHeicContainer.primarySize(dest);
                            if (size[0] != width || size[1] != height) {
                                throw new IllegalStateException("10-bit dims " + size[0] + "x" + size[1]);
                            }
                            int real = hvcLumaBitDepth(Files.readAllBytes(dest));
                            if (real != 10) {
                                throw new IllegalStateException("encoder emitted " + real
                                        + "-bit hvcC despite 10-bit request");
                            }
                            sLastBitDepth = 10;
                            Log.i(TAG, "HEIC format bitDepth=10 colorFormat=" + COLOR_P010
                                    + " profile=" + (profile < 0 ? "default" : "0x" + Integer.toHexString(profile))
                                    + " precision=native codec=" + base.codecName + " reason=ok");
                            ok = true;
                            break;
                        } catch (Throwable e) {
                            lastErr = e;
                            deleteQuietly(dest);
                            Log.w(TAG, "10-bit profile " + profile + " rejected: "
                                    + Log.getStackTraceString(e));
                        }
                    }
                    sTenSurface = false;
                    if (ok) {
                        return;
                    }
                    throw new IllegalStateException("all 10-bit profiles failed", lastErr);
                } catch (Throwable e) {
                    sTenSurface = false;
                    deleteQuietly(dest);
                    tenReason = "tenBitFailed:" + describe(e);
                    sTenBitBroken = true;
                    Log.w(TAG, "10-bit HEIC failed, falling back to 8-bit: " + tenReason);
                }
                break;
            }
        }
        if (native10 && sdr.getConfig() == Bitmap.Config.RGBA_1010102) {
            Bitmap s8 = sdr.copy(Bitmap.Config.ARGB_8888, false);
            if (s8 == null) {
                throw new IllegalStateException("10-bit to 8-bit fallback copy failed");
            }
            try {
                encodeToFile(dest, s8, width, height, exifPayload, attachExif, false);
            } finally {
                s8.recycle();
            }
            return;
        }
        Log.i(TAG, "HEIC format bitDepth=8 precision=8-promoted-skipped colorFormat=yuv420 profile=default reason=" + tenReason);

        Throwable last = null;
        for (HeicSupport.HeicCandidate candidate : candidates) {
            if (sUnsupportedCandidates.contains(candidateKey(candidate))) {
                Log.i(TAG, "skipping known-unsupported " + candidate);
                continue;
            }
            boolean muxed = false;
            try {
                encodeWithCandidate(dest, sdr, width, height, candidate, exifPayload,
                        attachExif);
                muxed = true;
                // Structural acceptance: the muxed container must declare the
                // full image as its primary.
                int[] size = UltraHdrHeicContainer.primarySize(dest);
                if (size[0] != width || size[1] != height) {
                    throw new IllegalStateException("Encoded HEIC dimensions "
                            + size[0] + "x" + size[1] + " != " + width + "x" + height);
                }
                Log.d(TAG, "HEIC written via " + candidate + " (" + width + "x"
                        + height + ", 8-bit)");
                return;
            } catch (Throwable e) {
                last = e;
                if (muxed) {
                    // The codec "encoded" but produced an unusable container
                    // (e.g. buffer input silently drops all samples):
                    // permanent for this encoder+format, don't retry it on
                    // every shot.
                    markUnsupported(candidate);
                }
                Log.e(TAG, "HEIC candidate failed (" + candidate + "): "
                        + (DEBUG_STACKS ? describeVerbose(e) : describe(e)));
                deleteQuietly(dest);
            }
        }
        throw new UnsupportedOperationException(
                "All HEIC candidates failed for " + width + "x" + height, last);
    }

    private static void encodeWithCandidate(Path dest, Bitmap sdr, int width, int height,
            HeicSupport.HeicCandidate c, byte[] exifPayload, boolean attachExif)
            throws Exception {
        try (BitmapPixels pixels = BitmapPixels.open(sdr)) {
            encode8Bit(dest, pixels, width, height, c, exifPayload, attachExif);
        }
    }

    /**
     * 8-bit sequence: the extended key set, a minimal set, and finally bitrate
     * mode, because OEM encoders differ in which parts they reject.
     */
    private static void encode8Bit(Path dest, BitmapPixels pixels, int width, int height,
            HeicSupport.HeicCandidate c, byte[] exifPayload, boolean attachExif)
            throws Exception {
        Exception firstFailure = null;
        try {
            encodeAttempt(dest, pixels, width, height, c, exifPayload, attachExif,
                    KEYS_EXTENDED, true);
            return;
        } catch (Throwable e) {
            firstFailure = asException(e);
            Log.w(TAG, "Attempt failed (extended cq, " + c + "): " + describe(e));
            deleteQuietly(dest);
        }
        try {
            encodeAttempt(dest, pixels, width, height, c, exifPayload, attachExif,
                    KEYS_MINIMAL, true);
            return;
        } catch (Throwable e) {
            Log.w(TAG, "Attempt failed (minimal cq, " + c + "): " + describe(e));
            deleteQuietly(dest);
        }
        try {
            encodeAttempt(dest, pixels, width, height, c, exifPayload, attachExif,
                    KEYS_MINIMAL, false);
        } catch (Throwable e) {
            if (permanentFailure(firstFailure) || permanentFailure(e)) {
                markUnsupported(c);
            }
            throw new IllegalStateException("All formats failed for " + c
                    + " (first: " + describe(firstFailure) + ")", e);
        }
    }

    private static final java.util.Set<String> sUnsupportedCandidates =
            java.util.Collections.synchronizedSet(new java.util.HashSet<>());

    private static String candidateKey(HeicSupport.HeicCandidate c) {
        return c.codecName + "|" + c.colorFormat;
    }

    private static void markUnsupported(HeicSupport.HeicCandidate c) {
        if (sUnsupportedCandidates.add(candidateKey(c))) {
            Log.w(TAG, "Marked unsupported for this process: " + c);
        }
    }

    /**
     * True when retrying this failure cannot plausibly succeed: a rejected
     * configuration, unusable input, or an encoder that produced no output.
     */
    private static boolean permanentFailure(Throwable t) {
        if (t instanceof UnusableOutput
                || t instanceof IllegalArgumentException
                || t instanceof UnsupportedOperationException) {
            return true;
        }
        return t instanceof MediaCodec.CodecException
                && ((MediaCodec.CodecException) t).getErrorCode() == ERROR_UNSUPPORTED;
    }

    /** The encoder started but could not produce a usable stream. */
    private static final class UnusableOutput extends IllegalStateException {
        UnusableOutput(String message) {
            super(message);
        }
    }

    private static Exception asException(Throwable t) {
        return t instanceof Exception ? (Exception) t : new Exception(t);
    }

    private static void deleteQuietly(Path dest) {
        try {
            Files.deleteIfExists(dest);
        } catch (Exception ignored) {
        }
    }

    private static void encodeAttempt(Path dest, BitmapPixels pixels, int width, int height,
            HeicSupport.HeicCandidate c, byte[] exifPayload, boolean attachExif,
            int keys, boolean allowCq) throws Exception {
        if (c.colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface) {
            encodeSurfaceAttempt(dest, pixels, width, height, c,
                    exifPayload, attachExif, keys, allowCq);
            return;
        }

        MediaCodec codec = null;
        MediaMuxer muxer = null;
        MuxState state = null;
        boolean muxerStopped = false;
        boolean finished = false;
        try {
            codec = MediaCodec.createByCodecName(c.codecName);
            MediaFormat format = buildFormat(codec, c, width, height, keys, allowCq);
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            codec.start();
            Log.d(TAG, "Codec started: " + c + " " + width + "x" + height
                    + " keys=" + keysName(keys)
                    + (allowCq ? " cq" : " bitrate"));

            muxer = new MediaMuxer(dest.toAbsolutePath().toString(),
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_HEIF);
            state = new MuxState();
            state.muxer = muxer;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inputDone = false;
            int stalls = 0;
            // Interleave feeding and draining: hardware encoders may hold
            // input buffers until their outputs are consumed.
            while (!state.outputDone) {
                boolean progressed = false;
                if (!inputDone) {
                    int inIndex = codec.dequeueInputBuffer(DEQUEUE_TIMEOUT_US);
                    if (inIndex >= 0) {
                        queueFrame(codec, pixels, width, height, inIndex, c.colorFormat == COLOR_P010);
                        inputDone = true;
                        progressed = true;
                    }
                }
                int outIndex = codec.dequeueOutputBuffer(info, DEQUEUE_TIMEOUT_US);
                if (handleOutput(codec, info, outIndex, state, width, height, c)) {
                    progressed = true;
                }
                if (!progressed) {
                    if (++stalls > MAX_STALL_LOOPS) {
                        throw new UnusableOutput("Encoder stalled (input queued="
                                + inputDone + ")");
                    }
                } else {
                    stalls = 0;
                }
            }
            requireTrack(state);
            muxer.stop();
            muxerStopped = true;
            if (attachExif) {
                injectMetadata(dest, exifPayload, width, height,
                        c.colorFormat == COLOR_P010 || sTenSurface ? 10 : 8);
            }
            finished = true;
            Log.d(TAG, "Muxed 1 frame(s): " + (Files.size(dest) / 1024) + " KB");
        } finally {
            if (muxer != null) {
                if (state != null && state.started && !muxerStopped) {
                    try {
                        muxer.stop();
                    } catch (Exception ignored) {
                    }
                }
                try {
                    muxer.release();
                } catch (Exception ignored) {
                }
            }
            if (codec != null) {
                try {
                    codec.stop();
                } catch (Exception ignored) {
                }
                try {
                    codec.release();
                } catch (Exception ignored) {
                }
            }
            if (!finished) {
                deleteQuietly(dest);
            }
        }
    }

    /** Muxer/output state for the encode loops. */
    private static final class MuxState {
        MediaMuxer muxer;
        int track = -1;
        boolean started;
        boolean outputDone;
    }

    /**
     * Handles one {@code dequeueOutputBuffer} result. Returns false when the
     * result was TRY_AGAIN (nothing processed).
     */
    private static boolean handleOutput(MediaCodec codec, MediaCodec.BufferInfo info,
            int outIndex, MuxState s, int width, int height,
            HeicSupport.HeicCandidate c) throws Exception {
        if (outIndex == MediaCodec.INFO_TRY_AGAIN_LATER) {
            return false;
        }
        if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
            if (s.started) {
                throw new IllegalStateException("Encoder format changed twice");
            }
            MediaFormat outFormat = codec.getOutputFormat();
            Log.d(TAG, "Output format: " + outFormat);
            rewriteTrackFormat(outFormat, width, height);
            s.track = s.muxer.addTrack(outFormat);
            s.muxer.start();
            s.started = true;
            Log.d(TAG, "Track added (8-bit"
                    + (c.colorFormat == MediaCodecInfo.CodecCapabilities
                            .COLOR_FormatSurface ? ", surface)" : ", buffer)"));
            return true;
        }
        if (outIndex >= 0) {
            ByteBuffer out = codec.getOutputBuffer(outIndex);
            if (out != null && info.size > 0
                    && (info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                if (!s.started) {
                    throw new IllegalStateException("Sample before output format");
                }
                out.position(info.offset);
                out.limit(info.offset + info.size);
                s.muxer.writeSampleData(s.track, out, info);
            }
            codec.releaseOutputBuffer(outIndex, false);
            if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                s.outputDone = true;
            }
            return true;
        }
        return true;
    }

    private static void requireTrack(MuxState state) {
        if (!state.started) {
            throw new UnusableOutput("Encoder produced no HEIF track");
        }
    }

    /**
     * Encodes through an EGL input surface with the bitmap's pixels (the
     * encoder does the YCbCr conversion). Surface passthrough is the only
     * accepted input for some hardware encoders.
     */
    private static void encodeSurfaceAttempt(Path dest, BitmapPixels pixels,
            int width, int height, HeicSupport.HeicCandidate c,
            byte[] exifPayload, boolean attachExif, int keys, boolean allowCq)
            throws Exception {
        MediaCodec codec = null;
        MediaMuxer muxer = null;
        android.view.Surface inputSurface = null;
        SurfaceInputRenderer renderer = null;
        boolean muxerStopped = false;
        boolean finished = false;
        try {
            codec = MediaCodec.createByCodecName(c.codecName);
            MediaFormat format = buildFormat(codec, c, width, height, keys, allowCq);
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            inputSurface = codec.createInputSurface();
            codec.start();
            Log.d(TAG, "Surface codec started: " + c + " " + width + "x" + height
                    + " keys=" + keysName(keys)
                    + (allowCq ? " cq" : " bitrate"));
            renderer = new SurfaceInputRenderer();
            renderer.connect(inputSurface, sTenSurface);

            muxer = new MediaMuxer(dest.toAbsolutePath().toString(),
                    MediaMuxer.OutputFormat.MUXER_OUTPUT_HEIF);
            MuxState state = new MuxState();
            state.muxer = muxer;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            long ptsNs = PRESENTATION_TIME_US * 1000L;
            renderer.renderRgba(pixels.rgba, width, height, ptsNs);
            renderer.release();
            renderer = null;
            codec.signalEndOfInputStream();
            Log.d(TAG, "Rendered frame, draining");

            int stalls = 0;
            while (!state.outputDone) {
                int outIndex = codec.dequeueOutputBuffer(info, DEQUEUE_TIMEOUT_US);
                if (!handleOutput(codec, info, outIndex, state, width, height, c)) {
                    if (++stalls > MAX_STALL_LOOPS) {
                        throw new UnusableOutput("Encoder stalled (surface)");
                    }
                } else {
                    stalls = 0;
                }
            }
            requireTrack(state);
            muxer.stop();
            muxerStopped = true;
            if (attachExif) {
                injectMetadata(dest, exifPayload, width, height, c.colorFormat == COLOR_P010 ? 10 : 8);
            }
            finished = true;
            Log.d(TAG, "Muxed 1 frame(s): " + (Files.size(dest) / 1024) + " KB");
        } finally {
            if (renderer != null) {
                renderer.release();
            }
            if (inputSurface != null) {
                try {
                    inputSurface.release();
                } catch (Exception ignored) {
                }
            }
            if (muxer != null) {
                if (!muxerStopped) {
                    try {
                        muxer.stop();
                    } catch (Exception ignored) {
                    }
                }
                try {
                    muxer.release();
                } catch (Exception ignored) {
                }
            }
            if (codec != null) {
                try {
                    codec.stop();
                } catch (Exception ignored) {
                }
                try {
                    codec.release();
                } catch (Exception ignored) {
                }
            }
            if (!finished) {
                deleteQuietly(dest);
            }
        }
    }

    /** Fills and queues the single full-size YUV420 frame, EOS. */
    private static void queueFrame(MediaCodec codec, BitmapPixels pixels, int width,
            int height, int inIndex, boolean tenBit) throws Exception {
        if (tenBit) {
            fillP010(codec, pixels.rgba, width, height, inIndex);
            return;
        }
        fillYuv420(codec, pixels.rgba, width, height, inIndex,
                MediaCodec.BUFFER_FLAG_END_OF_STREAM);
    }

    /** BT.709 full-range packed RGBA1010102 -> P010 (10 bits in the high bits of each 16-bit word). */
    private static void fillP010(MediaCodec codec, ByteBuffer src, int width, int height,
            int inIndex) {
        Image image = codec.getInputImage(inIndex);
        if (image == null) {
            throw new UnsupportedOperationException("No encoder input image");
        }
        Image.Plane[] pl = image.getPlanes();
        ByteBuffer yb = pl[0].getBuffer().order(java.nio.ByteOrder.LITTLE_ENDIAN);
        ByteBuffer cb = pl[1].getBuffer().order(java.nio.ByteOrder.LITTLE_ENDIAN);
        ByteBuffer rb = pl.length > 2 ? pl[2].getBuffer().order(java.nio.ByteOrder.LITTLE_ENDIAN) : null;
        int ys = pl[0].getRowStride(), yp = pl[0].getPixelStride();
        int cs = pl[1].getRowStride(), cp = pl[1].getPixelStride();
        int rs = pl.length > 2 ? pl[2].getRowStride() : cs, rp = pl.length > 2 ? pl[2].getPixelStride() : cp;
        boolean interleaved = rb == null || rb == cb;
        ByteBuffer s = src.duplicate().order(java.nio.ByteOrder.LITTLE_ENDIAN);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int v = s.getInt((y * width + x) * 4);
                yb.putShort(y * ys + x * yp, (short) (p010Y(v & 1023, (v >> 10) & 1023,
                        (v >> 20) & 1023) << 6));
            }
        }
        for (int y = 0; y < height / 2; y++) {
            for (int x = 0; x < width / 2; x++) {
                int r = 0, g = 0, b = 0;
                for (int d = 0; d < 4; d++) {
                    int v = s.getInt(((2 * y + (d >> 1)) * width + 2 * x + (d & 1)) * 4);
                    r += v & 1023;
                    g += (v >> 10) & 1023;
                    b += (v >> 20) & 1023;
                }
                int[] uv = p010UV(r / 4, g / 4, b / 4);
                cb.putShort(y * cs + x * cp, (short) (uv[0] << 6));
                if (interleaved) {
                    cb.putShort(y * cs + x * cp + 2, (short) (uv[1] << 6));
                } else {
                    rb.putShort(y * rs + x * rp, (short) (uv[1] << 6));
                }
            }
        }
        ByteBuffer in = codec.getInputBuffer(inIndex);
        int size = in != null ? in.capacity() : width * height * 3;
        codec.queueInputBuffer(inIndex, 0, size, PRESENTATION_TIME_US,
                MediaCodec.BUFFER_FLAG_END_OF_STREAM);
    }

    /** 10-bit full-range BT.709 luma from 10-bit RGB (0..1023). */
    static int p010Y(int r, int g, int b) {
        return (int) Math.max(0, Math.min(1023, Math.round(0.2126 * r + 0.7152 * g + 0.0722 * b)));
    }

    /** 10-bit full-range BT.709 {Cb, Cr} from 10-bit RGB. */
    static int[] p010UV(int r, int g, int b) {
        double y = 0.2126 * r + 0.7152 * g + 0.0722 * b;
        return new int[]{(int) Math.max(0, Math.min(1023, Math.round((b - y) / 1.8556 + 512.0))),
                (int) Math.max(0, Math.min(1023, Math.round((r - y) / 1.5748 + 512.0)))};
    }

    private static void fillYuv420(MediaCodec codec, ByteBuffer rgba, int width, int height,
            int inIndex, int flags) {
        Image image = codec.getInputImage(inIndex);
        if (image == null) {
            throw new UnsupportedOperationException("No encoder input image");
        }
        Image.Plane[] planes = image.getPlanes();
        if (planes.length < 3) {
            throw new UnsupportedOperationException("Encoder input image has "
                    + planes.length + " planes");
        }
        Allocator.rgbaToYuv420Tile(rgba, width, height, 0, 0, width, height,
                planes[0].getBuffer(), planes[0].getRowStride(),
                planes[0].getPixelStride(),
                planes[1].getBuffer(), planes[1].getRowStride(),
                planes[1].getPixelStride(),
                planes[2].getBuffer(), planes[2].getRowStride(),
                planes[2].getPixelStride());
        ByteBuffer in = codec.getInputBuffer(inIndex);
        int size = in != null ? in.capacity() : (int) ((long) width * height * 3 / 2);
        codec.queueInputBuffer(inIndex, 0, size, PRESENTATION_TIME_US, flags);
    }

    private static volatile boolean sHighQuality;
    /** Night stills under the experimental tuning: bitrate mode with a much larger budget (CQ was starving shadows). */
    static final double HIGH_QUALITY_RATIO = 0.6;

    private static boolean nightHighQuality() {
        try {
            return com.particlesdevs.photoncamera.app.PhotonCamera.getSettings().selectedMode
                    == com.particlesdevs.photoncamera.api.CameraMode.NIGHT
                    && com.particlesdevs.photoncamera.processing.parameters.NightHandheldPolicy.experimental();
        } catch (Throwable t) {
            return false;
        }
    }

    private static MediaFormat buildFormat(MediaCodec codec, HeicSupport.HeicCandidate c,
            int width, int height, int keys, boolean allowCq) {
        MediaFormat format = MediaFormat.createVideoFormat(
                HeicSupport.MIME_STILL, width, height);
        format.setInteger(MediaFormat.KEY_COLOR_FORMAT, c.colorFormat);
        format.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 0);
        format.setInteger(MediaFormat.KEY_FRAME_RATE, 1);
        if (c.colorFormat == COLOR_P010 || sTenSurface) {
            if (sP010Profile >= 0) {
                format.setInteger(MediaFormat.KEY_PROFILE, sP010Profile);
            }
            format.setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709);
            format.setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_FULL);
            format.setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO);
        }

        // The platform HEIC quality recipe over the FULL image:
        // bitrate = w*h*1.5*8*maxCompressRatio(0.25)*quality/100.
        double quality = HEIC_QUALITY / 100.0;
        int bitrate = (int) (width * (double) height * 1.5 * 8
                * (sHighQuality ? HIGH_QUALITY_RATIO : 0.25) * quality);
        MediaCodecInfo.CodecCapabilities caps;
        try {
            caps = codec.getCodecInfo().getCapabilitiesForType(HeicSupport.MIME_STILL);
        } catch (Exception e) {
            caps = null;
        }
        MediaCodecInfo.VideoCapabilities video =
                caps == null ? null : caps.getVideoCapabilities();
        if (video != null) {
            try {
                bitrate = video.getBitrateRange().clamp(bitrate);
            } catch (Exception ignored) {
            }
        }

        if (keys == KEYS_EXTENDED) {
            // SDR display output: full-range BT.709. Required for correctness
            // on the converted YUV paths, where this encoder produces the YCbCr
            // conversion.
            format.setInteger(MediaFormat.KEY_OPERATING_RATE, 30);
            format.setInteger(MediaFormat.KEY_COLOR_STANDARD,
                    MediaFormat.COLOR_STANDARD_BT709);
            format.setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_FULL);
            format.setInteger(MediaFormat.KEY_COLOR_TRANSFER,
                    MediaFormat.COLOR_TRANSFER_SDR_VIDEO);
        }

        MediaCodecInfo.EncoderCapabilities enc =
                caps == null ? null : caps.getEncoderCapabilities();
        boolean cq = allowCq && !sHighQuality && enc != null && enc.isBitrateModeSupported(
                MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CQ);
        if (cq) {
            try {
                android.util.Range<Integer> qr = enc.getQualityRange();
                int q = (int) (qr.getLower()
                        + (qr.getUpper() - qr.getLower()) * quality);
                format.setInteger(MediaFormat.KEY_BITRATE_MODE,
                        MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CQ);
                format.setInteger(MediaFormat.KEY_QUALITY, q);
                Log.i(TAG, "HEIC format codec=" + c.codecName + " mode=CQ quality=" + q + " range=" + qr);
                return format;
            } catch (Exception e) {
                Log.e(TAG, "CQ mode setup failed, using bitrate: "
                        + Log.getStackTraceString(e));
            }
        }
        if (enc != null && enc.isBitrateModeSupported(
                MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR)) {
            format.setInteger(MediaFormat.KEY_BITRATE_MODE,
                    MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_CBR);
        } else {
            format.setInteger(MediaFormat.KEY_BITRATE_MODE,
                    MediaCodecInfo.EncoderCapabilities.BITRATE_MODE_VBR);
        }
        format.setInteger(MediaFormat.KEY_BIT_RATE, bitrate);
        Log.i(TAG, "HEIC format codec=" + c.codecName + " mode="
                + format.getInteger(MediaFormat.KEY_BITRATE_MODE) + " bitrate=" + bitrate
                + " highQuality=" + sHighQuality);
        return format;
    }

    /**
     * Turns the codec's output format into the HEIC track format
     * MediaMuxer/MPEG4Writer needs: HEIC mime, full image dimensions, and the
     * "is-default" flag (mirrors HeifEncoder's output-format callback).
     */
    private static void rewriteTrackFormat(MediaFormat fmt, int width, int height) {
        fmt.setString(MediaFormat.KEY_MIME, HeicSupport.MIME_STILL);
        fmt.setInteger(MediaFormat.KEY_WIDTH, width);
        fmt.setInteger(MediaFormat.KEY_HEIGHT, height);
        // MPEG4Writer marks the primary image from "is-default"; without it
        // the HEIC would have no primary item.
        fmt.setInteger("is-default", 1);
        // The still encoder is grid-native: it declares tile-width/height and
        // grid-cols/rows in this output format and emits one sample per tile.
        // Those keys must reach MPEG4Writer, which assembles the grid; removing
        // them makes it drop every tile ("encoded 0 frames") and the merged
        // file carries no image payload.
    }

    /**
     * Adds the Exif item (when a payload exists) plus an 8-bit {@code pixi} and
     * a full-range BT.709 SDR {@code colr} to the primary item. A failure
     * (unparseable container, structural mismatch) logs and leaves the file
     * without the metadata rather than losing the image.
     */
    private static void injectMetadata(Path dest, byte[] exifPayload,
            int width, int height, int bitDepth) {
        try {
            byte[] muxed = Files.readAllBytes(dest);
            byte[] tagged = UltraHdrHeicContainer.injectExif(muxed, exifPayload, bitDepth);
            int[] size = UltraHdrHeicContainer.primarySize(tagged);
            if (size[0] != width || size[1] != height) {
                throw new IllegalStateException("Metadata-injected HEIC dimensions "
                        + size[0] + "x" + size[1] + " != " + width + "x" + height);
            }
            Files.write(dest, tagged);
        } catch (Exception e) {
            Log.e(TAG, "HEIC metadata injection failed, keeping the image: "
                    + Log.getStackTraceString(e));
        }
    }

    private static String keysName(int keys) {
        return keys == KEYS_EXTENDED ? "extended" : "minimal";
    }

    /** One-line description of any Throwable (Errors included). */
    private static String describe(Throwable t) {
        if (t == null) {
            return "none";
        }
        if (t instanceof MediaCodec.CodecException) {
            MediaCodec.CodecException ce = (MediaCodec.CodecException) t;
            return "CodecException code=" + ce.getErrorCode()
                    + " transient=" + ce.isTransient()
                    + " recoverable=" + ce.isRecoverable()
                    + " diag=" + ce.getDiagnosticInfo()
                    + " msg=" + ce.getMessage();
        }
        String message = t.getMessage();
        return t.getClass().getSimpleName() + (message == null ? "" : ": " + message);
    }

    /** Full stack of any Throwable; enable with {@link #DEBUG_STACKS}. */
    private static String describeVerbose(Throwable t) {
        java.io.StringWriter sw = new java.io.StringWriter();
        t.printStackTrace(new java.io.PrintWriter(sw));
        return sw.toString();
    }

    /**
     * Tightly packed RGBA8888 view of a bitmap. Prefers a zero-copy lock via
     * {@link Allocator#wrapBitmap}; falls back to a software copy plus
     * {@code copyPixelsToBuffer} for hardware or padded bitmaps.
     */
    private static final class BitmapPixels implements AutoCloseable {
        final ByteBuffer rgba;
        private final Bitmap locked;
        private final ByteBuffer owned;
        private final Bitmap softwareCopy;

        private BitmapPixels(ByteBuffer rgba, Bitmap locked, ByteBuffer owned,
                Bitmap softwareCopy) {
            this.rgba = rgba;
            this.locked = locked;
            this.owned = owned;
            this.softwareCopy = softwareCopy;
        }

        static BitmapPixels open(Bitmap bitmap) {
            long need = (long) bitmap.getWidth() * bitmap.getHeight() * 4;
            ByteBuffer wrapped = Allocator.wrapBitmap(bitmap);
            if (wrapped != null && wrapped.capacity() >= need) {
                wrapped.position(0);
                return new BitmapPixels(wrapped, bitmap, null, null);
            }
            Bitmap soft = bitmap;
            Bitmap copy = null;
            if (bitmap.getConfig() == null) {
                // Hardware bitmap: materialize a software copy first.
                copy = bitmap.copy(Bitmap.Config.ARGB_8888, false);
                soft = copy;
            }
            if (soft == null) {
                throw new UnsupportedOperationException("Cannot read bitmap pixels");
            }
            ByteBuffer owned = Allocator.allocate(
                    (int) ((long) soft.getWidth() * soft.getHeight() * 4));
            if (owned == null) {
                if (copy != null) {
                    copy.recycle();
                }
                throw new UnsupportedOperationException("No pixel buffer");
            }
            soft.copyPixelsToBuffer(owned);
            owned.position(0);
            return new BitmapPixels(owned, null, owned, copy);
        }

        @Override
        public void close() {
            if (locked != null) {
                try {
                    Allocator.unlockBitmap(locked);
                } catch (Exception ignored) {
                }
            }
            if (owned != null) {
                Allocator.free(owned);
            }
            if (softwareCopy != null) {
                softwareCopy.recycle();
            }
        }
    }
}
