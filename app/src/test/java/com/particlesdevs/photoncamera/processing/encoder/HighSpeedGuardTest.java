package com.particlesdevs.photoncamera.processing.encoder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class HighSpeedGuardTest {
    @Test public void blocksOnlyTheCph2841Fingerprint() {
        assertTrue(HighSpeedGuard.blocked(GeneratedVideoProfiles.forModel("PMA110").firmware()));
        assertFalse(HighSpeedGuard.blocked("google/pixel/x:16/B/1:user/release-keys"));
        assertFalse(HighSpeedGuard.blocked(null));
    }

    @Test public void debugOverrideReopensTheGuard() {
        HighSpeedGuard.setDebugOverride(true);
        try { assertFalse(HighSpeedGuard.blocked()); } finally { HighSpeedGuard.setDebugOverride(false); }
    }

    @Test public void savedHighSpeedIsClampedOnlyWhereBlocked() {
        assertEquals(3, HighSpeedGuard.clampedFpsMode(true, 120));
        assertEquals(3, HighSpeedGuard.clampedFpsMode(true, 240));
        assertEquals(-1, HighSpeedGuard.clampedFpsMode(true, 60));
        assertEquals(-1, HighSpeedGuard.clampedFpsMode(false, 240));
        assertTrue(HighSpeedGuard.clearsSlowMotion(true, true));
        assertFalse(HighSpeedGuard.clearsSlowMotion(false, true));
        assertFalse(HighSpeedGuard.clearsSlowMotion(true, false));
    }
}
