package com.particlesdevs.photoncamera.processing.encoder;

import android.hardware.camera2.params.DynamicRangeProfiles;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.PersistableBundle;
import android.util.Size;
import android.hardware.camera2.CaptureRequest;
import android.view.Surface;

import androidx.annotation.RequiresApi;

import com.particlesdevs.photoncamera.util.Log;

import java.util.Set;
import java.util.List;
import java.util.Arrays;
import java.util.Collections;

/** Explicit experimental requests, not a declaration of hardware or decoded-output support. */
public final class VideoLab {
    private VideoLab() {}

    public static final class Request {
        public final Size size;
        public final int fps;
        public final int bitrate;
        public final int profile;
        public final String color;
        public final boolean recordOnly;
        public final boolean recordOnlyHdr;
        public final boolean slowMotion;
        public final boolean regularSlowMotion;
        public final int playbackFps;

        public Request(String resolution, String fps, String mbps, String color, boolean hevc) {
            this(resolution, fps, mbps, color, hevc, false);
        }

        public Request(String resolution, String fps, String mbps, String color, boolean hevc,
                       boolean recordOnlyHdr) {
            this(resolution, fps, mbps, color, hevc, recordOnlyHdr, false);
        }

        public Request(String resolution, String fps, String mbps, String color, boolean hevc,
                       boolean recordOnlyHdr, boolean slowMotion) {
            this(resolution, fps, mbps, color, hevc, recordOnlyHdr, slowMotion, false);
        }

        public Request(String resolution, String fps, String mbps, String color, boolean hevc,
                       boolean recordOnlyHdr, boolean slowMotion, boolean regularSlowMotion) {
            if (regularSlowMotion && (!slowMotion || !recordOnlyHdr)) {
                throw new IllegalArgumentException(
                        "Regular-session slow-motion trial requires explicit encoder-only slow motion");
            }
            if (!hevc && !slowMotion) {
                throw new IllegalArgumentException("Video Lab requires explicitly selected HEVC");
            }
            String output = VideoCodecSupport.isEightKOutput(resolution) ? VideoCodecSupport.EIGHT_K_OUTPUT : resolution;
            VideoProfile policy = VideoProfile.current();
            if (output == null || (!policy.sizes().contains(output) && !policy.labSizes().contains(output)))
                throw new IllegalArgumentException("Invalid Video Lab resolution");
            int separator = output.indexOf('x');
            size = new Size(Integer.parseInt(output.substring(0, separator)),
                    Integer.parseInt(output.substring(separator + 1)));
            this.fps = Integer.parseInt(fps);
            boolean highSpeedSlow = slowMotion && !regularSlowMotion && !HighSpeedGuard.slowMotionBlocked();
            if (!highSpeedSlow && !VideoModeSupport.offered(this.fps)) {
                throw new IllegalArgumentException("High-speed recording can crash this camera. Choose up to "
                        + policy.regularMax() + " fps.");
            }
            if (this.fps < 1 || this.fps > 1000) {
                throw new IllegalArgumentException("Video Lab requested FPS must be 1-1000");
            }
            int rate = Integer.parseInt(mbps);
            if (rate <= 0 || rate > Integer.MAX_VALUE / 1_000_000) {
                throw new IllegalArgumentException("Video Lab bitrate must be 1-2147 Mbit/s");
            }
            bitrate = Math.multiplyExact(rate, 1_000_000);
            this.color = color;
            this.slowMotion = slowMotion;
            this.regularSlowMotion = regularSlowMotion;
            playbackFps = slowMotion ? 30 : this.fps;
            if (slowMotion) {
                if (hevc || !"sdr8".equals(color) || (this.fps != 480 && this.fps != 240 && this.fps != 120)
                        || (!"1280x720".equals(resolution) && !"1920x1080".equals(resolution) && !(this.fps == 120 && "3840x2160".equals(resolution)))) {
                    throw new IllegalArgumentException(
                            "Slow motion requires AVC SDR8 at 480, 240 or 120 fps (4K at 120 only), silent 30fps playback");
                }
                profile = MediaCodecInfo.CodecProfileLevel.AVCProfileHigh;
            } else switch (color) {
                case "sdr8": profile = MediaCodecInfo.CodecProfileLevel.HEVCProfileMain; break;
                case "sdr10":
                case "hlg10":
                case "hdr10": profile = MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10; break;
                default: throw new IllegalArgumentException("Invalid Video Lab color request");
            }
            // The persisted recorder-only flag predates slow-motion support.
            this.recordOnly = recordOnlyHdr;
            this.recordOnlyHdr = recordOnlyHdr && hdr();
            if (recordOnlyHdr && !hdr() && !slowMotion) {
                throw new IllegalArgumentException("Record-only HDR trial requires HLG10 or HDR10");
            }
        }

        public boolean hdr() {
            return "hlg10".equals(color) || "hdr10".equals(color);
        }

        String mime() {
            return slowMotion ? MediaFormat.MIMETYPE_VIDEO_AVC : MediaFormat.MIMETYPE_VIDEO_HEVC;
        }

