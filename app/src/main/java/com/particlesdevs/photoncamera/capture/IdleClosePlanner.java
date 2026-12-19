package com.particlesdevs.photoncamera.capture;

/** Decides whether a long interval gap should close the camera device instead of only stopping the stream. */
public final class IdleClosePlanner {
    /** Shortest remaining wait worth a full close/reopen; a 60 s interval leaves about 55 s after the shot. */
    public static final long MIN_GAP_MS = 50_000L;
    /** Reopen lead: device open, session configure and AE/AF convergence. */
    public static final long REOPEN_LEAD_MS = 4_000L;

    private IdleClosePlanner() {}

    /** Milliseconds to keep the device closed, or 0 to keep it open. The setting is off by default. */
    public static long closedMs(boolean enabled, boolean recordingVideo, long delayUntilShotMs) {
        if (!enabled || recordingVideo || delayUntilShotMs < MIN_GAP_MS) return 0L;
        return delayUntilShotMs - REOPEN_LEAD_MS;
    }

    /** A stop while the device is closed between shots must reopen it so the camera stays usable. */
    public static boolean reopenOnStop(boolean deviceClosed, boolean cameraResumed, boolean closing) {
        return deviceClosed && cameraResumed && !closing;
    }
}
