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

    private static int at(ShortBuffer s, int i) {
        return s.get(i) & 0xFFFF;
    }

    /** Candidate hot pixel indices of one frame. */
    static int[] candidates(ShortBuffer s, int w, int h, int black, int white) {
        int[] out = new int[1024];
        int n = 0;
        final float scale = Math.max(1f, white / 1023f);
        for (int y = 2; y < h - 2; y++) {
            for (int x = 2; x < w - 2; x++) {
                int i = y * w + x, v = at(s, i);
                int a = at(s, i - 2), b = at(s, i + 2), c = at(s, i - 2 * w), d = at(s, i + 2 * w);
                int max = Math.max(Math.max(a, b), Math.max(c, d));
                if (v <= max) continue;
                float margin = (48f + 0.25f * Math.max(0, max - black)) * scale;
                if (v - max <= margin) continue;
                if (n == out.length) out = java.util.Arrays.copyOf(out, n * 2);
                out[n++] = i;
            }
        }
        return java.util.Arrays.copyOf(out, n);
    }

    /** Builds the hot map from up to SAMPLE_FRAMES frames; empty when implausibly large. */
    public static int[] buildMap(List<ByteBuffer> frames, int w, int h, int black, int white) {
        int use = Math.min(SAMPLE_FRAMES, frames.size());
        if (use < 3) return new int[0];
        int[][] per = new int[use][];
        java.util.stream.IntStream.range(0, use).parallel().forEach(f -> {
            ByteBuffer fb = frames.get(f * frames.size() / use);
            per[f] = candidates(fb.duplicate().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer(), w, h, black, white);
        });
        java.util.HashMap<Integer, Integer> votes = new java.util.HashMap<>();
        for (int[] c : per) for (int i : c) votes.merge(i, 1, Integer::sum);
        int need = (int) Math.ceil(use * MIN_FRACTION);
        ArrayList<Integer> hot = new ArrayList<>();
        for (java.util.Map.Entry<Integer, Integer> e : votes.entrySet()) {
            if (e.getValue() >= need) hot.add(e.getKey());
        }
        if (hot.size() > (long) (w * (long) h * MAX_MAP_FRACTION)) return new int[0];
        int[] map = new int[hot.size()];
        for (int i = 0; i < map.length; i++) map[i] = hot.get(i);
        java.util.Arrays.sort(map);
        return map;
    }

    /** Replaces mapped pixels in place by the median of the four same-colour neighbours. */
    public static void apply(ByteBuffer frame, int w, int h, int[] map) {
        ShortBuffer s = frame.duplicate().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
        for (int i : map) {
            int x = i % w, y = i / w;
            if (x < 2 || y < 2 || x >= w - 2 || y >= h - 2) continue;
            int[] n = {at(s, i - 2), at(s, i + 2), at(s, i - 2 * w), at(s, i + 2 * w)};
            java.util.Arrays.sort(n);
            s.put(i, (short) ((n[1] + n[2]) >> 1));
        }
    }

    /** Convenience: map + scrub for every plain-16-bit frame; returns the map size. */
    public static int scrub(List<ByteBuffer> frames, int w, int h, int black, int white) {
        int[] map = buildMap(frames, w, h, black, white);
        for (ByteBuffer f : frames) apply(f, w, h, map);
        return map.length;
    }
}
