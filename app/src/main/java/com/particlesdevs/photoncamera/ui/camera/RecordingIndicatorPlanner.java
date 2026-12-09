package com.particlesdevs.photoncamera.ui.camera;

/**
 * Pure logic for the screen-off recording indicator: a 1.5 s on / 0.5 s off blink and a
 * position that wanders over the whole screen so no OLED pixel stays lit.
 */
final class RecordingIndicatorPlanner {
    /** 1.5 s on / 0.5 s off so the dot is on screen most of the time and easy to spot. */
    static final long BLINK_ON_MS = 1500L;
    static final long BLINK_PERIOD_MS = 2000L;
    static final long MOVE_INTERVAL_MS = 90_000L;
    /** Keeps the dot (and its radius) inside the panel. */
    private static final float MARGIN = 0.08f;

    private RecordingIndicatorPlanner() {}

    enum Indicator { DOT, HIDDEN, WARNING }

    static final int RED = 0xFFFF0000;
    static final long WARNING_HALF_PERIOD_MS = 200L;
    static final long AUTO_EXIT_AFTER_STOP_MS = 6000L;

    /** The only thing the overlay may draw: one pure-red circle, or nothing. */
    static final class Frame {
        final boolean visible;
        final int color;
        final float radiusScale;
        Frame(boolean visible, int color, float radiusScale) {
            this.visible = visible; this.color = color; this.radiusScale = radiusScale;
        }
    }

    /** Recorder running: slow 1 s blink. Not running (stopped/error/full): fast blink of a larger dot. */
    static Indicator indicator(boolean recording, long elapsedMs) {
        if (!recording) return (elapsedMs / WARNING_HALF_PERIOD_MS) % 2 == 0
                ? Indicator.WARNING : Indicator.HIDDEN;
        return blinkOn(elapsedMs) ? Indicator.DOT : Indicator.HIDDEN;
    }

    static Frame frame(boolean recording, long elapsedMs) {
        Indicator i = indicator(recording, elapsedMs);
        if (i == Indicator.HIDDEN) return new Frame(false, RED, 1f);
        return new Frame(true, RED, i == Indicator.WARNING ? 1.6f : 1f);
    }

    static boolean shouldAutoExit(long stoppedForMs) {
        return stoppedForMs >= AUTO_EXIT_AFTER_STOP_MS;
    }

    static boolean blinkOn(long elapsedMs) {
        return Math.floorMod(elapsedMs, BLINK_PERIOD_MS) < BLINK_ON_MS;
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
