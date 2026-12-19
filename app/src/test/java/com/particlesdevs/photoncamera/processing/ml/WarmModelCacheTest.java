package com.particlesdevs.photoncamera.processing.ml;

import static org.junit.Assert.*;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.Test;

public class WarmModelCacheTest {
    private static final class M implements AutoCloseable {
        final AtomicInteger closed;
        M(AtomicInteger c) { closed = c; }
        @Override public void close() { closed.incrementAndGet(); }
    }

    @Test public void takeHandsOverOwnershipOnce() {
        AtomicInteger closed = new AtomicInteger();
        WarmModelCache<M> c = new WarmModelCache<>(1000, () -> 0);
        M m = new M(closed);
        assertTrue(c.put(c.begin(), m));
        assertSame(m, c.take());
        assertNull(c.take());
        assertEquals(0, closed.get());
    }

    @Test public void releaseDuringLoadClosesLateModel() {
        AtomicInteger closed = new AtomicInteger();
        WarmModelCache<M> c = new WarmModelCache<>(1000, () -> 0);
        long ticket = c.begin();
        c.release();
        assertFalse(c.put(ticket, new M(closed)));
        assertEquals(1, closed.get());
        assertNull(c.take());
    }

    @Test public void staleModelIsClosedNotReused() {
        AtomicInteger closed = new AtomicInteger();
        AtomicLong now = new AtomicLong();
        WarmModelCache<M> c = new WarmModelCache<>(1000, now::get);
        c.put(c.begin(), new M(closed));
        now.set(1001);
        assertNull(c.take());
        assertEquals(1, closed.get());
    }

    @Test public void memoryGuard() {
        assertTrue(WarmModelCache.memoryAllows(800L << 20, false, 600L << 20));
        assertFalse(WarmModelCache.memoryAllows(800L << 20, true, 600L << 20));
        assertFalse(WarmModelCache.memoryAllows(100L << 20, false, 600L << 20));
    }
}
