package com.particlesdevs.photoncamera.capture;

/** Decides when an uncapped hyperlapse recording must stop so the file can be finalized and kept. */
public final class HyperlapseRecordingGuard {
    /** What a render needs free before it starts. */
    public static final long RENDER_MIN_FREE_BYTES = 512L << 20;
    /** The render minimum plus room for the rendered and joined result of a multi-hour take. */
    static final long STORAGE_RESERVE_BYTES = RENDER_MIN_FREE_BYTES + (1L << 30);
    static final int MIN_BATTERY_PERCENT = 3;

    private HyperlapseRecordingGuard() { }

    /** Returns null to keep recording, else a short reason; free space of -1 means unknown. */
    public static String stopReason(long freeBytes, long bitrateBps, int batteryPercent, boolean charging) {
        if (!charging && batteryPercent <= MIN_BATTERY_PERCENT) return "battery low";
        long needed = STORAGE_RESERVE_BYTES + Math.max(0, bitrateBps) / 8 * 10;
        if (freeBytes >= 0 && freeBytes < needed) return "storage low";
        return null;
    }
}
