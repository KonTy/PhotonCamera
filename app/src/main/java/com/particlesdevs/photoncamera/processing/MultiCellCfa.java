package com.particlesdevs.photoncamera.processing;

import java.nio.ShortBuffer;
import java.util.stream.IntStream;

/**
 * Multi-cell CFA handling for sensors whose full-resolution RAW is not a standard Bayer mosaic.
 * A frame with cell size {@code c} has c x c blocks of one colour arranged RGGB with period 2c
 * (c = 4: 16-cell "Quad-Quad", c = 2: Quad-Bayer). Colours are 0 = R, 1 = G, 2 = B.
 *
 * <p>The remosaic is luminance guided: every pixel is white-balanced by the frame's colour means
 * into a full-resolution luminance estimate; a missing colour is that luminance times the local
 * ratio of the wanted colour to the site's colour, measured in period-sized windows shifted along the direction with the smaller
 * luminance gradient (edge directed). Native-colour sites keep their own flat-fielded sample.
 */
public final class MultiCellCfa {
    public static final int R = 0, G = 1, B = 2;
    private static final int TILE = 256;

    private MultiCellCfa() {
    }

    public static int color(int x, int y, int cell) {
        int bx = (x / cell) & 1, by = (y / cell) & 1;
        return bx == by ? (bx == 0 ? R : B) : G;
    }

    /** Standard RGGB Bayer colour of a site. */
    public static int bayer(int x, int y) {
        return color(x, y, 1);
    }

    /** DNG CFAPattern of one (2 cell)^2 repeat, row-major. */
    public static byte[] pattern(int cell) {
        int p = 2 * cell;
        byte[] out = new byte[p * p];
        for (int y = 0; y < p; y++) for (int x = 0; x < p; x++) out[y * p + x] = (byte) color(x, y, cell);
        return out;
    }

    /** Per-position flat-field gains of one CFA period and the colour means after them. */
    public static final class Stats {
        public final int cell;
        /** (2 cell)^2 gains, row-major within the period. */
        public final float[] gains;
        /** Mean signal above black per colour, after gains. */
        public final float[] colorMean;

        Stats(int cell, float[] gains, float[] colorMean) {
            this.cell = cell;
            this.gains = gains;
            this.colorMean = colorMean;
        }

        float gain(int x, int y) {
            int p = 2 * cell;
            return gains[(y % p) * p + (x % p)];
        }
    }

    /**
     * Measures the per-position response inside each colour block (PD / gain sub-pattern) on a
     * sparse grid of periods, ignoring clipped and near-black samples, and returns gains that pull
     * every position to its colour mean.
     */
    public static Stats measure(ShortBuffer in, int width, int height, int stride, int cell,
                                int black, int white) {
        int p = 2 * cell;
        int periodsX = width / p, periodsY = height / p;
        int step = Math.max(1, (int) Math.sqrt((double) periodsX * periodsY / 40_000.0));
        double[] sum = new double[p * p];
        long[] count = new long[p * p];
        int clip = black + (int) ((white - black) * 0.95);
        for (int py = 0; py < periodsY; py += step) {
            for (int px = 0; px < periodsX; px += step) {
                for (int y = 0; y < p; y++) {
                    int row = (py * p + y) * stride + px * p;
                    for (int x = 0; x < p; x++) {
                        int v = in.get(row + x) & 0xFFFF;
                        if (v >= clip || v <= black) continue;
                        sum[y * p + x] += v - black;
                        count[y * p + x]++;
                    }
                }
            }
        }
        double[] colorSum = new double[3];
        double[] colorPositions = new double[3];
        double[] positionMean = new double[p * p];
        for (int i = 0; i < p * p; i++) {
            positionMean[i] = count[i] == 0 ? 0 : sum[i] / count[i];
            int c = color(i % p, i / p, cell);
            if (positionMean[i] > 0) {
                colorSum[c] += positionMean[i];
                colorPositions[c]++;
            }
        }
        float[] colorMean = new float[3];
        for (int c = 0; c < 3; c++) {
            colorMean[c] = colorPositions[c] == 0 ? 1f : (float) (colorSum[c] / colorPositions[c]);
        }
        float[] gains = new float[p * p];
        for (int i = 0; i < p * p; i++) {
            int c = color(i % p, i / p, cell);
            gains[i] = positionMean[i] > 0 ? (float) (colorMean[c] / positionMean[i]) : 1f;
        }
        return new Stats(cell, gains, colorMean);
    }

