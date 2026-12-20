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

    public static final int EIGHT_K_HEVC_MAX_FPS = 60, EIGHT_K_APV_MAX_FPS = 30;

    private VideoCapabilityMatrix() {}

    /** Full-height streams on PMA110 have a 33,333,333 ns minimum frame period. */
    public static int framingFps(String size, int requested) {
        if ("4080x3064".equals(size) || "4096x3072".equals(size)) return Math.min(30, requested);
        if ("3840x1608".equals(size) || "2580x1080".equals(size)) return Math.min(60, requested);
        return requested;
    }

    public static final class Result {
        public final Codec codec;
        public final int fpsMode;
        public final List<String> notices;
        Result(Codec c, int f, List<String> n) { codec = c; fpsMode = f; notices = n; }
    }

    /** Highest fps measured for the combination; 0 means not supported at all. */
    public static int maxFps(boolean eightK, Codec codec) {
        if (!eightK) return Integer.MAX_VALUE;
        switch (codec) {
            case HEVC: return EIGHT_K_HEVC_MAX_FPS;
            case APV: return EIGHT_K_APV_MAX_FPS;
            default: return 0;
        }
    }

    /** Below 8K the APV encoder (about 41 fps at 8K, so ~4x headroom at 4K) is allowed up to 60 fps; live 4K60 still to be recorded. */
    public static final int BELOW_EIGHT_K_APV_MAX_FPS = 30;

    /** An APV recording stays APV on a resolution change while its fps is within the limit for the new size. */
    public static boolean apvKeepsCodec(int fps, boolean eightK) {
        return fps <= (eightK ? EIGHT_K_APV_MAX_FPS : BELOW_EIGHT_K_APV_MAX_FPS);
    }

    public static boolean supported(boolean eightK, Codec codec, int fps) {
        return fps <= maxFps(eightK, codec);
    }

    /** Highest bitrate (Mbit/s) for a constrained high-speed session; larger rates were not delivered by the encoder. */
    public static final int HIGH_SPEED_MAX_MBPS = 50;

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
        return hs != null ? hs : "3840x2160";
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
            if (changed == Changed.FPS && codec == Codec.APV && fps <= EIGHT_K_HEVC_MAX_FPS) {
                codec = Codec.HEVC;
                notes.add("8K" + fps + " is only supported in H.265 (4:2:0). Codec switched from APV.");
            } else {
                int max = maxFps(true, codec);
                fpsMode = VideoModeSupport.modeForFps(max);
                notes.add((codec == Codec.APV ? "APV" : "H.265") + " max is " + max + " fps at 8K. FPS set to " + max + ".");
            }
        }
        fps = fpsMode == 0 ? 0 : VideoModeSupport.fpsForMode(fpsMode);
        if (fps > 0 && !VideoCodecSupport.isEightKFpsMode(fpsMode)) {
            int best = 24;
            for (int rate : new int[]{24, 25, 30, 60}) if (rate <= fps && rate <= maxFps(true, codec)) best = rate;
            fpsMode = VideoModeSupport.modeForFps(best);
            notes.add("8K records 24, 25, 30 or 60 fps. FPS set to " + best + ".");
        }
        return new Result(codec, fpsMode, notes);
    }
}
