package com.particlesdevs.photoncamera.capture;

import android.os.PowerManager;

import org.junit.Test;

import static org.junit.Assert.*;

public class NightSkyTimelapseGuardTest {
    @Test public void healthyUnpluggedRunRetainsThePrivateFrameReserve() {
        long required = NightSkyTimelapseGuard.MINIMUM_AVAILABLE_BYTES
                + 16L * NightSkyTimelapseGuard.PRIVATE_FRAME_RESERVE_BYTES;
        assertTrue(NightSkyTimelapseGuard.evaluate(
                required, PowerManager.THERMAL_STATUS_MODERATE, 35, false, 16)
                .allowed());
        assertFalse(NightSkyTimelapseGuard.evaluate(
                required - 1, PowerManager.THERMAL_STATUS_MODERATE, 35, false, 16)
                .allowed());
    }

    @Test public void severeThermalOrLowUnpluggedBatteryStopsBeforeCapture() {
        long available = 40L * 1024L * 1024L * 1024L;
        assertFalse(NightSkyTimelapseGuard.evaluate(
                available, PowerManager.THERMAL_STATUS_SEVERE, 80, false, 4)
                .allowed());
        assertFalse(NightSkyTimelapseGuard.evaluate(
                available, PowerManager.THERMAL_STATUS_NONE, 19, false, 4)
                .allowed());
        assertTrue(NightSkyTimelapseGuard.evaluate(
                available, PowerManager.THERMAL_STATUS_NONE, 19, true, 4)
                .allowed());
    }
}
