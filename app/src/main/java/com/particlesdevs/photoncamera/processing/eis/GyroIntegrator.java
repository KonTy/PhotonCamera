package com.particlesdevs.photoncamera.processing.eis;

import java.util.ArrayList;

/**
 * Integrates camera-frame angular rates into a timestamped orientation track and
 * answers orientation queries at arbitrary sensor timestamps.
 */
public final class GyroIntegrator {
    /** Gaps longer than this are not integrated across (the orientation is held). */
    private static final long MAX_GAP_NS = 200_000_000L;

    private final ArrayList<Long> times = new ArrayList<>();
    private final ArrayList<Quat> orientations = new ArrayList<>();
    private long lastT;
    private double lastWx, lastWy, lastWz;
    private Quat current = Quat.IDENTITY;

    /** Adds a camera-frame angular rate (rad/s) sampled at {@code tNs}. Timestamps must increase. */
    public void add(long tNs, double wx, double wy, double wz) {
        if (times.isEmpty()) {
            current = Quat.IDENTITY;
        } else {
            long dt = tNs - lastT;
            if (dt <= 0) return;
            if (dt <= MAX_GAP_NS) {
                double s = dt * 1e-9;
                current = current.mul(Quat.exp(
                        0.5 * (wx + lastWx) * s, 0.5 * (wy + lastWy) * s, 0.5 * (wz + lastWz) * s)).normalized();
            }
        }
        times.add(tNs);
        orientations.add(current);
        lastT = tNs;
        lastWx = wx;
        lastWy = wy;
        lastWz = wz;
    }

    public boolean isEmpty() {
        return times.isEmpty();
    }

    public long firstTimeNs() {
        return times.get(0);
    }

    public long lastTimeNs() {
        return lastT;
    }

    public Quat latest() {
        return current;
    }

    /** Orientation at {@code tNs}, or null when it lies outside the integrated span. */
    public Quat orientationAt(long tNs) {
        int n = times.size();
        if (n == 0 || tNs < times.get(0) || tNs > lastT) return null;
        int lo = 0, hi = n - 1;
        while (hi - lo > 1) {
            int mid = (lo + hi) >>> 1;
            if (times.get(mid) <= tNs) lo = mid;
            else hi = mid;
        }
        if (n == 1) return orientations.get(0);
        long t0 = times.get(lo), t1 = times.get(hi);
        if (t1 == t0) return orientations.get(lo);
        return Quat.slerp(orientations.get(lo), orientations.get(hi), (double) (tNs - t0) / (t1 - t0));
    }

    /** Drops samples that can no longer be queried (keeps one sample before {@code tNs}). */
    public void pruneBefore(long tNs) {
        int cut = 0;
        while (cut + 1 < times.size() && times.get(cut + 1) <= tNs) cut++;
        if (cut > 0) {
            times.subList(0, cut).clear();
            orientations.subList(0, cut).clear();
        }
    }
}
