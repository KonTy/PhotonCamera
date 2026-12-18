package com.particlesdevs.photoncamera.capture;

import com.particlesdevs.photoncamera.api.CameraMode;

import java.util.Locale;

/**
 * FRAMES chip for PHOTO and NIGHT: Auto keeps the scene-driven frame count, a number fixes the
 * burst length. Counts above the per-resolution soft cap stay selectable after a confirmation.
 */
public final class StillFrameOptions {
    public static final String AUTO = "auto";
    private static final int[] PHOTO = {1, 3, 6, 9, 12};
    private static final int[] NIGHT = {6, 12, 20, 30, 45};

    private StillFrameOptions() {
    }

    public static boolean supports(CameraMode mode) {
        return mode == CameraMode.PHOTO || mode == CameraMode.NIGHT;
    }

    public static int[] counts(CameraMode mode) {
        return (mode == CameraMode.NIGHT ? NIGHT : PHOTO).clone();
    }

    /** Fixed frame count, or 0 for Auto and unreadable values. */
    public static int parse(String value) {
        if (value == null || AUTO.equals(value)) return 0;
        try {
            int n = Integer.parseInt(value);
            return n > 0 ? n : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Frames a burst can hold comfortably at the given output size (memory and merge time). */
    public static int softCap(long pixels) {
        if (pixels <= 0 || pixels <= 13_000_000L) return 30;
        if (pixels <= 52_000_000L) return 10;
        return 5;
    }

    public static boolean exceedsCap(int frames, long pixels) {
        return frames > softCap(pixels);
    }

    /** Capture time: frames x max(frame duration, exposure); 0 when unknown. */
    public static long estimateNanos(int frames, long frameDurationNs, long exposureNs) {
        long per = Math.max(Math.max(frameDurationNs, exposureNs), 0);
        if (frames <= 0 || per == 0) return 0;
        return frames * per;
    }

    public static String formatEstimate(long nanos) {
        if (nanos <= 0) return "";
        double s = nanos / 1e9;
        if (s < 10) return String.format(Locale.US, "~%.1fs", s);
        if (s < 60) return String.format(Locale.US, "~%ds", Math.round(s));
        long whole = Math.round(s);
        return String.format(Locale.US, "~%dm%02ds", whole / 60, whole % 60);
    }
}