        @RequiresApi(33)
        public long dynamicRange() {
            return "hlg10".equals(color) ? DynamicRangeProfiles.HLG10
                    : "hdr10".equals(color) ? DynamicRangeProfiles.HDR10
                    : DynamicRangeProfiles.STANDARD;
        }
    }

    public static final class Preset {
        public final String resolution, fps, mbps, color;
        public final boolean recordOnlyHdr, slowMotion, regularSlowMotion;

        private Preset(String resolution, String fps, String mbps, String color,
                       boolean recordOnlyHdr, boolean slowMotion, boolean regularSlowMotion) {
            this.resolution = resolution;
            this.fps = fps;
            this.mbps = mbps;
            this.color = color;
            this.recordOnlyHdr = recordOnlyHdr;
            this.slowMotion = slowMotion;
            this.regularSlowMotion = regularSlowMotion;
        }

        public String value() {
            return resolution + "|" + fps + "|" + mbps + "|" + color + "|" + recordOnlyHdr
                    + (regularSlowMotion ? "|slow_regular" : slowMotion ? "|slow" : "");
        }
    }

    public static Preset requirePreset(String value) {
        String[] parts = value.split("\\|", -1);
        if ((parts.length != 5 && parts.length != 6)
                || (!"true".equals(parts[4]) && !"false".equals(parts[4]))
                || (parts.length == 6 && !"slow".equals(parts[5]) && !"slow_regular".equals(parts[5]))) {
            throw new IllegalArgumentException("Invalid Video Lab preset");
        }
        boolean recordOnly = Boolean.parseBoolean(parts[4]);
        boolean slowMotion = parts.length == 6;
        boolean regularSlowMotion = slowMotion && "slow_regular".equals(parts[5]);
        new Request(parts[0], parts[1], parts[2], parts[3], !slowMotion, recordOnly, slowMotion,
                regularSlowMotion);
        return new Preset(parts[0], parts[1], parts[2], parts[3], recordOnly, slowMotion,
                regularSlowMotion);
    }

    public static final class Candidate {
        public final String name;
        public final int level;
        public final String advertised;