    /** Unit gains with the given colour means; for frames without a cell sub-pattern. */
    public static Stats uniform(int cell, float r, float g, float b) {
        float[] gains = new float[4 * cell * cell];
        java.util.Arrays.fill(gains, 1f);
        return new Stats(cell, gains, new float[]{r, g, b});
    }

    /**
     * 16-cell -> Quad-Bayer at half size: each output pixel is the flat-fielded mean of one 2x2
     * sub-block of a colour block, so colour (x, y, cell/2) of the output matches the input.
     */
    public static void binCells(ShortBuffer in, int width, int height, int stride, Stats stats,
                                int black, int white, ShortBuffer out) {
        int ow = width / 2, oh = height / 2;
        if (out.capacity() < ow * oh) throw new IllegalArgumentException("output too small");
        IntStream.range(0, oh).parallel().forEach(y -> {
            int r0 = 2 * y * stride, r1 = r0 + stride;
            for (int x = 0; x < ow; x++) {
                int ix = 2 * x;
                float s = ((in.get(r0 + ix) & 0xFFFF) - black) * stats.gain(ix, 2 * y)
                        + ((in.get(r0 + ix + 1) & 0xFFFF) - black) * stats.gain(ix + 1, 2 * y)
                        + ((in.get(r1 + ix) & 0xFFFF) - black) * stats.gain(ix, 2 * y + 1)
                        + ((in.get(r1 + ix + 1) & 0xFFFF) - black) * stats.gain(ix + 1, 2 * y + 1);
                out.put(y * ow + x, clamp(black + s * 0.25f, white));
            }
        });
    }

    /** Stats of a binned Quad-Bayer frame: the gains are already applied, the colour means remain. */
    public static Stats binned(Stats stats) {
        return uniform(stats.cell / 2, stats.colorMean[R], stats.colorMean[G], stats.colorMean[B]);
    }

    private static short clamp(float v, int white) {
        int i = Math.round(v);
        return (short) Math.max(0, Math.min(white, i));
    }

    /** Number of n in [0, end) with ((n / cell) & 1) == bit. */
    private static int countBit(int end, int cell, int bit) {
        int p = 2 * cell;
        int zero = (end / p) * cell + Math.min(end % p, cell);
        return bit == 0 ? zero : end - zero;
    }

    private static int countBit(int a, int b, int cell, int bit) {
        return countBit(b, cell, bit) - countBit(a, cell, bit);
    }

    /** Sites of colour c in [x0,x1) x [y0,y1). */
    static long colorCount(int x0, int x1, int y0, int y1, int cell, int c) {
        if (c == R) return (long) countBit(x0, x1, cell, 0) * countBit(y0, y1, cell, 0);
        if (c == B) return (long) countBit(x0, x1, cell, 1) * countBit(y0, y1, cell, 1);
        return (long) countBit(x0, x1, cell, 1) * countBit(y0, y1, cell, 0)
                + (long) countBit(x0, x1, cell, 0) * countBit(y0, y1, cell, 1);
    }

    /** Multi-cell -> standard RGGB Bayer of the same size, tiled and parallel. */
    public static void remosaic(ShortBuffer in, int width, int height, int stride, Stats stats,
                                int black, int white, ShortBuffer out) {
        if (out.capacity() < (long) width * height) throw new IllegalArgumentException("output too small");
        int tilesX = (width + TILE - 1) / TILE, tilesY = (height + TILE - 1) / TILE;
        IntStream.range(0, tilesX * tilesY).parallel().forEach(t ->
                remosaicTile(in, width, height, stride, stats, black, white, out,
                        (t % tilesX) * TILE, (t / tilesX) * TILE));
    }

