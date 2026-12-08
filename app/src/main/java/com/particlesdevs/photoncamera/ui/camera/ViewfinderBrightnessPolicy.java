package com.particlesdevs.photoncamera.ui.camera;

/**
 * Chooses the window brightness while the viewfinder is on screen. The system auto-brightness
 * curve can drop to a few nits when the user turns away from the light, which makes the
 * viewfinder unreadable mid-shot. This policy follows ambient light upwards at once but only
 * lets the screen dim after the light stayed lower for {@link #DROP_AFTER_MS}, and never below
 * {@link #FLOOR}.
 */
final class ViewfinderBrightnessPolicy {
    static final String MODE_SYSTEM = "system";
    static final String MODE_STEADY = "steady";
    static final String MODE_MAX = "max";
    /** Freezes the brightness the screen had when the camera opened. */
    static final String MODE_KEEP = "keep";

    /** Value that leaves the brightness to the system. */
    static final float NO_OVERRIDE = -1f;
    static final float FLOOR = 0.4f;
    static final float INITIAL = 0.5f;
    static final long DROP_AFTER_MS = 60_000L;

    private static final float LUX_FOR_FLOOR = 10f;
    private static final float LUX_FOR_FULL = 1000f;

    private final String mode;
    private float held = Float.NaN;
    private float windowPeak;
    private long lowSinceMs = -1;

    private final float kept;

    ViewfinderBrightnessPolicy(String mode) {
        this(mode, NO_OVERRIDE);
    }

    /** {@code current} is the brightness (0..1) at camera open, or negative if unknown. */
    ViewfinderBrightnessPolicy(String mode, float current) {
        this.mode = MODE_MAX.equals(mode) || MODE_SYSTEM.equals(mode) || MODE_KEEP.equals(mode)
                ? mode : MODE_STEADY;
        this.kept = current >= 0f ? Math.min(1f, Math.max(0.01f, current)) : INITIAL;
    }

    /** Brightness to request before the first light reading arrives. */
    float initial() {
        return override(INITIAL);
    }

    /** Feeds a light reading and returns the brightness to request (0..1 or {@link #NO_OVERRIDE}). */
    float onLux(float lux, long nowMs) {
        if (!MODE_STEADY.equals(mode)) {
            return override(INITIAL);
        }
        float target = targetFor(lux);
        if (Float.isNaN(held) || target >= held) {
            held = Float.isNaN(held) ? Math.max(target, FLOOR) : target;
            lowSinceMs = -1;
            return held;
        }
        if (lowSinceMs < 0) {
            lowSinceMs = nowMs;
            windowPeak = target;
        } else {
            windowPeak = Math.max(windowPeak, target);
        }
        if (nowMs - lowSinceMs >= DROP_AFTER_MS) {
            held = windowPeak;
            lowSinceMs = -1;
        }
        return held;
    }

    private float override(float steadyInitial) {
        if (MODE_SYSTEM.equals(mode)) {
            return NO_OVERRIDE;
        }
        if (MODE_KEEP.equals(mode)) {
            return kept;
        }
        return MODE_MAX.equals(mode) ? 1f : steadyInitial;
    }

    static float targetFor(float lux) {
        if (!(lux > LUX_FOR_FLOOR)) {
            return FLOOR;
        }
        if (lux >= LUX_FOR_FULL) {
            return 1f;
        }
        double t = Math.log(lux / LUX_FOR_FLOOR) / Math.log(LUX_FOR_FULL / LUX_FOR_FLOOR);
        return (float) (FLOOR + (1f - FLOOR) * t);
    }
}
