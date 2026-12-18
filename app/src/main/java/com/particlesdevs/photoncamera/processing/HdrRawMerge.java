package com.particlesdevs.photoncamera.processing;

import java.nio.ByteBuffer;
import java.nio.ShortBuffer;
import java.util.stream.IntStream;

/**
 * Exposure-normalised merge of bracketed Bayer frames into one extended-range 16-bit linear RAW,
 * built for 200 MP where float accumulators (2 x 800 MB) do not fit. The metered frame (frame 0)
 * becomes the output in place: each pixel holds the running weighted mean of the normalised
 * values, encoded as outBlack + n * scale. A 1-byte-per-pixel side buffer keeps the quantised
 * weight sum (bits 0-6) and whether the metered sample was clipped (bit 7). Each further frame is
 * folded in once and can be freed right after, so the peak is reference + weights + one frame.
 * Ghost rejection compares against the running mean, which starts at the metered value and only
 * moves by samples consistent with it.
 */
public final class HdrRawMerge {
    public static final float CLIP = 0.9f;
    static final float KNEE = 0.75f;
    static final float FLOOR = 0.002f;
    static final float LOW_KNEE = 0.05f;
    static final int MAX_FRAME_WEIGHT = 25;
    static final int CLIPPED = 0x80;
    static final int WEIGHT_MASK = 0x7f;
    public static final double GHOST_K = 4.0;
    public static final double READ_VARIANCE = 16.0;
    private static final int BAND = 64;

    private HdrRawMerge() {
    }

    /** Output encoding chosen so the darkest frame's white still fits 16 bits. */
    public static final class Plan {
        public final int black;
        public final int white;
        public final double range;
        public final double scale;
        public final int outBlack;
        public final int outWhite;

        /** @param multipliers planned exposure products relative to the metered frame */
        public Plan(int black, int white, double[] multipliers) {
            double min = 1;
            for (double m : multipliers) if (m > 0) min = Math.min(min, m);
            this.black = black;
            this.white = white;
            range = (white - black) / min;
            scale = 65535.0 / (black + range);
            outBlack = (int) Math.round(black * scale);
            outWhite = 65535;
        }

        public int encode(double normalised) {
            double n = Math.max(0, Math.min(range, normalised));
            return (int) Math.max(0, Math.min(65535, Math.round(outBlack + n * scale)));
        }

        public double decode(int value) {
            return (value - outBlack) / scale;
        }
    }

    /** Hat weight of a sample at fraction t of its white level: 0 when clipped or near black. */
    public static float hat(float t) {
        if (t >= CLIP || t <= FLOOR) return 0;
        float low = Math.min(1, (t - FLOOR) / (LOW_KNEE - FLOOR));
        float high = t > KNEE ? (CLIP - t) / (CLIP - KNEE) : 1;
        return Math.min(low, high);
    }

    /** Quantised weight: hat times relative SNR (longer exposure, up to 4x metered, counts more). */
    public static int weight(int value, int black, int white, double multiplier) {
        float h = hat((value - black) / (float) (white - black));
        if (h <= 0) return 0;
        double snr = Math.min(4, Math.max(0, multiplier)) / 4;
        return Math.max(1, (int) Math.round(h * snr * MAX_FRAME_WEIGHT));
    }

    public static boolean clipped(int value, int black, int white) {
        return value - black >= CLIP * (white - black);
    }

    /** True when sample n (multiplier m) disagrees with the reference mean beyond the noise. */
    public static boolean ghost(double mean, double n, double multiplier) {
        double refVariance = Math.max(mean, 0) + READ_VARIANCE;
        double variance = (Math.max(n * multiplier, 0) + READ_VARIANCE) / (multiplier * multiplier);
        double d = n - mean;
        return d * d > GHOST_K * GHOST_K * (refVariance + variance);
    }

    /** Encodes the metered frame in place and initialises the weight buffer. */
    public static void initReference(Plan plan, ShortBuffer reference, ByteBuffer weights, int count) {
        parallel(count, (from, to) -> {
            for (int i = from; i < to; i++) {
                int v = reference.get(i) & 0xffff;
                int w = weight(v, plan.black, plan.white, 1);
                int flags = clipped(v, plan.black, plan.white) ? CLIPPED : 0;
                reference.put(i, (short) plan.encode(v - plan.black));
                weights.put(i, (byte) (flags | w));
            }
        });
    }

    /** Folds one frame (black/white of that frame, exposure multiplier vs. metered) into the output. */
    public static void merge(Plan plan, ShortBuffer reference, ByteBuffer weights, ShortBuffer frame,
                             int black, int white, double multiplier, int count) {
        parallel(count, (from, to) -> {
            for (int i = from; i < to; i++) {
                int v = frame.get(i) & 0xffff;
                int packed = weights.get(i) & 0xff;
                int sum = packed & WEIGHT_MASK;
                boolean refClipped = (packed & CLIPPED) != 0;
                double n = (v - black) / multiplier;
                int q = weight(v, black, white, multiplier);
                int out = reference.get(i) & 0xffff;
                double mean = plan.decode(out);
                if (q > 0 && sum > 0 && !refClipped && ghost(mean, n, multiplier)) q = 0;
                if (q > 0) {
                    double merged = sum == 0 ? n : (mean * sum + n * q) / (sum + q);
                    reference.put(i, (short) plan.encode(merged));
                    weights.put(i, (byte) ((packed & CLIPPED) | Math.min(WEIGHT_MASK, sum + q)));
                } else if (sum == 0 && refClipped && clipped(v, black, white)) {
                    // Clipped everywhere so far: keep the largest lower bound.
                    reference.put(i, (short) Math.max(out, plan.encode(n)));
                }
            }
        });
    }

    interface Band {
        void run(int from, int to);
    }

    private static void parallel(int count, Band band) {
        int bands = (count + BAND * 1024 - 1) / (BAND * 1024);
        IntStream.range(0, bands).parallel().forEach(b -> {
            int from = b * BAND * 1024;
            band.run(from, Math.min(count, from + BAND * 1024));
        });
    }
}
