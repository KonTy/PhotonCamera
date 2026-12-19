package com.particlesdevs.photoncamera.capture;

import org.junit.Test;

import static org.junit.Assert.*;

public class BoundedWaitTest {
    @Test public void returnsTrueWhenConditionHolds() {
        assertTrue(BoundedWait.until(() -> true, 50L));
    }

    @Test public void givesUpAtTheTimeoutInsteadOfSpinning() {
        long start = System.nanoTime();
        assertFalse(BoundedWait.until(() -> false, 30L));
        assertTrue((System.nanoTime() - start) / 1_000_000L < 1000L);
    }

    @Test public void interruptEndsTheWaitAndKeepsTheFlag() {
        Thread.currentThread().interrupt();
        assertFalse(BoundedWait.until(() -> false, 5000L));
        assertTrue(Thread.interrupted());
    }
}
