package com.particlesdevs.photoncamera.capture;

/**
 * Bounded frame-level luma normalization for ordinary timelapse and hyperlapse frames. Each frame
 * is pulled toward a centered moving average of the sequence, so frame-to-frame exposure flicker
 * is removed while slow real changes (sunset, entering a forest) are kept.
 */
public final class LapseDeflicker {
    static final int AVERAGE_RADIUS = 4;
    static final double MINIMUM_GAIN = 0.8;
    static final double MAXIMUM_GAIN = 1.25;
    static final double MINIMUM_MEAN_LUMA = 1e-4;

    private LapseDeflicker() {}

    /** Per-frame gains; frames with unusable luma (black, NaN) get a gain of 1. */
    public static double[] gains(double[] meanLuma) {
        if (meanLuma == null) throw new IllegalArgumentException("Deflicker luma is required");
        int n = meanLuma.length;
        double[] gains = new double[n];
        for (int i = 0; i < n; i++) {
            gains[i] = 1.0;
            if (!usable(meanLuma[i])) continue;
            double sum = 0;
            int count = 0;
            for (int j = Math.max(0, i - AVERAGE_RADIUS); j <= Math.min(n - 1, i + AVERAGE_RADIUS); j++) {
                if (usable(meanLuma[j])) { sum += meanLuma[j]; count++; }
            }
            gains[i] = Math.max(MINIMUM_GAIN, Math.min(MAXIMUM_GAIN, sum / count / meanLuma[i]));
        }
        return gains;
    }

    private static boolean usable(double luma) {
        return Double.isFinite(luma) && luma >= MINIMUM_MEAN_LUMA && luma <= 1.0;
    }
}
