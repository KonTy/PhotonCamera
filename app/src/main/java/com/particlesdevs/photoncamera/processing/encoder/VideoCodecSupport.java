package com.particlesdevs.photoncamera.processing.encoder;

import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.PersistableBundle;

import androidx.annotation.RequiresApi;

import com.particlesdevs.photoncamera.util.Log;

import java.util.HashMap;
import java.util.Map;

/**
 * Capability probes for the video recording path ({@code video/avc} and
 * {@code video/hevc}).
 *
 * <p>Results are cached per process; each query walks the full codec list at
 * most once. HDR video additionally needs a 10-bit HEVC encoder (Main10);
 * the Camera2 10-bit {@code DynamicRangeProfiles} check happens at record
 * time with graceful SDR fallback, so this class reports encoder-side
 * support only.
 */
public final class VideoCodecSupport {
    private static final String TAG = "VideoCodecSupport";

    private static volatile Boolean sHasAvc;
    private static volatile Boolean sHasHevc;
    private static volatile Boolean sHasHevcMain10;

    private VideoCodecSupport() {}

    public static final String EIGHT_K_OUTPUT = "7680x4320";
    public static final String FORCED_EIGHT_K_OUTPUT = "7680x4320-forced-50";

    /** Largest edge the C2 video encoders accept; a 10240 APV encode hung, so larger sizes never reach them. */
    public static final int ENCODER_MAX_EDGE = 8192;

    /** Clamps an unsupported stored resolution (e.g. 10240x5760) to 8K instead of letting the encoder hang. */
    public static String clampVideoResolution(String resolution) {
        if (resolution == null || FORCED_EIGHT_K_OUTPUT.equals(resolution)) return resolution;
        // The original scope picker saved the larger 21:9 sibling by mistake.
        if ("3840x1644".equals(resolution)) return "3840x1608";
        try {
            String[] wh = resolution.trim().split("x");
            int w = Integer.parseInt(wh[0].trim()), h = Integer.parseInt(wh[1].trim());
            if (w > ENCODER_MAX_EDGE || h > ENCODER_MAX_EDGE) return EIGHT_K_OUTPUT;
        } catch (RuntimeException ignored) {
        }
        return resolution;
    }

    public static boolean isEightKOutput(String resolution) {
        return EIGHT_K_OUTPUT.equals(resolution) || FORCED_EIGHT_K_OUTPUT.equals(resolution);
    }

    public static void requireEightKSettings(boolean hevc, boolean hdr, int fpsMode,
                                             int sessionType, int bitrateMbps) {
        if (!matchesEightKSettings(hevc, hdr, fpsMode, sessionType, bitrateMbps)) {
            throw new IllegalArgumentException(
                    "8K output requires HEVC, SDR, a regular session, " + VideoProfile.current().hevcRates()
                            + " fps and " + EightKResolver.MIN_MBPS + "-" + EightKResolver.MAX_MBPS + " Mbit/s");
        }
    }

    /** Fixed 8K rates the regular HEVC path may request: 24, 30, 60, 25 (VideoModeSupport modes 1, 2, 3, 8). */
    public static boolean isEightKFpsMode(int fpsMode) {
        return fpsMode > 0 && fpsMode < VideoModeSupport.modeCount()
                && VideoProfile.current().hevcRates().contains(VideoModeSupport.fpsForMode(fpsMode));
    }

