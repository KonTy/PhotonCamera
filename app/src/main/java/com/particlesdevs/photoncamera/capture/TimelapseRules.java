package com.particlesdevs.photoncamera.capture;

/** Pure rules that keep the footage of a timelapse: when to give up, render, defer and how to fit. */
public final class TimelapseRules {
    public static final int DEFAULT_FRAMES = 120;
    public static final int OUTPUT_FPS = 30;
    public static final int MAX_CONSECUTIVE_FAILURES = 3;
    public static final int MAX_RENDER_ATTEMPTS = 3;
    /** Processing and saving time added to the exposures of one night-sky stack. */
    static final long NIGHT_STACK_PROCESSING_MS = 30_000L;
    static final int MIN_RENDER_BATTERY_PERCENT = 5;

    private TimelapseRules() {}

    /** Auto is -1 before a knob was ever used and 0 after it was put back; only positive is manual. */
    public static boolean manualExposure(long shutterNs, int iso) {
        return shutterNs > 0 || iso > 0;
    }

    /** Only a single shot may use the hi-res output; it replaces the streams sequences capture from. */
    public static boolean singleShot(int sequenceCount) {
        return sequenceCount <= 1;
    }

    /** A movie needs a sequence; an unset (single shot) count gets the default length. */
    public static int frameCount(int configured) {
        return configured < TimelapseCaptureSpec.MIN_FRAMES ? DEFAULT_FRAMES : configured;
    }

    public static boolean renderable(int frames) {
        return frames >= TimelapseCaptureSpec.MIN_FRAMES;
    }

    /** Shortest start-to-start interval that fits a whole night-sky stack. */
    public static long nightIntervalMillis(long savedMillis, long exposureNs, int stackFrames) {
        long stack = stackFrames * (exposureNs / 1_000_000L) + NIGHT_STACK_PROCESSING_MS;
        long wanted = Math.max(savedMillis, (stack + 999L) / 1000L * 1000L);
        return Math.min(TimelapseCaptureSpec.MAX_INTERVAL_MS,
                TimelapseCaptureSpec.nightSkyAdmissionInterval(wanted));
    }

    /** Why a render has to wait, or null when it may run. Negative free space means unknown. */
    public static String renderDeferReason(long freeBytes, long bitrateBps, int frames, int fps,
                                           int thermalStatus, int batteryPercent, boolean charging) {
        // The movie exists twice while it is published.
        long movie = bitrateBps / 8 * (frames / Math.max(1, fps) + 1);
        if (freeBytes >= 0 && freeBytes < 2 * movie + LapseDiskBudget.FLOOR_BYTES)
            return "storage low";
        if (thermalStatus >= 3 /* PowerManager.THERMAL_STATUS_SEVERE */) return "device too hot";
        if (!charging && batteryPercent >= 0 && batteryPercent < MIN_RENDER_BATTERY_PERCENT)
            return "battery low";
        return null;
    }

    /** Scale that fills the target without distortion, and the offset of the centred crop. */
    public record Cover(int width, int height, int left, int top) {}

    public static Cover cover(int sourceWidth, int sourceHeight, int width, int height) {
        if (sourceWidth <= 0 || sourceHeight <= 0 || width <= 0 || height <= 0)
            throw new IllegalArgumentException("Invalid crop dimensions");
        int w = width, h = height;
        if ((long) sourceWidth * height > (long) width * sourceHeight)
            w = (int) Math.max(width, Math.round((double) height * sourceWidth / sourceHeight));
        else
            h = (int) Math.max(height, Math.round((double) width * sourceHeight / sourceWidth));
        return new Cover(w, h, (w - width) / 2, (h - height) / 2);
    }
}
