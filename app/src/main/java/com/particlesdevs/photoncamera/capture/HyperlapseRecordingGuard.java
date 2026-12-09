package com.particlesdevs.photoncamera.capture;

/** Decides when an uncapped hyperlapse recording must stop so the file can be finalized and kept. */
public final class HyperlapseRecordingGuard {
    static final long STORAGE_RESERVE_BYTES = 300L << 20;
    static final int MIN_BATTERY_PERCENT = 3;

    private HyperlapseRecordingGuard() { }

    /** Returns null to keep recording, else a short reason; free space of -1 means unknown. */
    public static String stopReason(long freeBytes, long bitrateBps, int batteryPercent, boolean charging) {
        if (!charging && batteryPercent <= MIN_BATTERY_PERCENT) return "battery low";
        // Keep room for a few more seconds of video plus the render's scratch frames.
        long needed = STORAGE_RESERVE_BYTES + Math.max(0, bitrateBps) / 8 * 10;
        if (freeBytes >= 0 && freeBytes < needed) return "storage low";
        return null;
    }
}
