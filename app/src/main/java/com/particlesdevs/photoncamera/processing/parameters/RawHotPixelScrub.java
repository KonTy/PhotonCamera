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

    /** Candidate hot pixels of one frame as (excess &lt;&lt; 32 | index). */
    static long[] candidates(Px s, int w, int h, int black, int white) {
        long[] out = new long[1024];
        int n = 0;
        final float scale = Math.max(1f, white / 1023f);
        final float sigma = noiseSigma(s, w, h);
        for (int y = 2; y < h - 2; y++) {
            for (int x = 2; x < w - 2; x++) {
                int i = y * w + x, v = at(s, i);
                int a = at(s, i - 2), b = at(s, i + 2), c = at(s, i - 2 * w), d = at(s, i + 2 * w);
                int max = Math.max(Math.max(a, b), Math.max(c, d));
                if (v <= max) continue;
                float margin = Math.min((48f + 0.25f * Math.max(0, max - black)) * scale,
                        3.5f * sigma + 0.05f * Math.max(0, max - black) + 4f * scale);
                if (v - max <= margin) continue;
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
}
