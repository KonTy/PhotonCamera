package com.particlesdevs.photoncamera.processing.ml;

import java.util.function.LongSupplier;

/**
 * Holds at most one pre-loaded model. A release (cancel) invalidates any load still in flight, and a
 * model older than maxAgeMs is closed instead of handed out, so a skipped shot cannot pin GPU memory.
 */
final class WarmModelCache<T extends AutoCloseable> {
    private final long maxAgeMs;
    private final LongSupplier clock;
    private T model;
    private long storedAt;
    private long generation;

    WarmModelCache(long maxAgeMs, LongSupplier clock) {
        this.maxAgeMs = maxAgeMs;
        this.clock = clock;
    }

    /** Starts a load; the returned ticket is only valid until the next begin or release. */
    synchronized long begin() {
        closeQuietly(model);
        model = null;
        return ++generation;
    }

    /** @return true if stored; false if the load was cancelled meanwhile (the model is closed). */
    synchronized boolean put(long ticket, T loaded) {
        if (ticket != generation || loaded == null) {
            closeQuietly(loaded);
            return false;
        }
        model = loaded;
        storedAt = clock.getAsLong();
        return true;
    }

    /** @return the warm model, handing over ownership, or null if none or stale. */
    synchronized T take() {
        T m = model;
        model = null;
        if (m != null && clock.getAsLong() - storedAt > maxAgeMs) {
            closeQuietly(m);
            return null;
        }
        return m;
    }

    synchronized void release() {
        generation++;
        closeQuietly(model);
        model = null;
    }

    static boolean memoryAllows(long availBytes, boolean lowMemory, long minBytes) {
        return !lowMemory && availBytes >= minBytes;
    }

    private static void closeQuietly(AutoCloseable c) {
        if (c == null) return;
        try {
            c.close();
        } catch (Exception ignored) {
        }
    }
}
