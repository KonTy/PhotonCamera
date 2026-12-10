package com.particlesdevs.photoncamera.capture;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Per-frame blur and motion-during-exposure gate for sweep frames. */
public final class PanoramaFrameQuality {
    /** A frame sharper than this share of the sweep's median sharpness is kept. */
    static final double MIN_RELATIVE_SHARPNESS = 0.45d;
    /** Yaw drift between guidance sampling and shutter completion that smears the frame. */
    static final double MAX_YAW_DRIFT_DEGREES = 2.0d;

    private final List<Double> accepted = new ArrayList<>();

    /** Variance of the 4-neighbour Laplacian of an 8-bit luma image. */
    public static double sharpness(byte[] luma, int width, int height) {
        if (luma == null || width < 3 || height < 3 || luma.length < width * height) return 0d;
        double sum = 0d, sumSquares = 0d;
        long count = 0;
        for (int y = 1; y < height - 1; y++) {
            for (int x = 1; x < width - 1; x++) {
                int i = y * width + x;
                double laplacian = 4d * (luma[i] & 0xFF) - (luma[i - 1] & 0xFF)
                        - (luma[i + 1] & 0xFF) - (luma[i - width] & 0xFF) - (luma[i + width] & 0xFF);
                sum += laplacian;
                sumSquares += laplacian * laplacian;
                count++;
            }
        }
        double mean = sum / count;
        return sumSquares / count - mean * mean;
    }

    /** Returns null when the frame is usable, otherwise the rejection reason. */
    public synchronized String check(double sharpness, double yawDriftDegrees) {
        if (Math.abs(yawDriftDegrees) > MAX_YAW_DRIFT_DEGREES) return "moved_during_capture";
        if (accepted.size() >= 2 && sharpness < MIN_RELATIVE_SHARPNESS * median())
            return "blurred";
        return null;
    }

    public synchronized void accepted(double sharpness) {
        accepted.add(sharpness);
    }

    private double median() {
        double[] values = new double[accepted.size()];
        for (int i = 0; i < values.length; i++) values[i] = accepted.get(i);
        Arrays.sort(values);
        return values[values.length / 2];
    }
}
