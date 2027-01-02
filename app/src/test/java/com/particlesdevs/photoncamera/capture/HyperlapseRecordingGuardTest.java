package com.particlesdevs.photoncamera.capture;

import org.junit.Test;

import static org.junit.Assert.*;

public class HyperlapseRecordingGuardTest {
    @Test public void keepsRecordingWithRoomAndPower() {
        assertNull(HyperlapseRecordingGuard.stopReason(50L << 30, 30_000_000, 40, false));
        assertNull(HyperlapseRecordingGuard.stopReason(-1, 30_000_000, 100, true));
    }

    @Test public void stopsWhileThereIsStillRoomToRender() {
        assertEquals("storage low", HyperlapseRecordingGuard.stopReason(
                HyperlapseRecordingGuard.RENDER_MIN_FREE_BYTES + (500L << 20), 12_000_000, 50, false));
    }

    @Test public void stopsToFinalizeOnLowStorageOrBattery() {
        assertEquals("storage low", HyperlapseRecordingGuard.stopReason(100L << 20, 30_000_000, 50, false));
        assertEquals("battery low", HyperlapseRecordingGuard.stopReason(50L << 30, 30_000_000, 3, false));
        assertNull(HyperlapseRecordingGuard.stopReason(50L << 30, 30_000_000, 3, true));
    }
}
