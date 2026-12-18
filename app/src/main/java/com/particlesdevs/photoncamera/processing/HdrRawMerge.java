package com.particlesdevs.photoncamera.processing;

import java.nio.ByteBuffer;
import java.nio.ShortBuffer;
import java.util.stream.IntStream;

/**
 * Exposure-normalised merge of bracketed RGGB frames into one extended-range 16-bit linear RAW,
 * built for 200 MP where float accumulators (2 x 800 MB) do not fit. The metered frame (frame 0)
 * becomes the output in place: each pixel holds the weighted mean of the normalised values,
 * encoded as outBlack + n * scale, and a 1-byte side buffer keeps the quantised weight sum
 * (bits 0-6) and whether the quad was clipped in every frame so far (bit 7).
 *
 * <p>Weights are decided per 2x2 Bayer quad so the colours of a quad always come from the same
 * frames: w = hat(brightest sample of the quad) x exposure multiplier (longer exposure, less
 * noise), and any clipped sample drops the frame for the whole quad. Ghost rejection is off unless
 * the plan carries a noise model.
 */
public final class HdrRawMerge {
    public static final float CLIP = 0.9f;
    static final float KNEE = 0.7f;
    static final float FLOOR = 0.002f;
    static final float LOW_KNEE = 0.02f;
    /** Total quantised weight of all frames; fits the 7-bit sum. */
    static final int TOTAL_WEIGHT = 120;
    static final int CLIPPED = 0x80;
    static final int WEIGHT_MASK = 0x7f;
    public static final double GHOST_K = 4.0;
    private static final int BAND_ROWS = 64;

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
        final double weightScale;
        /** Noise model variance = noiseA * signal + noiseB (DN above black); negative = no ghost test. */
        double noiseA = -1, noiseB;

        /** @param multipliers planned exposure products relative to the metered frame */
        public Plan(int black, int white, double[] multipliers) {
            double min = 1, sum = 0;
            for (double m : multipliers) {
                if (m > 0) {
                    min = Math.min(min, m);
                    sum += m;
                }
            }
            this.black = black;
            this.white = white;
            range = (white - black) / min;
            scale = 65535.0 / (black + range);
            outBlack = (int) Math.round(black * scale);
            outWhite = 65535;
            weightScale = TOTAL_WEIGHT / Math.max(1e-9, sum);
        }

        /** Enables ghost rejection against the running mean with this sensor noise model. */
        public Plan withNoise(double a, double b) {
            noiseA = a;
            noiseB = b;
            return this;
        }

        public int encode(double normalised) {
            double n = Math.max(0, Math.min(range, normalised));
            return (int) Math.max(0, Math.min(65535, Math.round(outBlack + n * scale)));
        }

        public double decode(int value) {
            return (value - outBlack) / scale;
        }

