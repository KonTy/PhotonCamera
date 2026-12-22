package com.particlesdevs.photoncamera.processing.encoder;

import android.os.Build;

import androidx.annotation.Nullable;

/**
 * Constrained high-speed (CHS) sessions abort the OPPO CPH2841 vendor camera provider
 * (SIGABRT in CSLAcquireDeviceHW via SensorDevice::InitializeHardware, proven on both stock and
 * the self-built image, which spoofs the stock fingerprint). No production path may open one there.
 */
public final class HighSpeedGuard {
    public static final String REASON =
            "unsupported on this firmware: high-speed sessions crash the camera provider";

    private HighSpeedGuard() {}

    public static boolean blocked() {
        return blocked(Build.FINGERPRINT) || VideoModeSupport.halHfrBroken();
    }

    /**
     * Slow motion uses only constrained high-speed sessions, which work once the OS image selects a
     * high-rate sensor mode for them and says so. Ordinary high-rate sessions stay blocked.
     */
    public static boolean slowMotionBlocked() {
        return blocked() && !osSelectsSensorMode();
    }

    private static boolean osSelectsSensorMode() {
        try {
            return "1".equals(Class.forName("android.os.SystemProperties")
                    .getMethod("get", String.class).invoke(null, "ro.lighthouse.camera.hfr_modes"));
        } catch (Exception e) {
            return false;
        }
    }

    static boolean blocked(@Nullable String fingerprint) {
        return GeneratedVideoProfiles.brokenFirmware(fingerprint);
    }

    /** FPS mode (3 = 60 fps) a saved selection falls back to, or -1 when it needs no clamp. */
    public static int clampedFpsMode(boolean blocked, int savedFps) {
        int max = VideoProfile.current().regularMax();
        return blocked && savedFps > max ? VideoModeSupport.modeForFps(max) : -1;
    }

    /** True when a saved slow-motion selection must be switched off. */
    public static boolean clearsSlowMotion(boolean blocked, boolean savedSlowMotion) {
        return blocked && savedSlowMotion;
    }
}
