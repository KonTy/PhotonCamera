package com.particlesdevs.photoncamera.ui.camera;

/**
 * Pure logic for the stealth (black screen) recording indicator: a 1 s on / 1 s off blink and a
 * position that wanders over the whole screen so no OLED pixel stays lit.
 */
final class StealthDotPlanner {
    static final long BLINK_HALF_PERIOD_MS = 1000L;
    static final long MOVE_INTERVAL_MS = 90_000L;
    /** Keeps the dot (and its radius) inside the panel. */
    private static final float MARGIN = 0.08f;

    private StealthDotPlanner() {}

    enum Indicator { DOT, HIDDEN, WARNING }

    /** Recorder not running (stopped, errored or storage full) always shows a steady warning. */
    static Indicator indicator(boolean recording, long elapsedMs) {
        if (!recording) return Indicator.WARNING;
        return blinkOn(elapsedMs) ? Indicator.DOT : Indicator.HIDDEN;
    }

    static boolean blinkOn(long elapsedMs) {
        return (elapsedMs / BLINK_HALF_PERIOD_MS) % 2 == 0;
    }

    static int step(long elapsedMs) {
        return (int) (Math.max(0L, elapsedMs) / MOVE_INTERVAL_MS);
    }

    /** Normalized 0..1 position for a step; a (2,3) Halton sequence covers the screen evenly and never repeats. */
    static float[] position(int step) {
        float x = halton(step + 1, 2);
        float y = halton(step + 1, 3);
        return new float[] {MARGIN + x * (1f - 2 * MARGIN), MARGIN + y * (1f - 2 * MARGIN)};
    }

    private static float halton(int index, int base) {
        float f = 1f;
        float result = 0f;
        int i = index;
        while (i > 0) {
            f /= base;
            result += f * (i % base);
            i /= base;
        }
        return result;
    }
}
