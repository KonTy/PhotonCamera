package com.particlesdevs.photoncamera.capture;

/** Decides whether a long interval gap should close the camera device instead of only stopping the stream. */
public final class IdleClosePlanner {
    /** Shortest gap worth a full close/reopen. */
    public static final long MIN_GAP_MS = 60_000L;
    /** Reopen lead: device open, session configure and AE/AF convergence. */
    public static final long REOPEN_LEAD_MS = 4_000L;

    private IdleClosePlanner() {}

    /** Milliseconds to keep the device closed, or 0 to keep it open. The setting is off by default. */
    public static long closedMs(boolean enabled, boolean recordingVideo, long delayUntilShotMs) {
        if (!enabled || recordingVideo || delayUntilShotMs < MIN_GAP_MS) return 0L;
        return delayUntilShotMs - REOPEN_LEAD_MS;
    }
}
