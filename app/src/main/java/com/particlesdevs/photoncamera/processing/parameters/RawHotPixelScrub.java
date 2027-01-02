package com.particlesdevs.photoncamera.processing.parameters;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * Fixed hot/warm sensor pixel removal on plain 16-bit Bayer RAW, before alignment
 * (alignment smears a fixed hot pixel into a streak). A pixel is hot when it
 * exceeds the maximum of its four same-colour neighbours (+-2) by a margin in most
 * sampled frames; it is then replaced by their median in every frame.
 */
public final class RawHotPixelScrub {
    static final int SAMPLE_FRAMES = 6;
    static final float MIN_FRACTION = 0.7f;
    static final float MAX_MAP_FRACTION = 0.005f;

    private RawHotPixelScrub() {}

    /** Sample accessor so plain 16-bit and LSB-first bit-packed frames share one algorithm. */
    interface Px {
        int get(int i);
        void put(int i, int v);
        /** Bulk read of len consecutive samples starting at sample index start. */
        default void getRow(int start, int[] out, int len) {
            for (int k = 0; k < len; k++) out[k] = get(start + k);
        }
    }

    static Px plain(ByteBuffer b) {
        ShortBuffer s = b.duplicate().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
        return new Px() {
            public int get(int i) { return s.get(i) & 0xFFFF; }
            public void put(int i, int v) { s.put(i, (short) v); }
        };
    }

    /** Matches Allocator.packBits: sample i occupies bits [i*bits, i*bits+bits) LSB-first. */
    static Px packed(ByteBuffer b, int bits) {
        ByteBuffer d = b.duplicate();
        final int mask = (1 << bits) - 1;
        return new Px() {
            public void getRow(int start, int[] out, int len) {
                long bit0 = (long) start * bits;
                int first = (int) (bit0 >> 3), sh0 = (int) (bit0 & 7);
                int nb = (int) ((sh0 + (long) len * bits + 7) >> 3);
                byte[] tmp = new byte[nb];
                ByteBuffer dd = d.duplicate();
                dd.position(first);
                dd.get(tmp, 0, Math.min(nb, dd.remaining()));
                long acc = (tmp[0] & 0xFF) >>> sh0;
                int nbits = 8 - sh0, pos = 1;
                for (int k = 0; k < len; k++) {
                    while (nbits < bits) {
                        acc |= (long) (pos < nb ? tmp[pos] & 0xFF : 0) << nbits;
                        pos++;
                        nbits += 8;
                    }
                    out[k] = (int) (acc & mask);
                    acc >>>= bits;
                    nbits -= bits;
                }
            }
            public int get(int i) {
                long bit = (long) i * bits;
                int byteI = (int) (bit >> 3), sh = (int) (bit & 7);
                int v = 0;
                for (int k = 0; k < 3 && byteI + k < d.limit(); k++) v |= (d.get(byteI + k) & 0xFF) << (8 * k);
                return (v >> sh) & mask;
            }
            public void put(int i, int val) {
                long bit = (long) i * bits;
                int byteI = (int) (bit >> 3), sh = (int) (bit & 7);
                int v = 0, n = 0;
                for (; n < 3 && byteI + n < d.limit(); n++) v |= (d.get(byteI + n) & 0xFF) << (8 * n);
                v = (v & ~(mask << sh)) | ((val & mask) << sh);
                for (int k = 0; k < n; k++) d.put(byteI + k, (byte) (v >> (8 * k)));
            }
        };
    }

    private static int at(Px s, int i) {
        return s.get(i);
    }

    /** Robust noise sigma from same-colour neighbour differences on a sparse grid. */
    static float noiseSigma(Px s, int w, int h) {
        int[] d = new int[4096];
        int n = 0;
        for (int y = 2; y < h - 2 && n < d.length; y += 13) {
            for (int x = 2; x < w - 2 && n < d.length; x += 17) {
                d[n++] = Math.abs(at(s, y * w + x) - at(s, y * w + x + 2));
            }
        }
        if (n == 0) return 0;
        java.util.Arrays.sort(d, 0, n);
        return d[n / 2] / 0.954f; // median|a-b| = 0.6745*sqrt2*sigma
    }

