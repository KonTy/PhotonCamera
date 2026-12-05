package com.particlesdevs.photoncamera.processing.ml;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;

/**
 * Overlapped, feather-blended tiling of a fixed-shape image-to-image model over an ARGB bitmap.
 * Tiles are {@code tile x tile}, step {@code tile - overlap}; each tile carries a linear ramp across
 * the overlap shared with its neighbours and the accumulated result is normalised by the summed
 * weights, so the model's per-tile global statistics never leave a visible seam. Results are
 * accumulated per tile row and written back as soon as no later row can touch them, so only
 * {@code tile x width} floats (x4 planes) are held, not the whole image. The final pixel is
 * {@code original + strength * (denoised - original)}.
 */
public final class AiDenoiseTiler {
    /** One inference: {@code in}/{@code out} are planar RGB (3 x tile x tile) floats in [0,1]. */
    public interface TileModel {
        boolean run(FloatBuffer in, FloatBuffer out, int tile);
    }

    public static final class Result {
        public boolean ok;
        public boolean overBudget;
        public int tiles;
        public int totalTiles;
        public long ms;
        public String error;
    }

    private AiDenoiseTiler() {
    }

    /** Tile origins along one axis: a single 0 if {@code n <= tile}, else a clamped final tile. */
    public static int[] axisStarts(int n, int tile, int overlap) {
        if (n <= tile) return new int[]{0};
        int stride = tile - overlap;
        int count = 1;
        while ((count - 1) * stride + tile < n) count++;
        int[] s = new int[count];
        for (int i = 0; i < count - 1; i++) s[i] = i * stride;
        s[count - 1] = n - tile;
        return s;
    }

    /** Per-tile 1-D weights: linear ramps across the real overlap with the previous/next tile. */
    public static float[] axisWeights(int[] starts, int index, int tile) {
        float[] w = new float[tile];
        int s = starts[index];
        int oL = index > 0 ? Math.max(0, starts[index - 1] + tile - s) : -1;
        int oR = index + 1 < starts.length ? Math.max(0, s + tile - starts[index + 1]) : -1;
        for (int k = 0; k < tile; k++) {
            float v = 1f;
            if (oL >= 0) v = Math.min(v, (k + 1f) / (oL + 1f));
            if (oR >= 0) v = Math.min(v, (tile - k) / (oR + 1f));
            w[k] = v;
        }
        return w;
    }

    private static int reflect(int i, int n) {
        if (n == 1) return 0;
        int p = 2 * (n - 1);
        i %= p;
        if (i < 0) i += p;
        return i < n ? i : p - i;
    }

