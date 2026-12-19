package com.particlesdevs.photoncamera.processing.encoder;

import android.os.Build;

import androidx.annotation.Nullable;

/**
 * Constrained high-speed (CHS) sessions abort the OPPO CPH2841 vendor camera provider
 * (SIGABRT in CSLAcquireDeviceHW via SensorDevice::InitializeHardware, proven on both stock and
 * the self-built image, which spoofs the stock fingerprint). No production path may open one there.
 */
public final class HighSpeedGuard {
    static final String CPH2841_FINGERPRINT =
            "OPPO/CPH2841IN/OP627CL1:16/BP2A.250605.015/"
                    + "B.R4T2.29f5fc9-54e8c2-574b37:user/release-keys";
    public static final String REASON =
            "unsupported on this firmware: high-speed sessions crash the camera provider";

    private static volatile boolean debugOverride;

    private HighSpeedGuard() {}

    public static boolean blocked() {
        return !debugOverride && blocked(Build.FINGERPRINT);
    }

    static boolean blocked(@Nullable String fingerprint) {
        return CPH2841_FINGERPRINT.equals(fingerprint);
    }

    /** Debug-only: lets the gated DEBUG_PROBE broadcast run the HFR probes. */
    public static void setDebugOverride(boolean allow) {
        debugOverride = allow;
    }

    /** FPS mode (3 = 60 fps) a saved selection falls back to, or -1 when it needs no clamp. */
    public static int clampedFpsMode(boolean blocked, int savedFps) {
        return blocked && savedFps > 60 ? 3 : -1;
    }

    /** True when a saved slow-motion selection must be switched off. */
    public static boolean clearsSlowMotion(boolean blocked, boolean savedSlowMotion) {
        return blocked && savedSlowMotion;
    }
}
