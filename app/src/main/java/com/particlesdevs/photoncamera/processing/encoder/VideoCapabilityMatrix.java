package com.particlesdevs.photoncamera.processing.encoder;

import java.util.ArrayList;
import java.util.List;

/**
 * Measured video capability matrix (lighthouse): the single source the Video menus use. Nothing is
 * disabled; {@link #resolve} moves conflicting settings to the nearest valid combination and says why.
 * 8K limits: HEVC 4:2:0 delivered 60.04 fps from SENSOR_TIMESTAMP; APV 4:2:2 is encoder-bound
 * (~1.85 Gpixel/s, about 41-55 fps at 8K) and the camera ran it at 29.66 fps; AVC has no 8K path.
 */
public final class VideoCapabilityMatrix {
    public enum Codec { AVC, HEVC, APV }
    public enum Changed { RESOLUTION, CODEC, FPS }

    private static final VideoProfile PROFILE = VideoProfile.current();
    public static final int EIGHT_K_HEVC_MAX_FPS = java.util.Collections.max(PROFILE.hevcRates());
    public static final int EIGHT_K_APV_MAX_FPS = java.util.Collections.max(PROFILE.apvRates());

    private VideoCapabilityMatrix() {}

    /** Full-height streams on PMA110 have a 33,333,333 ns minimum frame period. */
    public static int framingFps(String size, int requested) {
        return PROFILE.framingFps(size, requested);
    }

    public static final class Result {
        public final Codec codec;
        public final int fpsMode;
        public final List<String> notices;
        Result(Codec c, int f, List<String> n) { codec = c; fpsMode = f; notices = n; }
    }

    /** Highest fps measured for the combination; 0 means not supported at all. */
    public static int maxFps(boolean eightK, Codec codec) {
        if (!eightK) return codec == Codec.APV ? PROFILE.apvMax() : Integer.MAX_VALUE;
        switch (codec) {
            case HEVC: return EIGHT_K_HEVC_MAX_FPS;
            case APV: return EIGHT_K_APV_MAX_FPS;
            default: return 0;
        }
    }

    /** An APV recording stays APV on a resolution change while its fps is within the limit for the new size. */
    public static boolean apvKeepsCodec(int fps, boolean eightK) {
        return supported(eightK, Codec.APV, fps);
    }

    public static boolean supported(boolean eightK, Codec codec, int fps) {
        if (!eightK) return fps <= maxFps(false, codec);
        return codec == Codec.HEVC ? PROFILE.hevcRates().contains(fps)
                : codec == Codec.APV && PROFILE.apvRates().contains(fps);
    }

    /** Highest bitrate (Mbit/s) for a constrained high-speed session; larger rates were not delivered by the encoder. */
    public static final int HIGH_SPEED_MAX_MBPS = PROFILE.highSpeedMbps();

    /**
     * Largest advertised size whose fixed constrained-high-speed range is exactly {@code fps}.
     * {@code table} rows are {width, height, lowerFps, upperFps}. Returns "WxH", or null if none.
     */
    public static String highSpeedResolution(int fps, java.util.List<int[]> table) {
        String best = null;
        long area = 0;
        for (int[] r : table) {
            long a = (long) r[0] * r[1];
            if (r[2] == fps && r[3] == fps && a > area) { area = a; best = r[0] + "x" + r[1]; }
        }
        return best;
    }

    /** Resolution an fps above the 8K limit moves to: its high-speed size, else the largest non-8K size (4K). */
    public static String resolutionForFps(int fps, java.util.List<int[]> table) {
        String hs = highSpeedResolution(fps, table);
        return hs != null ? hs : PROFILE.wideFallback();
    }

    /** fpsMode 0 is Auto (left alone); the user's latest choice ({@code changed}) wins over the others. */
    public static Result resolve(boolean eightK, Codec codec, int fpsMode, Changed changed) {
        List<String> notes = new ArrayList<>();
        if (!eightK) return new Result(codec, fpsMode, notes);
        if (codec == Codec.AVC) {
            codec = Codec.HEVC;
            notes.add("H.264 isn't available at 8K. Codec switched to H.265.");
        }
        int fps = fpsMode == 0 ? 0 : VideoModeSupport.fpsForMode(fpsMode);
        if (fps > maxFps(true, codec)) {
            if (changed == Changed.FPS && codec == Codec.APV && supported(true, Codec.HEVC, fps)) {
                codec = Codec.HEVC;
                notes.add("8K" + fps + " is only supported in H.265 (4:2:0). Codec switched from APV.");
            } else {
                int max = maxFps(true, codec);
                fpsMode = VideoModeSupport.modeForFps(max);
                notes.add((codec == Codec.APV ? "APV" : "H.265") + " max is " + max + " fps at 8K. FPS set to " + max + ".");
            }
        }
        fps = fpsMode == 0 ? 0 : VideoModeSupport.fpsForMode(fpsMode);
        if (fps > 0 && !supported(true, codec, fps)) {
            int best = PROFILE.eightKRate(fps, codec == Codec.APV);
            fpsMode = VideoModeSupport.modeForFps(best);
            notes.add("8K " + codec + ": FPS set to " + best + ".");
        }
        return new Result(codec, fpsMode, notes);
    }
}
