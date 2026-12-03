package com.particlesdevs.photoncamera.processing.panorama;

/** Dynamic-programming seam through an overlap strip (top->bottom, 8-connected), minimal summed colour difference. */
public final class DpSeam {
    private DpSeam() {}

    /** @param cost cost[y][x] = |A-B| in the overlap; returns seam x per row. */
    public static int[] find(float[][] cost) {
        int h = cost.length, w = cost[0].length;
        float[][] acc = new float[h][w];
        int[][] from = new int[h][w];
        System.arraycopy(cost[0], 0, acc[0], 0, w);
        for (int y = 1; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int best = x;
                if (x > 0 && acc[y - 1][x - 1] < acc[y - 1][best]) best = x - 1;
                if (x < w - 1 && acc[y - 1][x + 1] < acc[y - 1][best]) best = x + 1;
                acc[y][x] = cost[y][x] + acc[y - 1][best];
                from[y][x] = best;
            }
        }
        int x = 0;
        for (int i = 1; i < w; i++) if (acc[h - 1][i] < acc[h - 1][x]) x = i;
        int[] seam = new int[h];
        for (int y = h - 1; y >= 0; y--) { seam[y] = x; x = from[y][x]; }
        return seam;
    }
}
