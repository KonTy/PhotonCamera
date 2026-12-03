package com.particlesdevs.photoncamera.processing.panorama;

import java.util.List;

/**
 * Rotation-only bundle adjustment (rotating camera, shared focal) with Levenberg-Marquardt.
 * Frame 0 is the fixed reference. Camera convention: x right, y down, z forward; R maps camera rays to world.
 * Seed rotations from gyro (rotation vectors, world<-camera) and focal from the FOV; pairwise matches refine them.
 */
public final class BundleAdjust {
    private BundleAdjust() {}

    public static final class Obs {
        public final int i, j;
        public final double xi, yi, xj, yj;
        public Obs(int i, int j, double xi, double yi, double xj, double yj) { this.i = i; this.j = j; this.xi = xi; this.yi = yi; this.xj = xj; this.yj = yj; }
    }

    public static final class Result {
        public final double[][] rotVec;
        public final double focal, rms;
        public final int iterations;
        Result(double[][] r, double f, double rms, int it) { rotVec = r; focal = f; this.rms = rms; iterations = it; }
    }

    public static double[] rodrigues(double[] v) {
        double t = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        if (t < 1e-12) return new double[]{1, 0, 0, 0, 1, 0, 0, 0, 1};
        double x = v[0] / t, y = v[1] / t, z = v[2] / t, c = Math.cos(t), s = Math.sin(t), k = 1 - c;
        return new double[]{c + x * x * k, x * y * k - z * s, x * z * k + y * s,
                y * x * k + z * s, c + y * y * k, y * z * k - x * s,
                z * x * k - y * s, z * y * k + x * s, c + z * z * k};
    }

    public static double[] transpose(double[] m) { return new double[]{m[0], m[3], m[6], m[1], m[4], m[7], m[2], m[5], m[8]}; }

    public static double[] apply(double[] m, double[] v) {
        return new double[]{m[0] * v[0] + m[1] * v[1] + m[2] * v[2], m[3] * v[0] + m[4] * v[1] + m[5] * v[2], m[6] * v[0] + m[7] * v[1] + m[8] * v[2]};
    }

    /** Angle in radians of the rotation R1^T R2. */
    public static double angleBetween(double[] r1, double[] r2) {
        double[] a = transpose(r1), tr = new double[9];
        for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) for (int k = 0; k < 3; k++) tr[i * 3 + j] += a[i * 3 + k] * r2[k * 3 + j];
        return Math.acos(Math.max(-1, Math.min(1, (tr[0] + tr[4] + tr[8] - 1) / 2)));
    }

    private static void residuals(double[] p, int n, List<Obs> obs, double cx, double cy, double[] out) {
        double f = p[3 * (n - 1)];
        double[][] R = new double[n][];
        R[0] = rodrigues(new double[3]);
        for (int i = 1; i < n; i++) R[i] = rodrigues(new double[]{p[3 * (i - 1)], p[3 * (i - 1) + 1], p[3 * (i - 1) + 2]});
        for (int k = 0; k < obs.size(); k++) {
            Obs o = obs.get(k);
            double[] d = apply(R[o.i], new double[]{(o.xi - cx) / f, (o.yi - cy) / f, 1});
            double[] c = apply(transpose(R[o.j]), d);
            if (c[2] < 1e-6) { out[2 * k] = out[2 * k + 1] = 1e4; continue; }
            out[2 * k] = f * c[0] / c[2] + cx - o.xj;
            out[2 * k + 1] = f * c[1] / c[2] + cy - o.yj;
        }
    }

    public static Result optimize(double[][] rotInit, double fInit, List<Obs> obs, double cx, double cy, int maxIter) {
        int n = rotInit.length, np = 3 * (n - 1) + 1, m = 2 * obs.size();
        double[] p = new double[np];
        for (int i = 1; i < n; i++) System.arraycopy(rotInit[i], 0, p, 3 * (i - 1), 3);
        p[np - 1] = fInit;
        double[] r = new double[m], r2 = new double[m];
        residuals(p, n, obs, cx, cy, r);
        double cost = dot(r, r), lambda = 1e-3;
        int it = 0;
        for (; it < maxIter; it++) {
            double[][] J = new double[m][np];
            for (int c = 0; c < np; c++) {
                double e = c == np - 1 ? 1e-3 * p[c] : 1e-6, old = p[c];
                p[c] = old + e; residuals(p, n, obs, cx, cy, r2);
                double[] plus = r2.clone();
                p[c] = old - e; residuals(p, n, obs, cx, cy, r2);
                p[c] = old;
                for (int k = 0; k < m; k++) J[k][c] = (plus[k] - r2[k]) / (2 * e);
            }
            double[][] A = new double[np][np]; double[] g = new double[np];
            for (int k = 0; k < m; k++) for (int a = 0; a < np; a++) {
                g[a] += J[k][a] * r[k];
                for (int b = 0; b < np; b++) A[a][b] += J[k][a] * J[k][b];
            }
            boolean improved = false;
            for (int tries = 0; tries < 10; tries++) {
                double[][] B = new double[np][np];
                for (int a = 0; a < np; a++) { B[a] = A[a].clone(); B[a][a] += lambda * (A[a][a] + 1e-9); }
                double[] step = solve(B, g);
                if (step == null) { lambda *= 10; continue; }
                double[] q = p.clone();
                for (int a = 0; a < np; a++) q[a] -= step[a];
                residuals(q, n, obs, cx, cy, r2);
                double c2 = dot(r2, r2);
                if (c2 < cost) {
                    double rel = (cost - c2) / Math.max(cost, 1e-30);
                    p = q; r = r2.clone(); cost = c2; lambda = Math.max(lambda / 5, 1e-9); improved = true;
                    if (rel < 1e-10) it = maxIter;
                    break;
                }
                lambda *= 10;
            }
            if (!improved) break;
        }
        double[][] out = new double[n][3];
        for (int i = 1; i < n; i++) System.arraycopy(p, 3 * (i - 1), out[i], 0, 3);
        return new Result(out, p[np - 1], Math.sqrt(cost / Math.max(1, obs.size())), it);
    }

    private static double dot(double[] a, double[] b) { double s = 0; for (int i = 0; i < a.length; i++) s += a[i] * b[i]; return s; }

    private static double[] solve(double[][] A, double[] b) {
        int n = b.length;
        double[][] m = new double[n][n + 1];
        for (int i = 0; i < n; i++) { System.arraycopy(A[i], 0, m[i], 0, n); m[i][n] = b[i]; }
        for (int c = 0; c < n; c++) {
            int p = c;
            for (int r = c + 1; r < n; r++) if (Math.abs(m[r][c]) > Math.abs(m[p][c])) p = r;
            if (Math.abs(m[p][c]) < 1e-14) return null;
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
}
