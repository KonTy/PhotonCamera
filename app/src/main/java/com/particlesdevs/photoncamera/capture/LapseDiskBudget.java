package com.particlesdevs.photoncamera.capture;

/** Free-space estimate for a timelapse run: per-frame stills plus the encoded clip. Warns at start, stops cleanly at the floor. */
public final class LapseDiskBudget {
    public static final long FLOOR_BYTES = 512L << 20;
    private static final long MIN_FRAME_BYTES = 1L << 20;

    private LapseDiskBudget() {}

    public static long estimateFrameBytes(int width, int height) {
        // JPEG/HEIC stills land near 1 byte per pixel at worst
        return Math.max(MIN_FRAME_BYTES, (long) width * height);
    }

    public static long estimateRunBytes(long frameBytes, int frames, long bitrateBps, int outputFps) {
        if (frameBytes <= 0 || frames <= 0 || outputFps <= 0 || bitrateBps < 0)
            throw new IllegalArgumentException("Invalid lapse budget input");
        long clip = bitrateBps / 8 * Math.max(1, frames / outputFps);
        return Math.addExact(Math.multiplyExact(frameBytes, (long) frames), clip);
    }

    /** True when the run is not expected to fit while leaving the floor free. */
    public static boolean shouldWarn(long freeBytes, long runBytes) {
        return freeBytes < 0 || freeBytes - runBytes < FLOOR_BYTES;
    }

    /** True when another shot would leave less than the floor free; unknown space (negative) never stops a run. */
    public static boolean mustStop(long freeBytes, long nextFrameBytes) {
        return freeBytes >= 0 && freeBytes - nextFrameBytes < FLOOR_BYTES;
    }
}