    private static void remosaicTile(ShortBuffer in, int width, int height, int stride, Stats st,
                                     int black, int white, ShortBuffer out, int tx, int ty) {
        final int cell = st.cell, p = 2 * cell, margin = p + 3;
        int tx1 = Math.min(width, tx + TILE), ty1 = Math.min(height, ty + TILE);
        int ex0 = Math.max(0, tx - margin), ey0 = Math.max(0, ty - margin);
        int ex1 = Math.min(width, tx1 + margin), ey1 = Math.min(height, ty1 + margin);
        int ew = ex1 - ex0, eh = ey1 - ey0, iw = ew + 1;
        float[] lum = new float[ew * eh];
        // Integral images of the white-balanced samples, per colour.
        double[][] iCol = {new double[iw * (eh + 1)], new double[iw * (eh + 1)], new double[iw * (eh + 1)]};
        float[] inv = {1f / Math.max(1e-3f, st.colorMean[R]), 1f / Math.max(1e-3f, st.colorMean[G]),
                1f / Math.max(1e-3f, st.colorMean[B])};
        for (int y = 0; y < eh; y++) {
            int gy = ey0 + y;
            double rowR = 0, rowG = 0, rowB = 0;
            int base = (y + 1) * iw, prev = y * iw;
            for (int x = 0; x < ew; x++) {
                int gx = ex0 + x;
                int c = color(gx, gy, cell);
                float n = ((in.get(gy * stride + gx) & 0xFFFF) - black) * st.gain(gx, gy) * inv[c];
                lum[y * ew + x] = n;
                if (c == R) rowR += n; else if (c == G) rowG += n; else rowB += n;
                iCol[R][base + x + 1] = iCol[R][prev + x + 1] + rowR;
                iCol[G][base + x + 1] = iCol[G][prev + x + 1] + rowG;
                iCol[B][base + x + 1] = iCol[B][prev + x + 1] + rowB;
            }
        }
        int half = p / 2;
        for (int y = ty; y < ty1; y++) {
            for (int x = tx; x < tx1; x++) {
                int c = color(x, y, cell), t = bayer(x, y);
                int li = (y - ey0) * ew + (x - ex0);
                float value;
                if (c == t) {
                    value = black + lum[li] * st.colorMean[c];
                } else {
                    float gh = Math.abs(lumAt(lum, ew, eh, x - 1 - ex0, y - ey0) - lumAt(lum, ew, eh, x + 1 - ex0, y - ey0))
                            + Math.abs(lumAt(lum, ew, eh, x - 2 - ex0, y - ey0) - lumAt(lum, ew, eh, x + 2 - ex0, y - ey0));
                    float gv = Math.abs(lumAt(lum, ew, eh, x - ex0, y - 1 - ey0) - lumAt(lum, ew, eh, x - ex0, y + 1 - ey0))
                            + Math.abs(lumAt(lum, ew, eh, x - ex0, y - 2 - ey0) - lumAt(lum, ew, eh, x - ex0, y + 2 - ey0));
                    float eps = 1e-3f;
                    float wh = 1f / (gh + eps), wv = 1f / (gv + eps);
                    double rh = 0.5 * (ratio(iCol[c], c, iCol[t], iw, ex0, ey0, ex1, ey1, x - cell - half, y - half, p, cell, t)
                            + ratio(iCol[c], c, iCol[t], iw, ex0, ey0, ex1, ey1, x + cell - half, y - half, p, cell, t));
                    double rv = 0.5 * (ratio(iCol[c], c, iCol[t], iw, ex0, ey0, ex1, ey1, x - half, y - cell - half, p, cell, t)
                            + ratio(iCol[c], c, iCol[t], iw, ex0, ey0, ex1, ey1, x - half, y + cell - half, p, cell, t));
                    double r = (wh * rh + wv * rv) / (wh + wv);
                    value = (float) (black + lum[li] * r * st.colorMean[t]);
                }
                out.put(y * width + x, clamp(value, white));
            }
        }
    }

    private static float lumAt(float[] lum, int ew, int eh, int x, int y) {
        x = Math.max(0, Math.min(ew - 1, x));
        y = Math.max(0, Math.min(eh - 1, y));
        return lum[y * ew + x];
    }

    /**
     * Colour t's normalised level relative to the site's own colour c in a p x p window at (wx, wy) clipped to
     * the tile's extended area; 1 when the window holds no usable signal.
     */
    private static double ratio(double[] own, int c, double[] col, int iw, int ex0, int ey0, int ex1, int ey1,
                                int wx, int wy, int p, int cell, int t) {
        int x0 = Math.max(ex0, wx), y0 = Math.max(ey0, wy);
        int x1 = Math.min(ex1, wx + p), y1 = Math.min(ey1, wy + p);
        if (x1 - x0 < cell || y1 - y0 < cell) return 1;
        long nt = colorCount(x0, x1, y0, y1, cell, t);
        long na = colorCount(x0, x1, y0, y1, cell, c);
        if (nt == 0 || na == 0) return 1;
        double sa = rect(own, iw, x0 - ex0, y0 - ey0, x1 - ex0, y1 - ey0);
        double st = rect(col, iw, x0 - ex0, y0 - ey0, x1 - ex0, y1 - ey0);
        if (sa <= 1e-6 * na) return 1;
        return Math.max(0, (st / nt) / (sa / na));
    }

    private static double rect(double[] in, int iw, int x0, int y0, int x1, int y1) {
        return in[y1 * iw + x1] - in[y0 * iw + x1] - in[y1 * iw + x0] + in[y0 * iw + x0];
    }
}