        /** Quantised weight of a quad with hat h in a frame with exposure multiplier m. */
        int weight(float h, double multiplier) {
            if (h <= 0) return 0;
            return Math.max(1, (int) Math.round(h * multiplier * weightScale));
        }
    }

    /**
     * Sensor noise model in DN above black from the DNG / Camera2 noise profile (per CFA channel
     * S, O pairs on signal normalised to [0, 1] of white - black): variance = a * dn + b.
     * Channels are averaged; returns null without a profile.
     */
    public static double[] noiseModelDn(double[] profile, int black, int white) {
        if (profile == null || profile.length < 2) return null;
        double s = 0, o = 0;
        int n = profile.length / 2;
        for (int c = 0; c < n; c++) {
            s += profile[2 * c];
            o += profile[2 * c + 1];
        }
        double range = white - black;
        return new double[]{s / n * range, o / n * range * range};
    }

    /** Smooth hat weight of a sample at fraction t of its white level: 0 when clipped or near black. */
    public static float hat(float t) {
        if (t >= CLIP || t <= FLOOR) return 0;
        float low = Math.min(1, (t - FLOOR) / (LOW_KNEE - FLOOR));
        float high = t > KNEE ? (CLIP - t) / (CLIP - KNEE) : 1;
        return Math.min(low, high);
    }

    public static boolean clipped(int value, int black, int white) {
        return value - black >= CLIP * (white - black);
    }

    /** True when sample n (multiplier m) disagrees with the mean beyond the noise model. */
    static boolean ghost(Plan plan, double mean, double n, double multiplier) {
        if (plan.noiseA < 0) return false;
        double refVariance = plan.noiseA * Math.max(mean, 0) + plan.noiseB;
        double variance = (plan.noiseA * Math.max(n * multiplier, 0) + plan.noiseB) / (multiplier * multiplier);
        double d = n - mean;
        return d * d > GHOST_K * GHOST_K * (refVariance + variance);
    }

    /** Quad hat (from its brightest sample) or -1 when any sample of the quad is clipped. */
    private static float quadHat(ShortBuffer s, int i00, int i01, int i10, int i11, int black, int white) {
        int max = Math.max(Math.max(s.get(i00) & 0xffff, s.get(i01) & 0xffff),
                Math.max(s.get(i10) & 0xffff, s.get(i11) & 0xffff));
        if (clipped(max, black, white)) return -1;
        return hat((max - black) / (float) (white - black));
    }

    /** Encodes the metered frame in place and initialises the weight buffer. */
    public static void initReference(Plan plan, ShortBuffer reference, ByteBuffer weights, int width, int height) {
        quads(width, height, (i00, i01, i10, i11) -> {
            float h = quadHat(reference, i00, i01, i10, i11, plan.black, plan.white);
            int w = h < 0 ? 0 : plan.weight(h, 1);
            int flags = h < 0 ? CLIPPED : 0;
            for (int i : unique(i00, i01, i10, i11)) {
                int v = reference.get(i) & 0xffff;
                reference.put(i, (short) plan.encode(v - plan.black));
                weights.put(i, (byte) (flags | w));
            }
        });
    }

    /** Folds one frame (black/white of that frame, exposure multiplier vs. metered) into the output. */
    public static void merge(Plan plan, ShortBuffer reference, ByteBuffer weights, ShortBuffer frame,
                             int black, int white, double multiplier, int width, int height) {
        quads(width, height, (i00, i01, i10, i11) -> {
            float h = quadHat(frame, i00, i01, i10, i11, black, white);
            int q = h < 0 ? 0 : plan.weight(h, multiplier);
            int packed = weights.get(i00) & 0xff;
            int sum = packed & WEIGHT_MASK;
            boolean allClipped = (packed & CLIPPED) != 0;
            int[] idx = unique(i00, i01, i10, i11);
            if (q > 0 && sum > 0 && plan.noiseA >= 0) {
                for (int i : idx) {
                    double n = ((frame.get(i) & 0xffff) - black) / multiplier;
                    if (ghost(plan, plan.decode(reference.get(i) & 0xffff), n, multiplier)) {
                        q = 0;
                        break;
                    }
                }
            }
            if (q > 0) {
                int total = Math.min(WEIGHT_MASK, sum + q);
                for (int i : idx) {
                    double n = ((frame.get(i) & 0xffff) - black) / multiplier;
                    double merged = sum == 0 ? n : (plan.decode(reference.get(i) & 0xffff) * sum + n * q) / (sum + q);
                    reference.put(i, (short) plan.encode(merged));
                    weights.put(i, (byte) total);
                }
            } else if (sum == 0 && allClipped) {
                // Clipped in every frame so far: saturate the whole quad so it develops white, not tinted.
                boolean stillClipped = h < 0;
                for (int i : idx) {
                    if (stillClipped) reference.put(i, (short) plan.encode(plan.range));
                    weights.put(i, (byte) (stillClipped ? CLIPPED : 0));
                }
            }
        });
    }

    private static int[] unique(int i00, int i01, int i10, int i11) {
        if (i00 != i01 && i00 != i10) return new int[]{i00, i01, i10, i11};
        if (i00 == i01 && i00 == i10) return new int[]{i00};
        return i00 == i01 ? new int[]{i00, i10} : new int[]{i00, i01};
    }

    /**
     * Diagnostics: mean of the last {@code strip} columns against the {@code strip} columns left of
     * them, sampled every 16th row, to spot edge artefacts in a single frame.
     */
    public static double[] edgeMeans(ShortBuffer s, int width, int height, int strip) {
        double edge = 0, inner = 0;
        long n = 0;
        for (int y = 0; y < height; y += 16) {
            for (int x = width - strip; x < width; x++) edge += s.get(y * width + x) & 0xffff;
            for (int x = width - 2 * strip; x < width - strip; x++) inner += s.get(y * width + x) & 0xffff;
            n += strip;
        }
        return new double[]{edge / Math.max(1, n), inner / Math.max(1, n)};
    }

    interface Quad {
        void run(int i00, int i01, int i10, int i11);
    }

    /** Visits every 2x2 quad (odd trailing rows/columns pair with themselves) in parallel row bands. */
    private static void quads(int width, int height, Quad quad) {
        int bands = (height + BAND_ROWS - 1) / BAND_ROWS;
        IntStream.range(0, bands).parallel().forEach(b -> {
            int y0 = b * BAND_ROWS, y1 = Math.min(height, y0 + BAND_ROWS);
            for (int y = y0; y < y1; y += 2) {
                int yb = Math.min(height - 1, y + 1);
                for (int x = 0; x < width; x += 2) {
                    int xb = Math.min(width - 1, x + 1);
                    quad.run(y * width + x, y * width + xb, yb * width + x, yb * width + xb);
                }
            }
        });
    }
}
