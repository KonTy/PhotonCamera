package com.particlesdevs.photoncamera.processing.encoder;

import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.MediaRecorder;
import android.os.Build;
import android.util.Range;
import android.util.Size;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** Camera-side advertisement only; session success and encoded delivery require recording tests. */
public final class VideoModeSupport {
    private static final int[] FRAME_RATES = {0, 24, 30, 60, 50, 90, 120, 240, 25, 100};
    private static final Size[] SLOW_MOTION_PREFERRED_SIZES = {
            new Size(1920, 1080), new Size(1280, 720)};
    public static final int SLOW_MOTION_CAPTURE_FPS = 240;
    /** Offered only when chosen; the default stays 240. */
    public static final int SLOW_MOTION_MAXIMUM_FPS = 480;
    public static final int SLOW_MOTION_FALLBACK_FPS = 120;
    /** The camera HAL never selects a high-speed sensor mode on this firmware (see CAMERA_HANDOFF). */
    public static boolean halHfrBroken() {
        return halHfrBroken(Build.BOARD, Build.MODEL);
    }

    /** Boards/models known to fail high-speed sessions (error=4): the Find X9 Ultra family on the canoe platform. */
    public static boolean halHfrBroken(String board, String model) {
        return GeneratedVideoProfiles.brokenBoard(board) || GeneratedVideoProfiles.brokenModel(model);
    }

    /** FPS chip value: a saved slow-motion preference is shown only when slow motion can really run. */
    public static String fpsChipValue(boolean slowPref, boolean slowSupported, String labFps) {
        if (!slowPref) return labFps;
        return slowSupported ? "slow" + labFps : "30";
    }

    private static volatile boolean slowMotion240Failed;
    private static volatile boolean sTableLogged;

    /** After the HAL faults at 240 fps, later slow-motion attempts use the advertised 120 fps route. */
    public static void markSlowMotion240Failed() {
        slowMotion240Failed = true;
    }

    public static void resetSlowMotionFallback() {
        slowMotion240Failed = false;
    }

    public static boolean slowMotion240Failed() {
        return slowMotion240Failed;
    }
    public static final int SLOW_MOTION_PLAYBACK_FPS = 30;
    public static final int SLOW_MOTION_BITRATE_MBPS = 15;

    public record HighSpeedRange(Size size, int lowerFps, int upperFps) {
        public HighSpeedRange {
            if (size == null || lowerFps <= 0 || upperFps < lowerFps)
                throw new IllegalArgumentException("Invalid high-speed range");
        }

        public boolean fixed() {
            return lowerFps == upperFps;
        }
    }

    public record SlowMotionCapability(
            boolean available,
            HighSpeedRange selected,
            List<HighSpeedRange> advertised,
            String captureOwner,
            String playbackOwner,
            String reason) {
        public SlowMotionCapability {
            advertised = Collections.unmodifiableList(new ArrayList<>(advertised));
            if (available && selected == null)
                throw new IllegalArgumentException("Available slow motion needs a selected route");
            if (!available && reason == null)
                throw new IllegalArgumentException("Unavailable slow motion needs a reason");
        }

        public int slowdownFactor() {
            return (selected == null ? SLOW_MOTION_CAPTURE_FPS : selected.lowerFps()) / SLOW_MOTION_PLAYBACK_FPS;
        }

        public String presetValue() {
            if (!available)
                throw new IllegalStateException("Slow motion is unavailable: " + reason);
            return selected.size().toString() + "|" + selected.lowerFps() + "|"
                    + SLOW_MOTION_BITRATE_MBPS + "|sdr8|false|slow";
        }
    }

    private VideoModeSupport() {}

    public static int fpsForMode(int mode) {
        if (mode < 0 || mode >= FRAME_RATES.length) {
            throw new IllegalArgumentException("Unknown frame-rate selection: " + mode);
        }
        return FRAME_RATES[mode];
    }

    public static int modeCount() {
        return FRAME_RATES.length;
    }

    public static int modeForFps(int fps) {
        for (int i = 0; i < FRAME_RATES.length; i++) if (FRAME_RATES[i] == fps) return i;
        throw new IllegalArgumentException("No ordinary video selection for " + fps + " fps");
    }

    /** False for rates the camera HAL cannot deliver; the picker hides them instead of offering a mode that always fails. */
    public static boolean offered(int fps) {
        // Regular 720p240 also crashed CamX. A lab request is not a safe bypass.
        return fps <= VideoProfile.current().regularMax() || !HighSpeedGuard.blocked();
    }

    public static boolean hasOrdinarySelection(int fps) {
        for (int rate : FRAME_RATES) if (rate == fps && fps > 0) return true;
        return false;
    }

