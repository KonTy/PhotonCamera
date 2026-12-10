package com.particlesdevs.photoncamera.processing.encoder;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class HighSpeedGuardTest {
    @Test public void blocksOnlyTheCph2841Fingerprint() {
        assertTrue(HighSpeedGuard.blocked(HighSpeedGuard.CPH2841_FINGERPRINT));
        assertFalse(HighSpeedGuard.blocked("google/pixel/x:16/B/1:user/release-keys"));
        assertFalse(HighSpeedGuard.blocked(null));
    }

    @Test public void debugOverrideReopensTheGuard() {
        HighSpeedGuard.setDebugOverride(true);
        try { assertFalse(HighSpeedGuard.blocked()); } finally { HighSpeedGuard.setDebugOverride(false); }
    }
}