    /**
     * A lens spreads even a star over the neighbouring pixels; a sensor defect stays in one.
     * True when at least two of the four adjacent pixels also rise above their own colour's surroundings.
     */
    static boolean spreadsLikeLight(Px s, int w, int h, int i, float excess, float sigma) {
        final float need = Math.max(2f * sigma, 0.15f * excess);
        int lit = 0;
        for (int j : new int[]{i - 1, i + 1, i - w, i + w}) {
            int x = j % w, y = j / w;
            int[] around = new int[4];
            int n = 0;
            if (x >= 2) around[n++] = s.get(j - 2);
            if (x + 2 < w) around[n++] = s.get(j + 2);
            if (y >= 2) around[n++] = s.get(j - 2 * w);
            if (y + 2 < h) around[n++] = s.get(j + 2 * w);
            java.util.Arrays.sort(around, 0, n);
            if (s.get(j) - around[(n - 1) / 2] > need) lit++;
        }
        return lit >= 2;
    }

    /** Candidate hot pixels of one frame as (excess &lt;&lt; 32 | index). */
    static long[] candidates(Px s, int w, int h, int black, int white) {
        long[] out = new long[1024];
        int n = 0;
        final float scale = Math.max(1f, white / 1023f);
        final float sigma = noiseSigma(s, w, h);
        int[] up = new int[w], mid = new int[w], dn = new int[w];
        for (int y = 2; y < h - 2; y++) {
            s.getRow(y * w, mid, w);
            s.getRow((y - 2) * w, up, w);
            s.getRow((y + 2) * w, dn, w);
            for (int x = 2; x < w - 2; x++) {
                int i = y * w + x, v = mid[x];
                int max = Math.max(Math.max(mid[x - 2], mid[x + 2]), Math.max(up[x], dn[x]));
                if (v <= max) continue;
                float margin = Math.min((48f + 0.25f * Math.max(0, max - black)) * scale,
                        3.5f * sigma + 0.05f * Math.max(0, max - black) + 4f * scale);
                if (v - max <= margin) continue;
                if (spreadsLikeLight(s, w, h, i, v - max, sigma)) continue;
                if (n == out.length) out = java.util.Arrays.copyOf(out, n * 2);
                out[n++] = ((long) (v - max) << 32) | i;
            }
        }
        return java.util.Arrays.copyOf(out, n);
    }

    /** Builds the hot map from up to SAMPLE_FRAMES frames; empty when implausibly large. */
    public static int[] buildMap(List<ByteBuffer> frames, int w, int h, int black, int white) {
        return buildMap(frames, 0, w, h, black, white);
    }

    /** bits==0: plain 16-bit frames; otherwise bit-packed frames of that width. */
    public static int[] buildMap(List<ByteBuffer> frames, int bits, int w, int h, int black, int white) {
        int use = Math.min(SAMPLE_FRAMES, frames.size());
        if (use < 3) return new int[0];
        long[][] per = new long[use][];
        java.util.stream.IntStream.range(0, use).parallel().forEach(f -> {
            ByteBuffer fb = frames.get(f * frames.size() / use);
            per[f] = candidates(bits == 0 ? plain(fb) : packed(fb, bits), w, h, black, white);
        });
        java.util.HashMap<Integer, long[]> votes = new java.util.HashMap<>();
        long total = 0;
        for (long[] c : per) for (long e : c) {
            total++;
            long[] v = votes.computeIfAbsent((int) e, k -> new long[2]);
            v[0]++;
            v[1] += e >>> 32;
        }
        int need = (int) Math.ceil(use * MIN_FRACTION);
        ArrayList<long[]> hot = new ArrayList<>();
        for (java.util.Map.Entry<Integer, long[]> e : votes.entrySet()) {
            if (e.getValue()[0] >= need) hot.add(new long[]{e.getKey(), e.getValue()[0], e.getValue()[1]});
        }
        int cap = (int) (w * (long) h * MAX_MAP_FRACTION);
        boolean tripped = hot.size() > cap;
        if (tripped) {
            hot.sort((x, y) -> x[1] != y[1] ? Long.compare(y[1], x[1]) : Long.compare(y[2], x[2]));
            hot = new ArrayList<>(hot.subList(0, cap));
        }
        lastCandidates = (int) total;
        lastVoted = votes.size();
        lastGuardTripped = tripped;
        int[] map = new int[hot.size()];
        for (int i = 0; i < map.length; i++) map[i] = (int) hot.get(i)[0];
        java.util.Arrays.sort(map);
        return map;
    }

    /** Diagnostics of the last buildMap call (total per-frame candidates, distinct, guard). */
    public static volatile int lastCandidates, lastVoted;
    public static volatile boolean lastGuardTripped;

    /** Replaces mapped pixels in place by the median of the four same-colour neighbours. */
    public static void apply(ByteBuffer frame, int w, int h, int[] map) {
        apply(frame, 0, w, h, map);
    }

