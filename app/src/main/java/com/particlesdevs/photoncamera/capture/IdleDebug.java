package com.particlesdevs.photoncamera.capture;

import java.util.Locale;

/** Session-only A/B toggles for the idle Video session; set by the gated DEBUG_PROBE broadcast, never persisted. */
public final class IdleDebug {
    private static volatile boolean noRaw, fps30;

    private IdleDebug() {}

    public static boolean noRaw() { return noRaw; }

    public static boolean fps30() { return fps30; }

    /** baseline | noraw | fps30 | both; returns false for anything else. */
    public static boolean set(String variant) {
        if (variant == null) return false;
        switch (variant.trim().toLowerCase(Locale.ROOT)) {
            case "baseline": noRaw = false; fps30 = false; return true;
            case "noraw": noRaw = true; fps30 = false; return true;
            case "fps30": noRaw = false; fps30 = true; return true;
            case "both": noRaw = true; fps30 = true; return true;
            default: return false;
        }
    }
}