        Candidate(String name, int level, String advertised) {
            this.name = name;
            this.level = level;
            this.advertised = advertised;
        }
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    public static Candidate inspect(Request request) {
        return inspect(request, new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos());
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    static Candidate inspect(Request r, MediaCodecInfo[] infos) {
        int standardLevel = requireLevel(r);
        for (MediaCodecInfo info : infos) {
            if (!info.isEncoder() || !info.isHardwareAccelerated()) continue;
            for (String type : info.getSupportedTypes()) {
                if (!r.mime().equalsIgnoreCase(type)) continue;
                MediaCodecInfo.CodecCapabilities caps = info.getCapabilitiesForType(type);
                boolean surface = false;
                for (int c : caps.colorFormats) {
                    if (c == MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface) surface = true;
                }
                boolean profile = false;
                boolean advertisedLevel = false;
                int level = standardLevel;
                for (MediaCodecInfo.CodecProfileLevel p : caps.profileLevels) {
                    if (p.profile == r.profile) {
                        profile = true;
                        boolean fullRate = levelAdmits(r, p.level, true);
                        boolean selectedFullRate = levelAdmits(r, level, true);
                        if (levelAdmits(r, p.level, false)
                                && (!advertisedLevel || (fullRate && !selectedFullRate)
                                        || (fullRate == selectedFullRate && p.level < level))) {
                            level = p.level;
                            advertisedLevel = true;
                        }
                    }
                }
                if (!surface || !profile || caps.getVideoCapabilities() == null) continue;
                MediaCodecInfo.VideoCapabilities video = caps.getVideoCapabilities();
                MediaFormat format = MediaFormat.createVideoFormat(
                        r.mime(), r.size.getWidth(), r.size.getHeight());
                format.setInteger(MediaFormat.KEY_COLOR_FORMAT,
                        MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface);
                format.setInteger(MediaFormat.KEY_PROFILE, r.profile);
                format.setInteger(MediaFormat.KEY_LEVEL, level);
                format.setInteger(MediaFormat.KEY_FRAME_RATE, r.fps);
                format.setInteger(MediaFormat.KEY_BIT_RATE, r.bitrate);
                int wa = video.getWidthAlignment(), ha = video.getHeightAlignment();
                String report = "width=" + video.getSupportedWidths().contains(r.size.getWidth())
                        + ";height=" + video.getSupportedHeights().contains(r.size.getHeight())
                        + ";alignment=" + (wa > 0 && ha > 0
                                && r.size.getWidth() % wa == 0 && r.size.getHeight() % ha == 0)
                        + ";size=" + video.isSizeSupported(r.size.getWidth(), r.size.getHeight())
                        + ";fps_range=" + video.getSupportedFrameRates().contains(r.fps)
                        + ";size_rate=" + video.areSizeAndRateSupported(
                                r.size.getWidth(), r.size.getHeight(), r.fps)
                        + ";bitrate=" + video.getBitrateRange().contains(r.bitrate)
                        + ";exact_level_listed=" + advertisedLevel
                        + ";level_qualifies_requested_fps=" + levelAdmits(r, level, true)
                        + ";whole_format=" + caps.isFormatSupported(format);
                Log.w("VideoLab", "EXPERIMENTAL_VIDEO_LAB candidate=" + info.getName()
                        + ";requested=" + r.size + "@" + r.fps + "/" + r.bitrate
                        + ";color=" + r.color + ";profile=" + r.profile + ";level=" + level
                        + ";mime=" + r.mime() + ";playback_fps=" + r.playbackFps
                        + ";silent=" + r.slowMotion
                        + ";advertised: " + report
                        + ";fps_is_probe=true;override=size/rate/bitrate/level;actual_encoder=UNKNOWN"
                        + ";native_sensor_input=UNKNOWN;decoded_output=UNVERIFIED");
                return new Candidate(info.getName(), level, report);
            }
        }
        throw new IllegalArgumentException("Video Lab requires a hardware " + r.mime()
                + " Surface encoder advertising the requested profile");
    }

    private static int requireLevel(Request r) {
        if (r.slowMotion) {
            int level = r.size.getHeight() == 720 ? MediaCodecInfo.CodecProfileLevel.AVCLevel51
                    : MediaCodecInfo.CodecProfileLevel.AVCLevel52;
            if (!levelAdmits(r, level, false)) {
                throw new IllegalArgumentException("Slow-motion AVC format exceeds level limits");
            }
            return level;
        }
        int[] levels = {MediaCodecInfo.CodecProfileLevel.HEVCHighTierLevel5,
                MediaCodecInfo.CodecProfileLevel.HEVCHighTierLevel51,
                MediaCodecInfo.CodecProfileLevel.HEVCHighTierLevel52,
                MediaCodecInfo.CodecProfileLevel.HEVCHighTierLevel6,
                MediaCodecInfo.CodecProfileLevel.HEVCHighTierLevel61,
                MediaCodecInfo.CodecProfileLevel.HEVCHighTierLevel62};
        for (int level : levels) {
            if (levelAdmits(r, level, true)) return level;
        }
        for (int level : levels) {
            if (levelAdmits(r, level, false)) return level;
        }
        throw new IllegalArgumentException("Video Lab request exceeds HEVC level 6.2 format limits");
    }

    public static void requireProfileMetrics(PersistableBundle metrics, int profile, int level) {
        String[] keys = {MediaRecorder.MetricsConstants.VIDEO_PROFILE,
                MediaRecorder.MetricsConstants.VIDEO_LEVEL};
        int[] values = {profile, level};
        for (int i = 0; i < keys.length; i++) {
            if (metrics == null || !metrics.containsKey(keys[i])) {
                throw new IllegalArgumentException("Video Lab recorder profile/level is unreported: " + keys[i]);
            }
            int configured = metrics.getInt(keys[i]);
            Log.d("VideoLab", "Recorder configuration (not bitstream proof): "
                    + keys[i] + "=" + configured + ";requested=" + values[i]);
            if (configured != values[i]) {
                throw new IllegalArgumentException("Video Lab recorder changed " + keys[i]
                        + " from " + values[i] + " to " + configured);
            }
        }
    }

    private static boolean levelAdmits(Request r, int level, boolean requireFps) {
        MediaCodecInfo.CodecCapabilities caps =
                MediaCodecInfo.CodecCapabilities.createFromProfileLevel(
                        r.mime(), r.profile, level);
        MediaCodecInfo.VideoCapabilities video = caps == null ? null : caps.getVideoCapabilities();
        return video != null && video.isSizeSupported(r.size.getWidth(), r.size.getHeight())
                && (!requireFps || video.areSizeAndRateSupported(
                        r.size.getWidth(), r.size.getHeight(), r.fps))
                && video.getBitrateRange().contains(r.bitrate);
    }

    @RequiresApi(33)
    public static long requireDynamicRange(Request request, boolean tenBit,
                                           DynamicRangeProfiles profiles) {
        long wanted = request.dynamicRange();
        if (!request.hdr()) return wanted;
        if (!tenBit || profiles == null || !profiles.getSupportedProfiles().contains(wanted)) {
            throw new IllegalArgumentException("Video Lab exact HDR input profile is unsupported");
        }
        if (request.recordOnlyHdr) return wanted;
        Set<Long> constraints = profiles.getProfileCaptureRequestConstraints(wanted);
        Set<Long> previewConstraints =
                profiles.getProfileCaptureRequestConstraints(DynamicRangeProfiles.STANDARD);
        if ((!constraints.isEmpty() && !constraints.contains(DynamicRangeProfiles.STANDARD))
                || (!previewConstraints.isEmpty() && !previewConstraints.contains(wanted))) {
            throw new IllegalArgumentException("Video Lab HDR input cannot share STANDARD preview");
        }
        return wanted;
    }

    public static List<Surface> recordingOutputs(Request request, Surface preview, Surface recorder) {
        return request.recordOnly ? Collections.singletonList(recorder) : Arrays.asList(preview, recorder);
    }

    public static void addRecordingTargets(Request request, CaptureRequest.Builder builder,
                                           Surface preview, Surface recorder) {
        if (!request.recordOnly) builder.addTarget(preview);
        builder.addTarget(recorder);
    }
}
