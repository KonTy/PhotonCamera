package com.particlesdevs.photoncamera.capture;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Compare nearby frames of the same scene; cross-scene scores are only a hint. */
public final class PanoramaFrameQuality {
    // Sample high-contrast edges on the native Y plane. Compare the one-pixel gradient
    // with the wider step so broad blurred edges score below crisp ones. Ignore weak
    // gradients (ISO noise), padded rows and the outer edges of the lens.
    static double detail(java.nio.ByteBuffer y, int width, int height, int stride, int pixel) {
        double energy = 0, contrast = 0;
        for (int row = Math.max(3, height / 8); row < height - Math.max(3, height / 8); row += 7) {
            int base = y.position() + row * stride;
            for (int col = Math.max(3, width / 8); col < width - Math.max(3, width / 8); col += 7) {
                int p = base + col * pixel;
                for (int axis = 0; axis < 2; axis++) {
                    int d = axis == 0 ? pixel : stride;
                    int step = Math.abs((y.get(p + 3*d) & 255) - (y.get(p - 3*d) & 255));
                    if (step < 32) continue;
                    int edge = Math.abs((y.get(p + d) & 255) - (y.get(p - d) & 255));
                    energy += Math.min(edge, step) * Math.min(edge, step);
                    contrast += step * step;
                }
            }
        }
        return contrast > 0 ? energy / contrast : 0;
    }
    /** A frame sharper than this share of the sweep's median sharpness is kept. */
    static final double MIN_RELATIVE_SHARPNESS = 0.45d;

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

    /**
     * Below this sweep speed a preview grab is not motion blurred: low sharpness then means a
     * flat scene (sky, wall), so no slow-down hint is given.
     */
    static final double BLUR_SPEED_DPS = 25d;

    /**
     * Returns "blurred" as a slow-down hint only when the phone was turning fast and the frame is
     * clearly softer than the sweep so far; otherwise null.
     */
    public synchronized String hint(double sharpness, double angularSpeedDps) {
        if (!valid(sharpness) || !(angularSpeedDps >= BLUR_SPEED_DPS)) return null;
        if (accepted.size() >= 2 && sharpness < MIN_RELATIVE_SHARPNESS * median()) return "blurred";
        return null;
    }

    /**
     * True when a frame is clearly softer than the sweep so far (blurred), so it is taken again
     * at the same target. The phone is nearly still at a target, so low sharpness is blur or a
     * flat scene; the caller limits retakes so a flat wall cannot stall the sweep.
     */
    public synchronized boolean retake(double sharpness) {
        return valid(sharpness) && accepted.size() >= 1 && sharpness < 0.5d * median();
    }

    /** Records an admitted frame; undecodable (NaN/infinite) scores never enter the median. */
    public synchronized void accepted(double sharpness) {
        if (valid(sharpness)) accepted.add(sharpness);
    }

    private static boolean valid(double sharpness) {
        return !Double.isNaN(sharpness) && !Double.isInfinite(sharpness) && sharpness >= 0d;
    }

    private double median() {
        double[] values = new double[accepted.size()];
        for (int i = 0; i < values.length; i++) values[i] = accepted.get(i);
        Arrays.sort(values);
        return values[values.length / 2];
    }
}