    /**
     * Returns the fixed constrained-high-speed range, or null for a regular session.
     * Missing or incompatible camera advertisements fail rather than substitute another rate.
     */
    public static Range<Integer> requireCameraRoute(CameraCharacteristics camera, Size size,
                                                    int fps, boolean hdr) {
        if (!offered(fps)) throw new IllegalArgumentException(HighSpeedGuard.REASON);
        if (camera == null || size == null || fps <= 0) {
            throw new IllegalArgumentException("Video camera, dimensions and positive FPS are required");
        }
        StreamConfigurationMap map = camera.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        if (map == null) throw new IllegalArgumentException("Video stream capabilities unavailable");
        Size[] recorderSizes = map.getOutputSizes(MediaRecorder.class);
        if (recorderSizes != null && Arrays.asList(recorderSizes).contains(size)) {
            Range<Integer>[] ranges = camera.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES);
            long minimum = map.getOutputMinFrameDuration(MediaRecorder.class, size);
            if (ranges != null && (minimum == 0 || minimum <= (1_000_000_000L + fps - 1) / fps)) {
                for (Range<Integer> range : ranges) {
                    if (range != null && range.getLower() == fps && range.getUpper() == fps) return null;
                }
            }
        }
        if (!hdr) {
            Range<Integer> highSpeed = constrainedHighSpeedRoute(camera, map, size, fps);
            if (highSpeed != null) return highSpeed;
        }
        throw new IllegalArgumentException("Camera does not advertise " + size + " at " + fps
                + " fps with " + (hdr ? "HDR input" : "SDR input"));
    }

    /**
     * As {@link #requireCameraRoute}, but a phone known to deliver modes it does not list gets an
     * ordinary session for an unlisted ordinary rate instead of a refusal.
     */
    public static Range<Integer> cameraRoute(CameraCharacteristics camera, Size size, int fps, boolean hdr) {
        try {
            return requireCameraRoute(camera, size, fps, hdr);
        } catch (IllegalArgumentException unlisted) {
            VideoProfile profile = VideoProfile.current();
            if (camera == null || !profile.allowUnlistedEightK() || fps > profile.regularMax()) throw unlisted;
            android.util.Log.i("VideoModeSupport", "trying unlisted mode: " + unlisted.getMessage());
            return null;
        }
    }

    /**
     * Requires an exact constrained-high-speed advertisement. A regular
     * fixed-rate route cannot substitute for an explicitly selected CHS mode.
     */
    public static Range<Integer> requireConstrainedHighSpeedRoute(
            CameraCharacteristics camera, Size size, int fps) {
        if (camera == null || size == null || fps <= 0) {
            throw new IllegalArgumentException("Video camera, dimensions and positive FPS are required");
        }
        StreamConfigurationMap map = camera.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        if (map == null) throw new IllegalArgumentException("Video stream capabilities unavailable");
        if (HighSpeedGuard.slowMotionBlocked()) throw new IllegalArgumentException(HighSpeedGuard.REASON);
        Range<Integer> route = constrainedHighSpeedRoute(camera, map, size, fps);
        if (route != null) return route;
        throw new IllegalArgumentException(
                "Camera does not advertise constrained high-speed " + size + " at " + fps + " fps");
    }

    /** Highest-resolution fixed constrained high-speed route at exactly {@code fps} that slow motion can encode. */
    public static HighSpeedRange slowMotionRoute(List<HighSpeedRange> advertised, int fps) {
        // 480 is tried at 720p only; it still drops frames on the Find X9 Ultra.
        // 4K is offered at 120 only, on the lenses that advertise it.
        Size[] sizes = fps == SLOW_MOTION_MAXIMUM_FPS ? new Size[]{SLOW_MOTION_PREFERRED_SIZES[1]}
                : fps == 120 ? new Size[]{new Size(3840, 2160), SLOW_MOTION_PREFERRED_SIZES[0], SLOW_MOTION_PREFERRED_SIZES[1]}
                : SLOW_MOTION_PREFERRED_SIZES;
        for (Size preferred : sizes)
            for (HighSpeedRange range : advertised)
                if (preferred.equals(range.size()) && range.fixed() && range.lowerFps() == fps) return range;
        return null;
    }

    public static int slowMotionMbps(Size size) {
        return size.getWidth() >= 3840 ? 4 * SLOW_MOTION_BITRATE_MBPS : SLOW_MOTION_BITRATE_MBPS;
    }

    public static String slowMotionPreset(HighSpeedRange route) {
        return route.size() + "|" + route.lowerFps() + "|" + slowMotionMbps(route.size()) + "|sdr8|false|slow";
    }

    public static SlowMotionCapability slowMotionCapability(CameraCharacteristics camera) {
        String unavailable;
        List<HighSpeedRange> advertised = constrainedHighSpeedRanges(camera);
        if (camera == null) {
            unavailable = "Current video-camera characteristics are unavailable";
        } else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            unavailable = "Constrained high-speed Camera2 requires Android 9 or later";
        } else if (HighSpeedGuard.slowMotionBlocked()) {
            unavailable = HighSpeedGuard.REASON;
        } else if (!constrainedHighSpeedCapable(camera)) {
            unavailable = "Camera2 constrained high-speed capability is not advertised";
        } else {
            unavailable = "No fixed 720p or 1080p 240 fps constrained high-speed route is advertised";
        }
        int[] rates = slowMotion240Failed
                ? new int[]{SLOW_MOTION_FALLBACK_FPS}
                : new int[]{SLOW_MOTION_CAPTURE_FPS, SLOW_MOTION_FALLBACK_FPS};
        for (int rate : rates) {
            for (Size preferred : SLOW_MOTION_PREFERRED_SIZES) {
                for (HighSpeedRange range : advertised) {
                    if (preferred.equals(range.size()) && range.fixed()
                            && range.lowerFps() == rate) {
                        return new SlowMotionCapability(
                                true, range, advertised,
                                "CAMERA2_CONSTRAINED_HIGH_SPEED",
                                "MEDIARECORDER_AVC_RETIMING",
                                "Exact " + range.size() + " at " + rate
                                        + " fps is available for " + SLOW_MOTION_PLAYBACK_FPS
                                        + " fps playback");
                    }
                }
            }
        }
        return new SlowMotionCapability(
                false, null, advertised,
                "CAMERA2_CONSTRAINED_HIGH_SPEED",
                "MEDIARECORDER_AVC_RETIMING", unavailable);
    }

    public static List<HighSpeedRange> constrainedHighSpeedRanges(
            CameraCharacteristics camera) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P
                || camera == null || HighSpeedGuard.slowMotionBlocked() || !constrainedHighSpeedCapable(camera)) {
            return Collections.emptyList();
        }
        StreamConfigurationMap map =
                camera.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        if (map == null) return Collections.emptyList();
        Size[] sizes = map.getHighSpeedVideoSizes();
        if (sizes == null) return Collections.emptyList();
        List<HighSpeedRange> result = new ArrayList<>();
        for (Size size : sizes) {
            if (size == null) continue;
            Range<Integer>[] ranges = map.getHighSpeedVideoFpsRangesFor(size);
            if (ranges == null) continue;
            for (Range<Integer> range : ranges) {
                if (range != null && range.getLower() != null && range.getUpper() != null
                        && range.getLower() > 0 && range.getUpper() >= range.getLower()) {
                    HighSpeedRange found = new HighSpeedRange(size, range.getLower(), range.getUpper());
                    if (!HighSpeedGuard.blocked() || verifiedSlowMotion(found)) result.add(found);
                }
            }
        }
        result.sort(Comparator
                .comparingLong((HighSpeedRange range) ->
                        (long) range.size().getWidth() * range.size().getHeight())
                .thenComparingInt(HighSpeedRange::upperFps)
                .thenComparingInt(HighSpeedRange::lowerFps));
        Collections.reverse(result);
        if (!result.isEmpty() && !sTableLogged) {
            sTableLogged = true;
            android.util.Log.i("VideoModeSupport", "high-speed table: " + result);
        }
        return Collections.unmodifiableList(result);
    }

    /** On firmware that needs the OS sensor-mode fix, only the routes recorded with it are offered. */
    private static boolean verifiedSlowMotion(HighSpeedRange range) {
        return range.fixed() && (Arrays.asList(SLOW_MOTION_PREFERRED_SIZES).contains(range.size())
                || range.size().getWidth() == 3840 && range.size().getHeight() == 2160 && range.lowerFps() == 120)
                && (range.lowerFps() == SLOW_MOTION_CAPTURE_FPS || range.lowerFps() == SLOW_MOTION_FALLBACK_FPS
                || range.lowerFps() == SLOW_MOTION_MAXIMUM_FPS);
    }

    private static boolean constrainedHighSpeedCapable(CameraCharacteristics camera) {
        int[] capabilities = camera.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES);
        if (capabilities == null) return false;
        for (int capability : capabilities) {
            if (capability == CameraCharacteristics
                    .REQUEST_AVAILABLE_CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO)
                return true;
        }
        return false;
    }

    private static Range<Integer> constrainedHighSpeedRoute(
            CameraCharacteristics camera, StreamConfigurationMap map, Size size, int fps) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P || HighSpeedGuard.slowMotionBlocked()) return null;
        Size[] sizes = constrainedHighSpeedCapable(camera) ? map.getHighSpeedVideoSizes() : null;
        if (sizes == null || !Arrays.asList(sizes).contains(size)) return null;
        Range<Integer>[] ranges = map.getHighSpeedVideoFpsRangesFor(size);
        if (ranges != null) {
            for (Range<Integer> range : ranges) {
                if (range != null && range.getLower() == fps && range.getUpper() == fps) return range;
            }
        }
        return null;
    }
}
