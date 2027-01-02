package com.particlesdevs.photoncamera.capture;

import java.util.Arrays;

/** Bounded frame-level luma normalization for already-owned Night-sky frames. */
public final class NightSkyTimelapseDeflicker {
    static final double REFERENCE_WEIGHT = 0.75;
    static final double MINIMUM_GAIN = 0.85;
    static final double MAXIMUM_GAIN = 1.15;
    static final double MINIMUM_MEAN_LUMA = 1e-6;

    private NightSkyTimelapseDeflicker() {}

    public static double[] gains(double[] meanLuma) {
        if (meanLuma == null || meanLuma.length < 2)
            throw new IllegalArgumentException("Night-sky deflicker requires at least two frames");
        double[] result = new double[meanLuma.length];
        double reference = meanLuma[0];
        if (!Double.isFinite(reference) || reference < 0 || reference > 1) {
            throw new IllegalArgumentException("Night-sky mean luma is invalid");
        }
        result[0] = 1.0;
        for (int index = 1; index < meanLuma.length; index++) {
            double current = meanLuma[index];
            if (!Double.isFinite(current) || current < 0 || current > 1)
                throw new IllegalArgumentException("Night-sky mean luma is invalid");
            // A black frame is left alone rather than failing the whole movie.
            if (current < MINIMUM_MEAN_LUMA) {
                result[index] = 1.0;
                continue;
            }
            if (reference < MINIMUM_MEAN_LUMA) reference = current;
            reference = REFERENCE_WEIGHT * reference
                    + (1.0 - REFERENCE_WEIGHT) * current;
            double gain = reference / Math.max(MINIMUM_MEAN_LUMA, current);
            result[index] = clamp(gain, MINIMUM_GAIN, MAXIMUM_GAIN);
        }
        return result;
    }

    public static double coefficientOfVariation(double[] values) {
        if (values == null || values.length < 2)
            throw new IllegalArgumentException("Night-sky variance needs at least two frames");
        double sum = 0;
        for (double value : values) {
            if (!Double.isFinite(value) || value <= 0)
                throw new IllegalArgumentException("Night-sky variance input is invalid");
            sum += value;
        }
        double mean = sum / values.length;
        double variance = 0;
        for (double value : values) variance += Math.pow(value - mean, 2);
        return Math.sqrt(variance / values.length) / mean;
    }

    static double[] correctedMeans(double[] means, double[] gains) {
        if (means == null || gains == null || means.length != gains.length)
            throw new IllegalArgumentException("Night-sky means and gains must match");
        double[] corrected = Arrays.copyOf(means, means.length);
        for (int index = 0; index < corrected.length; index++) {
            corrected[index] = Math.min(1.0, corrected[index] * gains[index]);
        }
        return corrected;
    }

    private static double clamp(double value, double low, double high) {
        return Math.max(low, Math.min(high, value));
    }
}
