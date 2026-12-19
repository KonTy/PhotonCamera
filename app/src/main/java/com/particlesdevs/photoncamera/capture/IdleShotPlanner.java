package com.particlesdevs.photoncamera.capture;

/**
 * Decides whether the camera pipeline should idle between interval shots. A long gap stops the
 * repeating preview request and wakes it one warm-up before the shot so AE/AF can converge.
 */
public final class IdleShotPlanner {
    /** Lead time to restart the stream before a shot so exposure and focus settle. */
    public static final long WARMUP_MS = 1_500L;
    /** Shortest sleep that is worth the stop/restart cost. */
    public static final long MIN_SLEEP_MS = 2_000L;

    private IdleShotPlanner() {}

    /** Milliseconds to sleep with the stream stopped before waking, or 0 to keep streaming. */
    public static long sleepMs(long delayUntilShotMs) {
        long sleep = delayUntilShotMs - WARMUP_MS;
        return sleep >= MIN_SLEEP_MS ? sleep : 0L;
    }
}
