package com.particlesdevs.photoncamera.processing.modes;

import java.util.ArrayList;
import java.util.List;

/**
 * Picks source frames for a hyperlapse at a target speed-up: nominal stride = speed, but within +-window it chooses the
 * frame whose orientation is closest to the ideal smooth path (linear interpolation of yaw/pitch/roll between anchors),
 * which drops frames taken during hand jitter. Orientations are per-frame yaw/pitch/roll in radians.
 */
public final class HyperlapseSelector {
    private HyperlapseSelector() {}

    public static List<Integer> select(double[][] ypr, int speed, int window) {
        List<Integer> out = new ArrayList<>();
        int n = ypr.length;
        if (n == 0) return out;
        out.add(0);
        int prev = 0;
        while (prev + speed < n) {
            int target = prev + speed, best = target; double bestCost = Double.MAX_VALUE;
            int nextTarget = Math.min(n - 1, target + speed);
            for (int c = Math.max(prev + 1, target - window); c <= Math.min(n - 1, target + window); c++) {
                double cost = 0;
                for (int k = 0; k < 3; k++) {
                    double ideal = ypr[prev][k] + (ypr[nextTarget][k] - ypr[prev][k]) * (double) (c - prev) / Math.max(1, nextTarget - prev);
                    double d = ypr[c][k] - ideal; cost += d * d;
                }
                // prefer frames close to the nominal stride on ties
                cost += 1e-9 * Math.abs(c - target);
                if (cost < bestCost) { bestCost = cost; best = c; }
            }
            out.add(best); prev = best;
        }
        return out;
    }

    /** RMS of frame-to-frame orientation change over the selected sequence (lower = smoother). */
    public static double jitter(double[][] ypr, List<Integer> sel) {
        double s = 0; int n = 0;
        for (int i = 2; i < sel.size(); i++) for (int k = 0; k < 3; k++) {
            double d2 = ypr[sel.get(i)][k] - 2 * ypr[sel.get(i - 1)][k] + ypr[sel.get(i - 2)][k];
            s += d2 * d2; n++;
        }
        return n == 0 ? 0 : Math.sqrt(s / n);
    }
}