    public static FloatBuffer newTileBuffer(int tile) {
        return ByteBuffer.allocateDirect(3 * tile * tile * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
    }

    /**
     * @param px       ARGB pixels, modified in place
     * @param budgetMs abort (leaving {@code px} untouched if still in the first tile row) when the
     *                 projected total time exceeds this; {@code <= 0} disables
     */
    public static Result apply(int[] px, int w, int h, int tile, int overlap, float strength,
                               TileModel model, long budgetMs) {
        Result r = new Result();
        long t0 = System.nanoTime();
        if (tile % 16 != 0 || overlap < 0 || overlap >= tile) {
            r.error = "bad tile geometry";
            return r;
        }
        if (strength <= 0f) {
            r.ok = true;
            return r;
        }
        float s = Math.min(1f, strength);
        int[] ys = axisStarts(h, tile, overlap);
        int[] xs = axisStarts(w, tile, overlap);
        r.totalTiles = ys.length * xs.length;
        float[][] wx = new float[xs.length][];
        for (int i = 0; i < xs.length; i++) wx[i] = axisWeights(xs, i, tile);

        FloatBuffer in = newTileBuffer(tile), out = newTileBuffer(tile);
        int plane = tile * tile;
        int bandRows = Math.min(tile, h);
        float[][] acc = new float[3][bandRows * w];
        float[] wacc = new float[bandRows * w];
        int bandStart = ys[0];

        for (int ty = 0; ty < ys.length; ty++) {
            int y0 = ys[ty];
            if (ty > 0) {
                finalizeRows(px, w, acc, wacc, bandStart, y0, s);
                int rem = bandStart + bandRows - y0;
                for (int c = 0; c < 3; c++) {
                    System.arraycopy(acc[c], (y0 - bandStart) * w, acc[c], 0, rem * w);
                    java.util.Arrays.fill(acc[c], rem * w, acc[c].length, 0f);
                }
                System.arraycopy(wacc, (y0 - bandStart) * w, wacc, 0, rem * w);
                java.util.Arrays.fill(wacc, rem * w, wacc.length, 0f);
                bandStart = y0;
            }
            float[] wy = axisWeights(ys, ty, tile);
            for (int tx = 0; tx < xs.length; tx++) {
                int x0 = xs[tx];
                for (int j = 0; j < tile; j++) {
                    int row = reflect(y0 + j, h) * w;
                    for (int i = 0; i < tile; i++) {
                        int p = px[row + reflect(x0 + i, w)];
                        int o = j * tile + i;
                        in.put(o, ((p >> 16) & 255) * (1f / 255f));
                        in.put(plane + o, ((p >> 8) & 255) * (1f / 255f));
                        in.put(2 * plane + o, (p & 255) * (1f / 255f));
                    }
                }
                boolean ok;
                try {
                    ok = model.run(in, out, tile);
                } catch (Throwable t) {
                    r.error = "model threw " + t;
                    r.ms = (System.nanoTime() - t0) / 1_000_000;
                    return r;
                }
                if (!ok) {
                    r.error = "model run failed";
                    r.ms = (System.nanoTime() - t0) / 1_000_000;
                    return r;
                }
                for (int j = 0; j < tile && y0 + j < h; j++) {
                    int rowBase = (y0 + j - bandStart) * w;
                    float wyj = wy[j];
                    for (int i = 0; i < tile && x0 + i < w; i++) {
                        float wt = wyj * wx[tx][i];
                        int o = j * tile + i, d = rowBase + x0 + i;
                        acc[0][d] += clamp01(out.get(o)) * wt;
                        acc[1][d] += clamp01(out.get(plane + o)) * wt;
                        acc[2][d] += clamp01(out.get(2 * plane + o)) * wt;
                        wacc[d] += wt;
                    }
                }
                r.tiles++;
                long elapsed = (System.nanoTime() - t0) / 1_000_000;
                if (budgetMs > 0 && r.tiles >= 2 && elapsed * r.totalTiles / r.tiles > budgetMs) {
                    r.overBudget = true;
                    r.error = "projected " + (elapsed * r.totalTiles / r.tiles) + " ms over budget " + budgetMs;
                    r.ms = elapsed;
                    return r;
                }
            }
        }
        finalizeRows(px, w, acc, wacc, bandStart, Math.min(h, bandStart + bandRows), s);
        r.ok = true;
        r.ms = (System.nanoTime() - t0) / 1_000_000;
        return r;
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : Math.min(v, 1f);
    }

    private static void finalizeRows(int[] px, int w, float[][] acc, float[] wacc, int bandStart, int endRow,
                                     float strength) {
        for (int y = bandStart; y < endRow; y++) {
            int base = (y - bandStart) * w;
            for (int x = 0; x < w; x++) {
                float wt = wacc[base + x];
                if (wt <= 0f) continue;
                int p = px[y * w + x];
                int rgb = 0xFF000000;
                for (int c = 0; c < 3; c++) {
                    int shift = 16 - 8 * c;
                    float orig = (p >> shift) & 255;
                    float v = orig + strength * (acc[c][base + x] / wt * 255f - orig);
                    int q = (int) (v + 0.5f);
                    rgb |= (q < 0 ? 0 : Math.min(q, 255)) << shift;
                }
                px[y * w + x] = rgb;
            }
        }
    }
}
