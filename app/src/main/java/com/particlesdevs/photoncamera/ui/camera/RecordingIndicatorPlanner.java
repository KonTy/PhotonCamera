package com.particlesdevs.photoncamera.ui.camera;

/**
 * Pure logic for the screen-off recording indicator: a 1.5 s on / 0.5 s off blink and a
 * position that wanders over the whole screen so no OLED pixel stays lit.
 */
final class RecordingIndicatorPlanner {
    /** 1.5 s on / 0.5 s off so the dot is on screen most of the time and easy to spot. */
    static final long BLINK_ON_MS = 1500L;
    static final long BLINK_PERIOD_MS = 2000L;
    static final long MOVE_INTERVAL_MS = 25_000L;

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
        return new Frame(true, RED, i == Indicator.WARNING ? 6f : 1f);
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

    /** Corner zone: the dot sits within this fraction of the width/height from an edge, past the rounded corner. */
    static final float ZONE_INNER = 0.12f;
    static final float ZONE_OUTER = 0.04f;

    /** Corner (0..3) shown at a step; never the same corner twice in a row. */
    static int corner(int step) {
        int c = 0;
        for (int i = 0; i <= step; i++) c = i == 0 ? 0 : (c + 1 + (int) ((i * 2654435761L >>> 7) % 3)) % 4;
        return c;
    }

    /** Normalized 0..1 position for a step: a corner zone with Halton jitter, so no pixel repeats. */
    static float[] position(int step) {
        int c = corner(step);
        float jx = ZONE_OUTER + halton(step + 1, 2) * (ZONE_INNER - ZONE_OUTER);
        float jy = ZONE_OUTER + halton(step + 1, 3) * (ZONE_INNER - ZONE_OUTER);
        return new float[] {(c & 1) == 0 ? jx : 1f - jx, (c & 2) == 0 ? jy : 1f - jy};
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
