package com.particlesdevs.photoncamera.processing;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;

/** Cheap RAW sharpness score and burst reference/blur-drop policy. */
public final class FrameSharpness {
    public static final double DROP_RATIO = 0.5;
    public static final double NIGHT_DROP_RATIO = 0.7;
    public static final int MIN_KEEP = 3;
    public static final double NIGHT_MIN_KEEP_FRACTION = 0.6;
    private static final int STEP = 8;

    private FrameSharpness() {}

    /**
     * Mean squared same-colour gradient (pixels 2 apart) on a subsampled grid
     * of a tightly packed 16-bit RAW frame. Higher means sharper.
     */
    public static double gradientEnergy(ByteBuffer raw16, int width, int height) {
        if (raw16 == null || width < 8 || height < 8) return 0;
        ShortBuffer s = raw16.duplicate().order(ByteOrder.nativeOrder()).asShortBuffer();
        if (s.capacity() < width * height) return 0;
        double sum = 0;
        long n = 0;
        for (int y = 0; y < height - 2; y += STEP) {
            int row = y * width;
            for (int x = 0; x < width - 2; x += STEP) {
                int c = s.get(row + x) & 0xffff;
                int dx = (s.get(row + x + 2) & 0xffff) - c;
                int dy = (s.get(row + 2 * width + x) & 0xffff) - c;
                sum += (double) dx * dx + (double) dy * dy;
                n++;
            }
        }
        return n == 0 ? 0 : sum / n;
    }

    /** Same score on an LSB-first bit-packed frame, with a wider baseline (noise-robust at high ISO). */
    public static double gradientEnergyPacked(ByteBuffer packed, int bits, int width, int height) {
        if (packed == null || bits <= 0 || bits >= 16 || width < 16 || height < 16) return 0;
        ByteBuffer d = packed.duplicate();
        int mask = (1 << bits) - 1;
        double sum = 0;
        long n = 0;
        // 4x4 block means (all CFA colours) over an 8 px baseline: noise averages down, blur does not.
        final int dist = 8, blk = 4;
        for (int y = 0; y < height - dist - blk; y += STEP * 2) {
            for (int x = 0; x < width - dist - blk; x += STEP * 2) {
                double c = blockMean(d, bits, mask, width, x, y, blk);
                double dx = blockMean(d, bits, mask, width, x + dist, y, blk) - c;
                double dy = blockMean(d, bits, mask, width, x, y + dist, blk) - c;
                sum += dx * dx + dy * dy;
                n++;
            }
        }
        return n == 0 ? 0 : sum / n;
    }

    private static double blockMean(ByteBuffer d, int bits, int mask, int width, int x, int y, int blk) {
        int t = 0;
        for (int j = 0; j < blk; j++)
            for (int i = 0; i < blk; i++) t += packedAt(d, bits, mask, (y + j) * width + x + i);
        return (double) t / (blk * blk);
    }

    private static int packedAt(ByteBuffer d, int bits, int mask, int i) {
        long bit = (long) i * bits;
        int byteI = (int) (bit >> 3), sh = (int) (bit & 7);
        int v = 0;
        for (int k = 0; k < 3 && byteI + k < d.limit(); k++) v |= (d.get(byteI + k) & 0xFF) << (8 * k);
        return (v >> sh) & mask;
    }

    /** Scores n frames concurrently; result order matches the index order. */
    public static double[] scoreParallel(int n, java.util.function.IntToDoubleFunction score) {
        return java.util.stream.IntStream.range(0, n).parallel().mapToDouble(score).toArray();
    }

    /** Index of the highest score among eligible frames, or -1. */
    public static int sharpest(double[] scores, boolean[] eligible) {
        int best = -1;
        for (int i = 0; i < scores.length; i++) {
            if (!eligible[i]) continue;
            if (best < 0 || scores[i] > scores[best]) best = i;
        }
        return best;
    }

    /**
     * Marks clearly blurred frames (score below ratio of the best) for removal,
     * never dropping below minKeep frames or the last protected frame.
     */
    public static boolean[] blurredToDrop(double[] scores, boolean[] protectedFrame,
                                          double ratio, int minKeep) {
        boolean[] drop = new boolean[scores.length];
        double best = 0;
        for (double v : scores) best = Math.max(best, v);
        if (best <= 0) return drop;
        int remaining = scores.length;
        Integer[] order = new Integer[scores.length];
        for (int i = 0; i < order.length; i++) order[i] = i;
        java.util.Arrays.sort(order, (a, b) -> Double.compare(scores[a], scores[b]));
        for (int i : order) {
            if (remaining <= minKeep) break;
            if (protectedFrame[i] || scores[i] >= best * ratio) continue;
            drop[i] = true;
            remaining--;
        }
        return drop;
    }

    /**
     * Night blur gate: handheld long frames are all slightly soft and one noisy outlier can top the
     * scores, so compare with the 75th-percentile score and always keep the sharpest ~60%.
     */
    public static boolean[] nightBlurredToDrop(double[] scores, boolean[] protectedFrame, double ratio) {
        int n = scores.length;
        if (n == 0) return new boolean[0];
        double[] sorted = scores.clone();
        java.util.Arrays.sort(sorted);
        double ref = sorted[Math.min(n - 1, (int) Math.floor(0.75 * (n - 1)))];
        double[] capped = new double[n];
        for (int i = 0; i < n; i++) capped[i] = Math.min(scores[i], ref);
        return blurredToDrop(capped, protectedFrame, ratio, Math.max(MIN_KEEP, (int) Math.ceil(NIGHT_MIN_KEEP_FRACTION * n)));
    }

    public static final double STEADY_DROP_RATIO = 0.35;

    /** Steady hands: drop only frames far below the burst median, never leaving fewer than minKeep. */
    public static boolean[] steadyToDrop(double[] scores, boolean[] protectedFrame, double ratio, int minKeep) {
        int n = scores.length;
        boolean[] drop = new boolean[n];
        if (n == 0) return drop;
        double[] sorted = scores.clone();
        java.util.Arrays.sort(sorted);
        double median = sorted[n / 2];
        if (median <= 0) return drop;
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) order[i] = i;
        java.util.Arrays.sort(order, (a, b) -> Double.compare(scores[a], scores[b]));
        int remaining = n;
        for (int i : order) {
            if (remaining <= minKeep) break;
            if (protectedFrame[i] || scores[i] >= median * ratio) continue;
            drop[i] = true;
            remaining--;
        }
        return drop;
    }

    /** Burst frames differ by a few percent in ISO/shutter; only real brackets (>25%) are excluded. */
    public static boolean exposureComparable(float layerMpy, float minMpy) {
        return layerMpy <= minMpy * 1.25f;
    }

    /** Highest score over all frames, for logging next to the chosen reference. */
    public static int argmax(double[] scores) {
        boolean[] all = new boolean[scores.length];
        java.util.Arrays.fill(all, true);
        return sharpest(scores, all);
    }
}
