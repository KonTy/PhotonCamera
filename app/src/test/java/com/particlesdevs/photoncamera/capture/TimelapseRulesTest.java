package com.particlesdevs.photoncamera.capture;

import org.junit.Test;

import static org.junit.Assert.*;

public class TimelapseRulesTest {
    @Test public void aKnobPutBackToAutoIsNotManual() {
        org.junit.Assert.assertFalse(TimelapseRules.manualExposure(-1, -1));
        org.junit.Assert.assertFalse(TimelapseRules.manualExposure(0, 0));
        org.junit.Assert.assertTrue(TimelapseRules.manualExposure(1_000_000_000L, 0));
        org.junit.Assert.assertTrue(TimelapseRules.manualExposure(0, 800));
    }

    @Test public void sequencesNeverUseTheHiResOutput() {
        org.junit.Assert.assertTrue(TimelapseRules.singleShot(1));
        org.junit.Assert.assertFalse(TimelapseRules.singleShot(2));
        org.junit.Assert.assertFalse(TimelapseRules.singleShot(120));
    }

    @Test public void unsetSequenceGetsADefaultLength() {
        assertEquals(120, TimelapseRules.frameCount(1));
        assertEquals(2, TimelapseRules.frameCount(2));
        assertFalse(TimelapseRules.renderable(1));
        assertTrue(TimelapseRules.renderable(2));
    }

    @Test public void nightIntervalFitsTheWholeStack() {
        assertEquals(142_000, TimelapseRules.nightIntervalMillis(30_000, 16_000_000_000L, 7));
        assertEquals(45_000, TimelapseRules.nightIntervalMillis(1_000, 100_000_000L, 6));
        assertEquals(300_000, TimelapseRules.nightIntervalMillis(1_000, 30_000_000_000L, 20));
    }

    @Test public void renderWaitsOnlyForRealObstacles() {
        long plenty = 4L << 30;
        assertNull(TimelapseRules.renderDeferReason(plenty, 10_000_000, 120, 30, 2, 50, false));
        assertNull(TimelapseRules.renderDeferReason(-1, 10_000_000, 120, 30, 0, 2, true));
        assertNotNull(TimelapseRules.renderDeferReason(1 << 20, 10_000_000, 120, 30, 0, 50, false));
        assertNotNull(TimelapseRules.renderDeferReason(plenty, 10_000_000, 120, 30, 3, 50, false));
        assertNotNull(TimelapseRules.renderDeferReason(plenty, 10_000_000, 120, 30, 0, 2, false));
    }

    @Test public void coverCropsWithoutStretching() {
        assertEquals(new TimelapseRules.Cover(1920, 1440, 0, 180),
                TimelapseRules.cover(4000, 3000, 1920, 1080));
        assertEquals(new TimelapseRules.Cover(1920, 2560, 0, 740),
                TimelapseRules.cover(3000, 4000, 1920, 1080));
        assertEquals(new TimelapseRules.Cover(1920, 1080, 0, 0),
                TimelapseRules.cover(3840, 2160, 1920, 1080));
    }
}
