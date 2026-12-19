package com.particlesdevs.photoncamera.processing.panorama;

import java.util.Random;

/** Feature-free homography estimation over supplied correspondences: normalised DLT (h33=1) + RANSAC. Row-major 3x3. */
public final class HomographyRansac {
    private HomographyRansac() {}

    public static final class Result {
        public final double[] h;
        public final boolean[] inliers;
        public final int inlierCount;
        Result(double[] h, boolean[] in, int c) { this.h = h; inliers = in; inlierCount = c; }
    }

    /** Least-squares fit over the points at idx (>=4). Returns null if degenerate. */
    public static double[] fit(double[][] src, double[][] dst, int[] idx) {
        if (idx.length < 4) return null;
        double[] ts = norm(src, idx), td = norm(dst, idx); // {s, cx, cy}
        double[][] A = new double[8][8];
        double[] bv = new double[8];
        for (int i : idx) {
            double x = (src[i][0] - ts[1]) * ts[0], y = (src[i][1] - ts[2]) * ts[0];
            double u = (dst[i][0] - td[1]) * td[0], v = (dst[i][1] - td[2]) * td[0];
            double[] r1 = {x, y, 1, 0, 0, 0, -u * x, -u * y};
            double[] r2 = {0, 0, 0, x, y, 1, -v * x, -v * y};
            acc(A, bv, r1, u); acc(A, bv, r2, v);
        }
        double[] p = solve(A, bv);
        if (p == null) return null;
        double[] hn = {p[0], p[1], p[2], p[3], p[4], p[5], p[6], p[7], 1};
        double[] Ts = {ts[0], 0, -ts[0] * ts[1], 0, ts[0], -ts[0] * ts[2], 0, 0, 1};
        double[] Tdi = {1 / td[0], 0, td[1], 0, 1 / td[0], td[2], 0, 0, 1};
        double[] h = mul(Tdi, mul(hn, Ts));
        if (Math.abs(h[8]) < 1e-12) return null;
        for (int i = 0; i < 9; i++) h[i] /= h[8];
        return h;
    }

    public static Result estimate(double[][] src, double[][] dst, double thresh, int iters, long seed) {
        int n = src.length;
        if (n < 4) return null;
        Random rnd = new Random(seed);
        double[] best = null; int bestC = -1;
        for (int it = 0; it < iters; it++) {
            int[] s = sample(rnd, n);
            double[] h = fit(src, dst, s);
            if (h == null) continue;
            int c = 0;
            for (int i = 0; i < n; i++) if (err(h, src[i], dst[i]) < thresh) c++;
            if (c > bestC) { bestC = c; best = h; }
        }
        if (best == null || bestC < 4) return null;
        for (int round = 0; round < 3; round++) {
            int[] in = inlierIdx(best, src, dst, thresh);
            double[] h = fit(src, dst, in);
            if (h == null) break;
            best = h;
        }
        boolean[] flags = new boolean[n]; int c = 0;
        for (int i = 0; i < n; i++) if (flags[i] = err(best, src[i], dst[i]) < thresh) c++;
        return new Result(best, flags, c);
    }

    public static double err(double[] h, double[] p, double[] q) {
        double w = h[6] * p[0] + h[7] * p[1] + h[8];
        if (Math.abs(w) < 1e-12) return Double.MAX_VALUE;
        double x = (h[0] * p[0] + h[1] * p[1] + h[2]) / w, y = (h[3] * p[0] + h[4] * p[1] + h[5]) / w;
        return Math.hypot(x - q[0], y - q[1]);
    }

    private static int[] inlierIdx(double[] h, double[][] s, double[][] d, double t) {
        int c = 0; int[] tmp = new int[s.length];
        for (int i = 0; i < s.length; i++) if (err(h, s[i], d[i]) < t) tmp[c++] = i;
        return java.util.Arrays.copyOf(tmp, c);
    }

    private static int[] sample(Random r, int n) {
        int[] s = new int[4];
        for (int i = 0; i < 4; i++) {
            boolean dup;
            do { s[i] = r.nextInt(n); dup = false; for (int j = 0; j < i; j++) dup |= s[j] == s[i]; } while (dup);
        }
        return s;
    }

    private static double[] norm(double[][] p, int[] idx) {
        double cx = 0, cy = 0;
        for (int i : idx) { cx += p[i][0]; cy += p[i][1]; }
        cx /= idx.length; cy /= idx.length;
        double d = 0;
        for (int i : idx) d += Math.hypot(p[i][0] - cx, p[i][1] - cy);
        d /= idx.length;
        return new double[]{d < 1e-12 ? 1 : Math.sqrt(2) / d, cx, cy};
    }

    private static void acc(double[][] A, double[] b, double[] r, double v) {
        for (int i = 0; i < 8; i++) { for (int j = 0; j < 8; j++) A[i][j] += r[i] * r[j]; b[i] += r[i] * v; }
    }

    private static double[] solve(double[][] A, double[] b) {
        int n = 8;
        double[][] m = new double[n][n + 1];
        for (int i = 0; i < n; i++) { System.arraycopy(A[i], 0, m[i], 0, n); m[i][n] = b[i]; }
        for (int c = 0; c < n; c++) {
            int p = c;
            for (int r = c + 1; r < n; r++) if (Math.abs(m[r][c]) > Math.abs(m[p][c])) p = r;
            if (Math.abs(m[p][c]) < 1e-10) return null;
            double[] t = m[c]; m[c] = m[p]; m[p] = t;
            for (int r = 0; r < n; r++) if (r != c) {
                double f = m[r][c] / m[c][c];
                for (int k = c; k <= n; k++) m[r][k] -= f * m[c][k];
            }
        }
        double[] x = new double[n];
        for (int i = 0; i < n; i++) x[i] = m[i][n] / m[i][i];
        return x;
    }

    private static double[] mul(double[] a, double[] b) {
        double[] o = new double[9];
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) for (int k = 0; k < 3; k++) o[i * 3 + j] += a[i * 3 + k] * b[k * 3 + j];
        return o;
    }
}
