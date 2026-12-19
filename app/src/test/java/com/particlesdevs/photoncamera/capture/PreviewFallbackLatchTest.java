package com.particlesdevs.photoncamera.capture;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class PreviewFallbackLatchTest {
    @Test public void providerErrorClaimsOnlyOneFallback() {
        PreviewFallbackLatch latch = new PreviewFallbackLatch();

        assertTrue(latch.begin("2", "3"));
        assertFalse(latch.begin("0", "3"));
        assertEquals("2", latch.failedRoute());
        assertEquals("3", latch.fallbackRoute());
        assertTrue(latch.active());
    }

    @Test public void firstSafeFrameReleasesLatchForFutureSession() {
        PreviewFallbackLatch latch = new PreviewFallbackLatch();
        assertTrue(latch.begin("2", "3"));
        latch.frameObserved();

        assertFalse(latch.active());
        assertTrue(latch.begin("0", "3"));
    }

    @Test public void noFallbackAndSameRouteAreNotClaimed() {
        PreviewFallbackLatch latch = new PreviewFallbackLatch();

        assertFalse(latch.begin("3", null));
        assertFalse(latch.begin("3", "3"));
        assertFalse(latch.active());
    }
}
