package com.particlesdevs.photoncamera.capture;

import com.particlesdevs.photoncamera.processing.encoder.VideoProfile;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class CameraProviderRouteGuardTest {
    private static final String FINGERPRINT = "OPPO/CPH2841IN/OP627CL1:16/BP2A.250605.015/"
            + "B.R4T2.29f5fc9-54e8c2-574b37:user/release-keys";

    @Test
    public void exactOppoMainRouteAndItsVirtualAliasesAreBlocked() {
        String fingerprint = FINGERPRINT;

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
        String fingerprint = FINGERPRINT;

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
        String fingerprint = FINGERPRINT;

        for (String id : new String[] {"0", "2", "4", "0-2", "0#4"}) {
            assertTrue(CameraProviderRouteGuard.hasKnownProviderFailure(
                    fingerprint, id, false));
            assertFalse(CameraProviderRouteGuard.hasKnownProviderFailure(
                    fingerprint, id, true));
        }
    }

    private static VideoProfile.StillRule rule(String camera, String size, boolean blocked, boolean fullRaw) {
        return CameraProviderRouteGuard.stillRule(VideoProfile.forFirmware(FINGERPRINT), camera, size, blocked,
                property -> fullRaw);
    }

    @Test
    public void fullResolutionRawPathClearsBoth200And50MpFailures() {
        assertNotNull(rule("2", "maxraw:16320x12256", true, false));
        assertNotNull(rule("0#2", "max:8160x6128", true, false));
        assertNull(rule("2", "maxraw:16320x12256", true, true));
        assertNull(rule("2", "max:8160x6128", true, true));
        assertNull(rule("2", "native", true, false));
        assertNull(rule("3", "max:8160x6128", true, false));
    }

    @Test
    public void mainLensBinsFiftyMegapixelsOnlyFromTheFullRawPath() {
        assertEquals(4, rule("2", "max:8160x6128", false, true).cell());
        assertNull(rule("2", "max:8160x6128", false, false));
        assertNull(rule("4", "max:8160x6128", false, true));
    }

    @Test
    public void crashingTelephotoRawIsReplacedByItsFiftyMegapixelStill() {
        for (boolean fullRaw : new boolean[]{true, false})
            assertEquals("max:8160x6128", rule("4", "maxraw:16384x12288", true, fullRaw).replacement());
        assertNull(rule("2", "maxraw:16384x12288", true, false));
    }
}