    /** Advertised limits are soft at 8K: take the hardware HEVC encoder's highest Main level without a size/rate check. */
    public static SurfaceEncoder lenientEightKHevcEncoder() {
        MediaCodecList codecs = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
        for (MediaCodecInfo info : codecs.getCodecInfos()) {
            if (!info.isEncoder() || !info.isHardwareAccelerated()
                    || !"c2.qti.hevc.encoder".equals(info.getName())) continue;
            int level = -1;
            for (MediaCodecInfo.CodecProfileLevel pl
                    : info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_HEVC).profileLevels) {
                if (pl.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain && pl.level > level) level = pl.level;
            }
            if (level > 0) return new SurfaceEncoder(info.getName(), level, true);
        }
        throw new IllegalArgumentException("No hardware HEVC encoder for 8K");
    }

    public static boolean matchesEightKSettings(boolean hevc, boolean hdr, int fpsMode,
                                                int sessionType, int bitrateMbps) {
        return hevc && !hdr && isEightKFpsMode(fpsMode) && sessionType == 0
                && bitrateMbps >= EightKResolver.MIN_MBPS && bitrateMbps <= EightKResolver.MAX_MBPS;
    }

    /** Encoder admission only: MediaRecorder chooses its encoder; the camera session is unproved. */
    public static final class SurfaceEncoder {
        public final String name;
        public final int level;
        public final boolean sizeOverrideUsed;

        private SurfaceEncoder(String name, int level, boolean sizeOverrideUsed) {
            this.name = name;
            this.level = level;
            this.sizeOverrideUsed = sizeOverrideUsed;
        }
    }

    public static SurfaceEncoder requireHevcMainSurfaceEncoder(
            int width, int height, int fps, int bitrate) {
        MediaCodecList codecs = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
        return requireHevcMainSurfaceEncoder(codecs.getCodecInfos(), width, height, fps, bitrate, false);
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    public static SurfaceEncoder requireForcedEightKSurfaceEncoder(
            int width, int height, int fps, int bitrate) {
        if (width != 7680 || height != 4320 || fps != 30 || bitrate != 50_000_000) {
            throw new IllegalArgumentException(
                    "Experimental forced 8K requires exactly 7680x4320, 30 fps and selected 50 Mbit/s");
        }
        MediaCodecList codecs = new MediaCodecList(MediaCodecList.REGULAR_CODECS);
        for (MediaCodecInfo info : codecs.getCodecInfos()) {
            if ("c2.qti.hevc.encoder".equals(info.getName())
                    && info.isEncoder() && info.isHardwareAccelerated()) {
                return requireHevcMainSurfaceEncoder(
                        new MediaCodecInfo[]{info}, width, height, fps, bitrate, true);
            }
        }
        throw new IllegalArgumentException("Forced 8K requires regular hardware c2.qti.hevc.encoder");
    }

    private static SurfaceEncoder requireHevcMainSurfaceEncoder(
            MediaCodecInfo[] infos, int width, int height, int fps, int bitrate,
            boolean forceResolution) {
        for (MediaCodecInfo info : infos) {
            if (!info.isEncoder()) continue;
            boolean hevc = false;
            for (String type : info.getSupportedTypes()) {
                if (MediaFormat.MIMETYPE_VIDEO_HEVC.equalsIgnoreCase(type)) hevc = true;
            }
            if (!hevc) continue;
            try {
                MediaCodecInfo.CodecCapabilities caps =
                        info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_HEVC);
                boolean surface = false;
                for (int color : caps.colorFormats) {
                    if (color == MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface) surface = true;
                }
                MediaCodecInfo.VideoCapabilities video = caps.getVideoCapabilities();
                if (!surface || video == null || !video.getBitrateRange().contains(bitrate)) {
                    Log.d(TAG, "HEVC admission " + info.getName() + " rejected: surface=" + surface
                            + " bitrateRange=" + (video == null ? null : video.getBitrateRange())
                            + " requested=" + bitrate);
                    continue;
                }
                boolean sizeRateSupported = video.areSizeAndRateSupported(width, height, fps);
                Log.d(TAG, "HEVC admission " + info.getName() + " sizeRate=" + sizeRateSupported
                        + " bitrateRange=" + video.getBitrateRange() + " requested=" + bitrate);
                boolean forcingSize = forceResolution && !sizeRateSupported;
                if (!sizeRateSupported && !forcingSize) continue;
                if (forceResolution) {
                    int widthAlignment = video.getWidthAlignment();
                    int heightAlignment = video.getHeightAlignment();
                    if (!video.getSupportedWidths().contains(width)
                            || !video.getSupportedHeights().contains(height)
                            || widthAlignment <= 0 || heightAlignment <= 0
                            || width % widthAlignment != 0 || height % heightAlignment != 0
                            || !video.getSupportedFrameRates().contains(fps)
                            || (forcingSize && video.isSizeSupported(width, height))) continue;
                }
                MediaFormat format = MediaFormat.createVideoFormat(
                        MediaFormat.MIMETYPE_VIDEO_HEVC, width, height);
                format.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                        MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
                format.setInteger(MediaFormat.KEY_PROFILE,
                        MediaCodecInfo.CodecProfileLevel.HEVCProfileMain);
                format.setInteger(MediaFormat.KEY_FRAME_RATE, fps);
                format.setInteger(MediaFormat.KEY_BIT_RATE, bitrate);
                int selectedLevel = Integer.MAX_VALUE;
                for (MediaCodecInfo.CodecProfileLevel profile : caps.profileLevels) {
                    if (profile.profile != MediaCodecInfo.CodecProfileLevel.HEVCProfileMain) continue;
                    MediaCodecInfo.CodecCapabilities levelCaps =
                            MediaCodecInfo.CodecCapabilities.createFromProfileLevel(
                                    MediaFormat.MIMETYPE_VIDEO_HEVC, profile.profile, profile.level);
                    MediaCodecInfo.VideoCapabilities levelVideo = levelCaps == null
                            ? null : levelCaps.getVideoCapabilities();
                    if (levelVideo == null
                            || !levelVideo.areSizeAndRateSupported(width, height, fps)
                            || !levelVideo.getBitrateRange().contains(bitrate)) continue;
                    format.setInteger(MediaFormat.KEY_LEVEL, profile.level);
                    boolean formatSupported = caps.isFormatSupported(format);
                    Log.d(TAG, "HEVC admission level=" + profile.level + " formatSupported="
                            + formatSupported + " levelBitrate=" + levelVideo.getBitrateRange());
                    if (forcingSize) {
                        if (formatSupported) continue;
                        // Keep every non-dimension key: only the known size rejection may be overridden.
                        MediaFormat withoutDimensions = new MediaFormat(format);
                        withoutDimensions.removeKey(MediaFormat.KEY_WIDTH);
                        withoutDimensions.removeKey(MediaFormat.KEY_HEIGHT);
                        formatSupported = caps.isFormatSupported(withoutDimensions);
                    }
                    if (formatSupported && profile.level < selectedLevel) {
                        selectedLevel = profile.level;
                    }
                }
                if (selectedLevel != Integer.MAX_VALUE) {
                    if (forceResolution) {
                        Log.w(TAG, "EXPERIMENTAL_FORCED_8K candidate=" + info.getName()
                                + ";advertised=" + (forcingSize ? "UNSUPPORTED" : "SUPPORTED")
                                + ";size_override=" + forcingSize
                                + ";requested=7680x4320@30/50000000;Main_level=" + selectedLevel
                                + ";actual_encoder=UNKNOWN;native_sensor_input=UNKNOWN");
                    }
                    return new SurfaceEncoder(info.getName(), selectedLevel, forcingSize);
                }
            } catch (IllegalArgumentException | IllegalStateException e) {
                Log.w(TAG, "Requested HEVC Surface format rejected by " + info.getName(), e);
            }
        }
        throw new IllegalArgumentException("No HEVC Main Surface encoder admits "
                + width + "x" + height + "@" + fps + "/" + bitrate + "bit/s");
    }

    /** Detect recorder-side argument clipping; these metrics are not decoded-stream proof. */
    public static void requirePreparedMetrics(PersistableBundle metrics,
            int width, int height, int fps, int videoBps, int audioBps, int channels, int sampleRate) {
        String[] keys = {MediaRecorder.MetricsConstants.WIDTH, MediaRecorder.MetricsConstants.HEIGHT,
                MediaRecorder.MetricsConstants.FRAMERATE, MediaRecorder.MetricsConstants.VIDEO_BITRATE,
                MediaRecorder.MetricsConstants.AUDIO_BITRATE, MediaRecorder.MetricsConstants.AUDIO_CHANNELS,
                MediaRecorder.MetricsConstants.AUDIO_SAMPLERATE};
        int[] requested = {width, height, fps, videoBps, audioBps, channels, sampleRate};
        requirePreparedMetrics(metrics, keys, requested);
    }

    public static void requirePreparedVideoMetrics(PersistableBundle metrics,
            int width, int height, int fps, int videoBps) {
        requirePreparedMetrics(metrics, new String[]{MediaRecorder.MetricsConstants.WIDTH,
                MediaRecorder.MetricsConstants.HEIGHT, MediaRecorder.MetricsConstants.FRAMERATE,
                MediaRecorder.MetricsConstants.VIDEO_BITRATE}, new int[]{width, height, fps, videoBps});
    }

    private static void requirePreparedMetrics(PersistableBundle metrics, String[] keys, int[] requested) {
        StringBuilder report = new StringBuilder("Recorder configuration (not decoded output):");
        for (String key : keys) {
            report.append(' ').append(key).append('=');
            if (metrics != null && metrics.containsKey(key)) report.append(metrics.getInt(key));
            else report.append("UNKNOWN");
        }
        Log.d(TAG, report.toString());
        for (int i = 0; i < keys.length; i++) {
            if (metrics == null || !metrics.containsKey(keys[i])) {
                throw new IllegalArgumentException("Recorder configuration is unreported: " + keys[i]);
            }
            int configured = metrics.getInt(keys[i]);
            if (configured != requested[i]) {
                throw new IllegalArgumentException("Recorder changed " + keys[i]
                        + " from " + requested[i] + " to " + configured);
            }
        }
    }

    public static boolean hasAvcEncoder() {
        Boolean cached = sHasAvc;
        if (cached != null) return cached;
        boolean supported = hasEncoderFor(MediaFormat.MIMETYPE_VIDEO_AVC);
        sHasAvc = supported;
        return supported;
    }

    /** True when any {@code video/hevc} encoder exists (needed for Save storage). */
    public static boolean hasHevcEncoder() {
        Boolean cached = sHasHevc;
        if (cached != null) return cached;
        boolean supported = hasEncoderFor(MediaFormat.MIMETYPE_VIDEO_HEVC);
        sHasHevc = supported;
        return supported;
    }

    /** Public codec descriptors only; this neither acquires an encoder nor proves a camera session. */
    public static boolean advertisesQuickVideoFormat(int width, int height, int fps, int bitrate,
                                                     boolean hevc, boolean main10, boolean hardwareOnly) {
        String mime = hevc ? MediaFormat.MIMETYPE_VIDEO_HEVC : MediaFormat.MIMETYPE_VIDEO_AVC;
        MediaCodecInfo[] infos = new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos();
        for (MediaCodecInfo info : infos) {
            if (!info.isEncoder()) continue;
            if (hardwareOnly && (Build.VERSION.SDK_INT < 29 || !info.isHardwareAccelerated())) continue;
            boolean matching = false;
            for (String type : info.getSupportedTypes()) if (mime.equalsIgnoreCase(type)) matching = true;
            if (!matching) continue;
            MediaCodecInfo.CodecCapabilities caps = info.getCapabilitiesForType(mime);
            boolean surface = false;
            for (int color : caps.colorFormats)
                if (color == MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface) surface = true;
            MediaCodecInfo.VideoCapabilities video = caps.getVideoCapabilities();
            if (!surface || video == null || !video.getBitrateRange().contains(bitrate)
                    || !video.areSizeAndRateSupported(width, height, fps)) continue;
            MediaFormat format = MediaFormat.createVideoFormat(mime, width, height);
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
            format.setInteger(MediaFormat.KEY_FRAME_RATE, fps);
            format.setInteger(MediaFormat.KEY_BIT_RATE, bitrate);
            if (hevc) format.setInteger(MediaFormat.KEY_PROFILE, main10
                    ? MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10
                    : MediaCodecInfo.CodecProfileLevel.HEVCProfileMain);
            if (caps.isFormatSupported(format)) return true;
        }
        return false;
    }

    /**
     * True when an HEVC encoder advertises the Main10 profile, i.e. it can
     * encode 10-bit HDR (BT.2020 HLG/PQ). This is the encoder-side gate for
     * the HDR video switch.
     */
    public static boolean hasHevcMain10() {
        Boolean cached = sHasHevcMain10;
        if (cached != null) return cached;
        boolean supported = queryHevcMain10();
        sHasHevcMain10 = supported;
        return supported;
    }

    /** HDR switch requires Save storage (HEVC) plus a Main10-capable encoder. */
    public static boolean isHdrVideoSupported() {
        return hasHevcEncoder() && hasHevcMain10();
    }

    private static final Object sClampLock = new Object();
    private static final Map<String, int[]> sClampRanges = new HashMap<>();

    /**
     * Clamp a requested bitrate to what the device's encoder for {@code mime}
     * advertises. Returns {@code requested} unchanged when no encoder or no
     * bitrate range is available. The codec-list walk runs once per mime and
     * process lifetime; results are cached because this sits on the video
     * start path (UI thread).
     */
    /** Only a manual bitrate may be rewritten by an encoder clamp; Auto must stay Auto. */
    public static boolean persistsClampedBitrate(boolean auto) { return !auto; }

    public static int clampVideoBitrate(String mime, int requested) {
        int[] range = null;
        synchronized (sClampLock) {
            range = sClampRanges.get(mime);
        }
        if (range == null) {
            range = queryBitrateRange(mime);
            synchronized (sClampLock) {
                sClampRanges.put(mime, range);
            }
        }
        int upper = range[0];
        int lower = range[1];
        if (upper <= 0) return requested;
        int clamped = Math.min(requested, upper);
        if (lower > 0) clamped = Math.max(clamped, lower);
        return clamped;
    }

    /** Walks the codec list once; returns {upper, lower}, -1s when unknown. */
    private static int[] queryBitrateRange(String mime) {
        int upper = -1;
        int lower = -1;
        try {
            MediaCodecList list = new MediaCodecList(MediaCodecList.ALL_CODECS);
            for (MediaCodecInfo info : list.getCodecInfos()) {
                if (!info.isEncoder()) continue;
                boolean matches = false;
                for (String type : info.getSupportedTypes()) {
                    if (mime.equalsIgnoreCase(type)) {
                        matches = true;
                        break;
                    }
                }
                if (!matches) continue;
                try {
                    MediaCodecInfo.VideoCapabilities vc =
                            info.getCapabilitiesForType(mime).getVideoCapabilities();
                    if (vc == null || vc.getBitrateRange() == null) continue;
                    int lo = vc.getBitrateRange().getLower();
                    int hi = vc.getBitrateRange().getUpper();
                    if (hi > upper) upper = hi;
                    if (lower < 0 || lo < lower) lower = lo;
                } catch (Exception e) {
                    Log.w(TAG, "clampVideoBitrate: skip " + info.getName(), e);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "clampVideoBitrate failed", e);
        }
        return new int[]{upper, lower};
    }

    private static boolean hasEncoderFor(String mime) {
        try {
            MediaCodecList list = new MediaCodecList(MediaCodecList.ALL_CODECS);
            for (MediaCodecInfo info : list.getCodecInfos()) {
                if (!info.isEncoder()) continue;
                for (String type : info.getSupportedTypes()) {
                    if (mime.equalsIgnoreCase(type)) return true;
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "hasEncoderFor(" + mime + ") failed", e);
        }
        return false;
    }

    private static boolean queryHevcMain10() {
        try {
            MediaCodecList list = new MediaCodecList(MediaCodecList.ALL_CODECS);
            for (MediaCodecInfo info : list.getCodecInfos()) {
                if (!info.isEncoder()) continue;
                boolean isHevc = false;
                for (String type : info.getSupportedTypes()) {
                    if (MediaFormat.MIMETYPE_VIDEO_HEVC.equalsIgnoreCase(type)) {
                        isHevc = true;
                        break;
                    }
                }
                if (!isHevc) continue;
                try {
                    MediaCodecInfo.CodecCapabilities caps =
                            info.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_HEVC);
                    if (caps == null || caps.profileLevels == null) continue;
                    for (MediaCodecInfo.CodecProfileLevel pl : caps.profileLevels) {
                        if (pl.profile == MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10) {
                            return true;
                        }
                    }
                } catch (Exception e) {
                    Log.w(TAG, "queryHevcMain10: skip " + info.getName(), e);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "queryHevcMain10 failed", e);
        }
        return false;
    }

    /** Test-only hook to override cached probe results. */
    public static void setForTest(Boolean hasHevc, Boolean hasMain10) {
        sHasHevc = hasHevc;
        sHasHevcMain10 = hasMain10;
    }
}
