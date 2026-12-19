package com.particlesdevs.photoncamera.processing.modes;

/**
 * Drift-free interval schedule: shot k is due at start + k*interval on a monotonic clock, so slow captures never accumulate delay.
 * Call {@link #poll(long)} from a timer/handler; it returns true when a shot should be requested now.
 * A shot still in flight skips the slot (counted in {@link #skipped()}) instead of queueing.
 */
public final class TimelapseScheduler {
    private final long intervalNs; private final int maxShots; private long startNs; private int issued, skipped;
    private boolean started, cancelled, inFlight;

    public TimelapseScheduler(long intervalMs, int maxShots) {
        if (intervalMs <= 0 || maxShots <= 0) throw new IllegalArgumentException();
        intervalNs = intervalMs * 1_000_000L; this.maxShots = maxShots;
    }

    public void start(long nowNs) { startNs = nowNs; started = true; }
    public void cancel() { cancelled = true; }
    public void shotDone() { inFlight = false; }
    public int issued() { return issued; }
    public int skipped() { return skipped; }
    public boolean finished() { return cancelled || issued + skipped >= maxShots; }
    public double progress() { return Math.min(1.0, (issued + skipped) / (double) maxShots); }

    public boolean poll(long nowNs) {
        if (!started || finished()) return false;
        long slot = (nowNs - startNs) / intervalNs;
        long due = issued + skipped;
        if (slot < due) return false;
        if (inFlight) { skipped++; return false; }
        inFlight = true; issued++;
        return true;
    }

    /** Output video length for a given playback fps. */
    public static double videoSeconds(int frames, int fps) { return frames / (double) fps; }
}
