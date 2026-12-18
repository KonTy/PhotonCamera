package com.particlesdevs.photoncamera.capture;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class CameraProviderRouteGuardTest {
    @Test
    public void exactOppoMainRouteAndItsVirtualAliasesAreBlocked() {
        String fingerprint = CameraProviderRouteGuard.CPH2841_FINGERPRINT;

        assertTrue(CameraProviderRouteGuard.hasKnownProviderFailure(
                fingerprint, "2"));
        assertTrue(CameraProviderRouteGuard.hasKnownProviderFailure(
                fingerprint, "4"));
        assertTrue(CameraProviderRouteGuard.hasKnownProviderFailure(
                fingerprint, "0"));
        assertTrue(CameraProviderRouteGuard.hasKnownProviderFailure(
                fingerprint, "0-2"));
        assertTrue(CameraProviderRouteGuard.hasKnownProviderFailure(
                fingerprint, "0-2-v"));
        assertTrue(CameraProviderRouteGuard.hasKnownProviderFailure(
                fingerprint, "0#2"));
        assertTrue(CameraProviderRouteGuard.hasKnownProviderFailure(
                fingerprint, "0#4"));
        assertEquals("3", CameraProviderRouteGuard.safeColdOpenFallback(
                fingerprint, "2"));
        assertEquals("3", CameraProviderRouteGuard.safeColdOpenFallback(
                fingerprint, "4"));
    }

    @Test
    public void safeLensAndOtherFirmwareRemainAdmitted() {
        String fingerprint = CameraProviderRouteGuard.CPH2841_FINGERPRINT;

        assertFalse(CameraProviderRouteGuard.hasKnownProviderFailure(
                fingerprint, "3"));
        assertFalse(CameraProviderRouteGuard.hasKnownProviderFailure(
                fingerprint, "5"));
        assertFalse(CameraProviderRouteGuard.hasKnownProviderFailure(
                fingerprint, "0-3"));
        assertFalse(CameraProviderRouteGuard.hasKnownProviderFailure(
                fingerprint, "0#3"));
        assertNull(CameraProviderRouteGuard.safeColdOpenFallback(
                fingerprint, "3"));
        assertFalse(CameraProviderRouteGuard.hasKnownProviderFailure(
                "different-device", "2"));
        assertFalse(CameraProviderRouteGuard.hasKnownProviderFailure(
                fingerprint, null));
    }

    @Test
    public void lineageRuntimeWithSpoofedStockFingerprintIsNotGuarded() {
        String fingerprint = CameraProviderRouteGuard.CPH2841_FINGERPRINT;

        for (String id : new String[] {"0", "2", "4", "0-2", "0#4"}) {
            assertTrue(CameraProviderRouteGuard.hasKnownProviderFailure(
                    fingerprint, id, false));
            assertFalse(CameraProviderRouteGuard.hasKnownProviderFailure(
                    fingerprint, id, true));
        }
    }

    @Test
    public void fullResolutionRawPathClearsBoth200And50MpFailures() {
        assertTrue(CameraProviderRouteGuard.knownMaximumStillFailure("maxraw:16320x12256", false));
        assertTrue(CameraProviderRouteGuard.knownMaximumStillFailure("max:8160x6128", false));
        assertFalse(CameraProviderRouteGuard.knownMaximumStillFailure("maxraw:16320x12256", true));
        assertFalse(CameraProviderRouteGuard.knownMaximumStillFailure("max:8160x6128", true));
        assertFalse(CameraProviderRouteGuard.knownMaximumStillFailure("native", false));
    }
}
