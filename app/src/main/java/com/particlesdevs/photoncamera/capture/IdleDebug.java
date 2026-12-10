package com.particlesdevs.photoncamera.capture;

import java.util.Locale;

/**
 * Idle Video preview cap (candidate, on by default): a 60 fps selection previews at 30 fps while not
 * recording; the selected rate is restored by the record-start request, not by a new session.
 * Session-only A/B toggles for the idle Video session; set by the gated DEBUG_PROBE broadcast, never persisted. */
public final class IdleDebug {
    private static volatile boolean noRaw, fps30 = true;

    private IdleDebug() {}

    public static boolean noRaw() { return noRaw; }

    public static boolean fps30() { return fps30; }

    /** Capped idle fps for the ordinary Video preview, or 0 when the selected rate must be used unchanged. */
    public static int idleCapFps(boolean video, boolean recording, int fpsMode) {
        return fps30 && video && !recording && fpsMode == 3 ? 30 : 0;
    }

    /** default (cap on) | baseline (cap off) | noraw | fps30 | both; returns false for anything else. */
    public static boolean set(String variant) {
        if (variant == null) return false;
        switch (variant.trim().toLowerCase(Locale.ROOT)) {
            case "default": noRaw = false; fps30 = true; return true;
            case "baseline": noRaw = false; fps30 = false; return true;
            case "noraw": noRaw = true; fps30 = false; return true;
            case "fps30": noRaw = false; fps30 = true; return true;
            case "both": noRaw = true; fps30 = true; return true;
            default: return false;
        }
    }
}
