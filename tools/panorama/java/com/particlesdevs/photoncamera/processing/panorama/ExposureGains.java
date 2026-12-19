package com.particlesdevs.photoncamera.processing.panorama;

/** Per-image gain estimation from overlap means (pairwise log-ratio least squares, image 0 anchored). */
public final class ExposureGains {
    private ExposureGains() {}

    /**
     * @param meanA meanA[i][j] = mean luminance of image i inside its overlap with j (0 if none)
     * @param valid valid[i][j] true when i and j overlap
     * @return linear gain per image, geometric mean normalised to 1
     */
    public static double[] solve(double[][] meanA, boolean[][] valid) {
        int n = meanA.length;
        double[] logG = new double[n];
        for (int it = 0; it < 200; it++) {
            for (int i = 0; i < n; i++) {
                double sum = 0; int cnt = 0;
                for (int j = 0; j < n; j++) {
                    if (i == j || !valid[i][j] || meanA[i][j] <= 0 || meanA[j][i] <= 0) continue;
                    // want g_i*A_ij == g_j*A_ji
                    sum += logG[j] + Math.log(meanA[j][i]) - Math.log(meanA[i][j]);
                    cnt++;
                }
                if (cnt > 0) logG[i] = sum / cnt;
            }
            double m = 0; for (double v : logG) m += v; m /= n;
            for (int i = 0; i < n; i++) logG[i] -= m;
        }
        double[] g = new double[n];
        for (int i = 0; i < n; i++) g[i] = Math.exp(logG[i]);
        return g;
    }
}