    public static void apply(ByteBuffer frame, int bits, int w, int h, int[] map) {
        Px s = bits == 0 ? plain(frame) : packed(frame, bits);
        for (int i : map) {
            int x = i % w, y = i / w;
            if (x < 2 || y < 2 || x >= w - 2 || y >= h - 2) continue;
            int[] n = {at(s, i - 2), at(s, i + 2), at(s, i - 2 * w), at(s, i + 2 * w)};
            java.util.Arrays.sort(n);
            s.put(i, (n[1] + n[2]) >> 1);
        }
    }

    /** Convenience: map + scrub for every plain-16-bit frame; returns the map size. */
    public static int scrub(List<ByteBuffer> frames, int w, int h, int black, int white) {
        return scrub(frames, 0, w, h, black, white);
    }

    public static int scrub(List<ByteBuffer> frames, int bits, int w, int h, int black, int white) {
        int[] map = buildMap(frames, bits, w, h, black, white);
        for (ByteBuffer f : frames) apply(f, bits, w, h, map);
        return map.length;
    }

    public static volatile int lastSpikes;

    /**
     * Temporal spike rejection before the merge: a sample far above the per-pixel median (and MAD) of all
     * frames AND above its four same-colour neighbours in its own frame is a random-telegraph/read spike and is
     * replaced by the median. Unaligned point sources move between frames, so anything that spreads like light
     * is kept (see {@link #spreadsLikeLight}).
     * Returns the number of samples replaced.
     */
    public static int scrubTemporalSpikes(List<ByteBuffer> frames, int bits, int w, int h, float kappa) {
        final int n = frames.size();
        if (n < 5 || n > 64) return 0;
        final Px[] px = new Px[n];
        for (int f = 0; f < n; f++) px[f] = bits == 0 ? plain(frames.get(f)) : packed(frames.get(f), bits);
        float[] sg = new float[n];
        for (int f = 0; f < n; f++) sg[f] = noiseSigma(px[f], w, h);
        java.util.Arrays.sort(sg);
        final float sigma = sg[n / 2];
        final long[][] rows = new long[h][];
        java.util.stream.IntStream.range(2, h - 2).parallel().forEach(y -> {
            int[] v = new int[n], sorted = new int[n], dev = new int[n];
            int[][] row = new int[n][w];
            for (int f = 0; f < n; f++) px[f].getRow(y * w, row[f], w);
            long[] out = new long[16];
            int c = 0;
            final float lim = kappa * sigma;
            for (int x = 2; x < w - 2; x++) {
                int i = y * w + x;
                int mx = 0, mn = Integer.MAX_VALUE;
                for (int f = 0; f < n; f++) {
                    int t = row[f][x];
                    v[f] = t;
                    if (t > mx) mx = t;
                    if (t < mn) mn = t;
                }
                // median >= min, so mx-med <= mx-min: exact early reject before sorting
                if (mx - mn <= lim) continue;
                System.arraycopy(v, 0, sorted, 0, n);
                java.util.Arrays.sort(sorted);
                int med = (sorted[(n - 1) / 2] + sorted[n / 2]) >> 1;
                if (mx - med <= kappa * sigma) continue;
                for (int f = 0; f < n; f++) dev[f] = Math.abs(v[f] - med);
                java.util.Arrays.sort(dev);
                float thr = kappa * Math.max(1.4826f * dev[n / 2], sigma);
                for (int f = 0; f < n; f++) {
                    if (v[f] - med <= thr) continue;
                    int a = px[f].get(i - 2), b2 = px[f].get(i + 2), cc = px[f].get(i - 2 * w), d = px[f].get(i + 2 * w);
                    int near = Math.max(Math.max(a, b2), Math.max(cc, d));
                    if (v[f] <= near) continue;
                    // A star or lamp that moved between frames is absent from the median but still looks like light.
                    if (spreadsLikeLight(px[f], w, h, i, v[f] - near, sigma)) continue;
                    if (c == out.length) out = java.util.Arrays.copyOf(out, c * 2);
                    out[c++] = (long) i | ((long) f << 32) | ((long) med << 40);
                }
            }
            rows[y] = java.util.Arrays.copyOf(out, c);
        });
        int total = 0;
        for (long[] r : rows) {
            if (r == null) continue;
            for (long e : r) {
                px[(int) ((e >> 32) & 0xFF)].put((int) e, (int) (e >>> 40));
                total++;
            }
        }
        lastSpikes = total;
        return total;
    }
}
