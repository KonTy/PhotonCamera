package com.particlesdevs.photoncamera.tracking;

import static org.junit.Assert.*;
import org.junit.Test;

public class TapAcquisitionTest {
    @Test public void givesPeopleSeveralFramesButDoesNotWaitForFifteenMisses() {
        assertFalse(SubjectTrackingService.fallbackDue(3, 240));
        assertTrue(SubjectTrackingService.fallbackDue(4, 320));
    }

    @Test public void slowDetectorGetsOneRealChanceBeforePatchFallback() {
        assertFalse(SubjectTrackingService.fallbackDue(0, 600));
        assertTrue(SubjectTrackingService.fallbackDue(1, 600));
    }
}
