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
        /** Tiles whose model output failed the sanity check and were replaced by a conservative result. */
        public int tileFallbacks;
        public long ms;
        public String error;
        /** Set when the first {@link #BAIL_TILES} tiles all failed the sanity check and the run was abandoned. */
        public boolean bailed;
        /** Reason of the first rejected tile (see {@link #rejectReason}), null if none. */
        public String firstReject;
    }

    /** Tiles inspected before a run where every one is rejected is abandoned. */
    public static final int BAIL_TILES = 4;

    /** True when the first {@code k} tiles were all rejected, i.e. the model is unusable on this input. */
    public static boolean shouldBail(int tilesDone, int tileFallbacks, int total) {
        return tilesDone == BAIL_TILES && total > BAIL_TILES && tileFallbacks >= BAIL_TILES;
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
        return apply(px, w, h, tile, overlap, strength, model, budgetMs, null, 0);
    }

    /** Called after each finished tile (on the processing thread). */
    public interface TileObserver {
        void onTile(int done, int total);
    }

    /** Parses the text of a yield override file/pref; null, blank or garbage means 0 (off). */
    public static long parseYieldMs(String text) {
        if (text == null) return 0;
        try {
            return clampYieldMs(Long.parseLong(text.trim()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Clamps a requested inter-tile pause so the GPU is released to UI composition but the run stays bounded. */
    public static long clampYieldMs(long requested) {
        return Math.max(0, Math.min(50, requested));
    }

    /**
     * @param observer optional per-tile progress callback
     * @param yieldMs  pause after each tile so the preview/UI can use the GPU; 0 disables
     */
    public static Result apply(int[] px, int w, int h, int tile, int overlap, float strength,
                               TileModel model, long budgetMs, TileObserver observer, long yieldMs) {
        yieldMs = clampYieldMs(yieldMs);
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
                String reject = rejectReason(in, out, tile);
                if (reject != null) {
                    r.tileFallbacks++;
                    if (r.firstReject == null) r.firstReject = reject;
                    boxBlur3(in, tile);
                    boolean ok2;
                    try {
                        ok2 = model.run(in, out, tile) && sane(in, out, tile);
                    } catch (Throwable t) {
                        ok2 = false;
                    }
                    if (!ok2) out.put(0, in, 0, 3 * plane);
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
                if (shouldBail(r.tiles, r.tileFallbacks, r.totalTiles)) {
                    r.bailed = true;
                    r.error = "aiBail=" + r.tileFallbacks + "/" + r.totalTiles + " reject=" + r.firstReject;
                    r.ms = (System.nanoTime() - t0) / 1_000_000;
                    return r;
                }
                if (observer != null) observer.onTile(r.tiles, r.totalTiles);
                long elapsed = (System.nanoTime() - t0) / 1_000_000;
                if (budgetMs > 0 && r.tiles >= 2 && elapsed * r.totalTiles / r.tiles > budgetMs) {
                    r.overBudget = true;
                    r.error = "projected " + (elapsed * r.totalTiles / r.tiles) + " ms over budget " + budgetMs;
                    r.ms = elapsed;
                    return r;
                }
                if (yieldMs > 0) {
                    try {
                        Thread.sleep(yieldMs);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
            }
        }
        finalizeRows(px, w, acc, wacc, bandStart, Math.min(h, bandStart + bandRows), s);
        r.ok = true;
        r.ms = (System.nanoTime() - t0) / 1_000_000;
        return r;
    }

    /**
     * Rejects a tile whose output cannot be a denoised version of its input. The model is trained on
     * mild sensor noise and extrapolates wildly (huge values, solid colour, checkerboards) on very
     * high-amplitude or quantised noise, so check for non-finite values, range, a mean/chroma shift,
     * a large residual and added high-frequency energy.
     */
    public static boolean sane(FloatBuffer in, FloatBuffer out, int tile) {
        return rejectReason(in, out, tile) == null;
    }

    /** @return null if the tile is sane, else a short name of the first failed check */
    public static String rejectReason(FloatBuffer in, FloatBuffer out, int tile) {
        int plane = tile * tile;
        int outside = 0;
        double absDiff = 0;
        double roughIn = 0, roughOut = 0;
        for (int c = 0; c < 3; c++) {
            int b = c * plane;
            double mi = 0, mo = 0;
            for (int i = 0; i < plane; i++) {
                float v = out.get(b + i);
                if (!(v > -1e4f && v < 1e4f)) return "nonfinite";
                if (v < -0.1f || v > 1.1f) outside++;
                float u = in.get(b + i);
                mi += u;
                mo += v;
                absDiff += Math.abs(v - u);
            }
            if (Math.abs(mo - mi) / plane > 0.05) {
                return String.format(java.util.Locale.US, "meanShift c%d in=%.3f out=%.3f", c, mi / plane, mo / plane);
            }
        }
        if (outside > 0.005 * 3 * plane) return "range";
        if (absDiff / (3.0 * plane) > 0.15) return "residual";
        int b = plane;
        for (int y = 0; y + 1 < tile; y++) {
            for (int x = 0; x + 1 < tile; x++) {
                int i = b + y * tile + x;
                roughIn += Math.abs(in.get(i + 1) - in.get(i)) + Math.abs(in.get(i + tile) - in.get(i));
                roughOut += Math.abs(out.get(i + 1) - out.get(i)) + Math.abs(out.get(i + tile) - out.get(i));
            }
        }
        double n = 2.0 * plane;
        if (roughOut / n > roughIn / n + 0.02) return "roughness";
        return hasRoughBlock(in, out, tile) ? "roughBlock" : null;
    }

    /** A localised checkerboard in one block must not hide behind a smooth rest of the tile. */
    private static boolean hasRoughBlock(FloatBuffer in, FloatBuffer out, int tile) {
        final int bs = 32;
        int plane = tile * tile;
        for (int by = 0; by + bs <= tile; by += bs) {
            for (int bx = 0; bx + bs <= tile; bx += bs) {
                double ri = 0, ro = 0;
                for (int c = 0; c < 3; c++) {
                    for (int y = by; y < by + bs - 1; y++) {
                        for (int x = bx; x < bx + bs - 1; x++) {
                            int i = c * plane + y * tile + x;
                            ri += Math.abs(in.get(i + 1) - in.get(i)) + Math.abs(in.get(i + tile) - in.get(i));
                            ro += Math.abs(out.get(i + 1) - out.get(i)) + Math.abs(out.get(i + tile) - out.get(i));
                        }
                    }
                }
                double n = 6.0 * (bs - 1) * (bs - 1);
                if (ro / n > ri / n + 0.04) return true;
            }
        }
        return false;
    }

    /** In-place 3x3 box blur of each planar channel (edges clamped). */
    static void boxBlur3(FloatBuffer buf, int tile) {
        int plane = tile * tile;
        float[] src = new float[plane];
        for (int c = 0; c < 3; c++) {
            int b = c * plane;
            for (int i = 0; i < plane; i++) src[i] = buf.get(b + i);
            for (int y = 0; y < tile; y++) {
                for (int x = 0; x < tile; x++) {
                    float sum = 0;
                    for (int dy = -1; dy <= 1; dy++) {
                        int yy = Math.max(0, Math.min(tile - 1, y + dy));
                        for (int dx = -1; dx <= 1; dx++) {
                            sum += src[yy * tile + Math.max(0, Math.min(tile - 1, x + dx))];
                        }
                    }
                    buf.put(b + y * tile + x, sum / 9f);
                }
            }
        }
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
