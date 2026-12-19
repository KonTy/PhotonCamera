package com.particlesdevs.photoncamera.processing.panorama;

import static org.junit.Assert.*;

import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.Test;

public class PanoramaCancelMonitorTest {
    @Test
    public void cancelFlagRaisedWithinTwoPollIntervals() throws Exception {
        AtomicBoolean cancelled = new AtomicBoolean();
        int[] progress = {10}, flag = {0};
        PanoramaCancelMonitor m = new PanoramaCancelMonitor(cancelled::get, p -> {}, progress, flag);
        m.start();
        Thread.sleep(120);
        assertEquals(0, flag[0]);
        long t0 = System.nanoTime();
        cancelled.set(true);
        while (flag[0] == 0 && System.nanoTime() - t0 < 2_000_000_000L) Thread.sleep(1);
        long ms = (System.nanoTime() - t0) / 1_000_000L;
        m.stop();
        assertEquals(1, flag[0]);
        assertTrue("latency " + ms, ms <= 2 * PanoramaCancelMonitor.POLL_MS + 50);
    }

    @Test
    public void relaysProgressOnceAndStopsAt100() throws Exception {
        int[] progress = {0}, flag = {0};
        java.util.List<Integer> seen = new java.util.concurrent.CopyOnWriteArrayList<>();
        PanoramaCancelMonitor m = new PanoramaCancelMonitor(() -> false, seen::add, progress, flag);
        m.start();
        Thread.sleep(130);
        progress[0] = 100;
        Thread.sleep(130);
        m.stop();
        assertEquals(java.util.List.of(0, 100), seen);
        assertEquals(0, flag[0]);
    }

    @Test
    public void callbackFailureCancelsNativeAndIsReported() throws Exception {
        int[] progress = {5}, flag = {0};
        PanoramaCancelMonitor m = new PanoramaCancelMonitor(() -> false,
                p -> { throw new IllegalStateException("boom"); }, progress, flag);
        m.start();
        Thread.sleep(150);
        m.stop();
        assertEquals(1, flag[0]);
        assertNotNull(m.failure());
    }
}
