package com.particlesdevs.photoncamera.processing.panorama;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Pure-Java ORB-style stage: Harris corners with grid NMS + 256-bit BRIEF descriptors on a smoothed image,
 * Hamming matching with ratio test and cross-check. Not rotation invariant (panorama frames are roll-levelled by guidance).
 * Output feeds {@link HomographyRansac}.
 */
public final class FeatureMatcher {
    public static final int BORDER = 20, DESC_WORDS = 4;
    private static final int[][] PAT = pattern();

    public static final class Features {
        public final double[][] pts;
        public final long[][] desc;
        Features(double[][] p, long[][] d) { pts = p; desc = d; }
    }

    /** Matched point pairs: src[i] in image A, dst[i] in image B. */
    public static final class Matches {
        public final double[][] a, b;
        Matches(double[][] a, double[][] b) { this.a = a; this.b = b; }
    }

    private FeatureMatcher() {}

    private static int[][] pattern() {
        Random r = new Random(12345);
        int[][] p = new int[256][4];
        for (int[] q : p) for (int k = 0; k < 4; k++) { int v; do { v = (int) Math.round(r.nextGaussian() * 6); } while (Math.abs(v) > 14); q[k] = v; }
        return p;
    }

    public static Features detect(float[] gray, int w, int h, int maxFeatures) {
        float[] sm = box(box(gray, w, h), w, h);
        float[] ix = new float[w * h], iy = new float[w * h];
        for (int y = 1; y < h - 1; y++) for (int x = 1; x < w - 1; x++) {
            ix[y * w + x] = sm[y * w + x + 1] - sm[y * w + x - 1];
            iy[y * w + x] = sm[(y + 1) * w + x] - sm[(y - 1) * w + x];
        }
        float[] xx = new float[w * h], yy = new float[w * h], xy = new float[w * h];
        for (int i = 0; i < xx.length; i++) { xx[i] = ix[i] * ix[i]; yy[i] = iy[i] * iy[i]; xy[i] = ix[i] * iy[i]; }
        xx = box(box(xx, w, h), w, h); yy = box(box(yy, w, h), w, h); xy = box(box(xy, w, h), w, h);
        float[] resp = new float[w * h];
        for (int i = 0; i < resp.length; i++) { float t = xx[i] + yy[i]; resp[i] = xx[i] * yy[i] - xy[i] * xy[i] - 0.04f * t * t; }
        final int cell = 12;
        List<int[]> cand = new ArrayList<>();
        List<Float> score = new ArrayList<>();
        for (int y = BORDER; y < h - BORDER; y++) for (int x = BORDER; x < w - BORDER; x++) {
            float v = resp[y * w + x];
            if (v <= 0) continue;
            boolean max = true;
            for (int dy = -3; dy <= 3 && max; dy++) for (int dx = -3; dx <= 3; dx++) if (resp[(y + dy) * w + x + dx] > v) { max = false; break; }
            if (max) { cand.add(new int[]{x, y}); score.add(v); }
        }
        Integer[] order = new Integer[cand.size()];
        for (int i = 0; i < order.length; i++) order[i] = i;
        java.util.Arrays.sort(order, (p, q) -> Float.compare(score.get(q), score.get(p)));
        List<int[]> keep = new ArrayList<>();
        for (int o : order) {
            if (keep.size() >= maxFeatures) break;
            int[] c = cand.get(o); boolean ok = true;
            for (int[] k : keep) if (Math.abs(k[0] - c[0]) < cell && Math.abs(k[1] - c[1]) < cell) { ok = false; break; }
            if (ok) keep.add(c);
        }
        double[][] pts = new double[keep.size()][];
        long[][] desc = new long[keep.size()][DESC_WORDS];
        for (int i = 0; i < pts.length; i++) {
            int x = keep.get(i)[0], y = keep.get(i)[1];
            pts[i] = new double[]{x, y};
            for (int b = 0; b < 256; b++) {
                int[] p = PAT[b];
                if (sm[(y + p[1]) * w + x + p[0]] < sm[(y + p[3]) * w + x + p[2]]) desc[i][b >> 6] |= 1L << (b & 63);
            }
        }
        return new Features(pts, desc);
    }

    public static Matches match(Features a, Features b, double ratio, int maxDist) {
        int[] ab = nearest(a, b, ratio, maxDist), ba = nearest(b, a, ratio, maxDist);
        List<double[]> pa = new ArrayList<>(), pb = new ArrayList<>();
        for (int i = 0; i < ab.length; i++) if (ab[i] >= 0 && ba[ab[i]] == i) { pa.add(a.pts[i]); pb.add(b.pts[ab[i]]); }
        return new Matches(pa.toArray(new double[0][]), pb.toArray(new double[0][]));
    }

    private static int[] nearest(Features a, Features b, double ratio, int maxDist) {
        int[] res = new int[a.pts.length];
        for (int i = 0; i < res.length; i++) {
            int d1 = Integer.MAX_VALUE, d2 = Integer.MAX_VALUE, bi = -1;
            for (int j = 0; j < b.pts.length; j++) {
                int d = 0;
                for (int k = 0; k < DESC_WORDS; k++) d += Long.bitCount(a.desc[i][k] ^ b.desc[j][k]);
                if (d < d1) { d2 = d1; d1 = d; bi = j; } else if (d < d2) d2 = d;
            }
            res[i] = bi >= 0 && d1 <= maxDist && d1 < ratio * d2 ? bi : -1;
        }
        return res;
    }

    private static float[] box(float[] s, int w, int h) {
        float[] t = new float[w * h], o = new float[w * h];
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++)
            t[y * w + x] = (s[y * w + Math.max(0, x - 1)] + s[y * w + x] + s[y * w + Math.min(w - 1, x + 1)]) / 3f;
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++)
            o[y * w + x] = (t[Math.max(0, y - 1) * w + x] + t[y * w + x] + t[Math.min(h - 1, y + 1) * w + x]) / 3f;
        return o;
    }
}
