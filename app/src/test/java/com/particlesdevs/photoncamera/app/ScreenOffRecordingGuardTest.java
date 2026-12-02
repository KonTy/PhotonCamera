package com.particlesdevs.photoncamera.app;

import android.os.PowerManager;
import org.junit.Test;
import static org.junit.Assert.*;

public class ScreenOffRecordingGuardTest {
    @Test public void storageReserveIncludesThirtySecondsAtTheRequestedRate() {
        long reserve = 200_000_000L / 8L * 30L;
        assertFalse(ScreenOffRecordingGuard.evaluate(
                reserve - 1, PowerManager.THERMAL_STATUS_MODERATE,
                200_000_000L).allowed());
        assertTrue(ScreenOffRecordingGuard.evaluate(
                reserve, PowerManager.THERMAL_STATUS_MODERATE,
                200_000_000L).allowed());
    }

    @Test public void severeThermalOrMissingResourceStateFailsClosed() {
        assertFalse(ScreenOffRecordingGuard.evaluate(
                2L * 1024L * 1024L * 1024L,
                PowerManager.THERMAL_STATUS_SEVERE, 10_000_000L).allowed());
        assertFalse(ScreenOffRecordingGuard.evaluate(
                -1, PowerManager.THERMAL_STATUS_NONE, 10_000_000L).allowed());
        assertFalse(ScreenOffRecordingGuard.evaluate(
                1L << 30, PowerManager.THERMAL_STATUS_NONE, 0).allowed());
    }
}
