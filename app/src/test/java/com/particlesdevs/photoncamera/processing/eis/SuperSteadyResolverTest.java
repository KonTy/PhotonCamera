package com.particlesdevs.photoncamera.processing.eis;

import static org.junit.Assert.*;

import org.junit.Test;

public class SuperSteadyResolverTest {
    @Test public void eightKSdr60LabKeepsResolutionAndFpsWithoutForcing4k30() {
        SuperSteadyResolver.Settings eightK60 = new SuperSteadyResolver.Settings("7680x4320", 60, false, true);
        SuperSteadyResolver.Result r = SuperSteadyResolver.toSuperSteady(eightK60);
        assertEquals(eightK60, r.settings);
        assertTrue(r.changes.isEmpty());
        assertTrue(SuperSteadyResolver.fits(r.settings));
    }

    @Test public void hdrAndHighSpeedAreAdjustedWhileKeepingResolution() {
        SuperSteadyResolver.Result r = SuperSteadyResolver.toSuperSteady(
                new SuperSteadyResolver.Settings("7680x4320", 120, true, true));
        assertEquals(new SuperSteadyResolver.Settings("7680x4320", 60, false, true), r.settings);
        assertEquals(2, r.changes.size());
        assertTrue(SuperSteadyResolver.fits(r.settings));
    }

    @Test public void fitsAllows8kAnd60FpsSdrButRejectsHdrAndSlowMo() {
        assertTrue(SuperSteadyResolver.fits(new SuperSteadyResolver.Settings("7680x4320", 60, false, true)));
        assertTrue(SuperSteadyResolver.fits(new SuperSteadyResolver.Settings("3840x2160", 60, false, false)));
        assertFalse(SuperSteadyResolver.fits(new SuperSteadyResolver.Settings("3840x2160", 120, false, false)));
        assertFalse(SuperSteadyResolver.fits(new SuperSteadyResolver.Settings("3840x2160", 30, true, false)));
    }

    @Test public void neutralSummaryNamesTheResultingMode() {
        SuperSteadyResolver.Result r = SuperSteadyResolver.toSuperSteady(
                new SuperSteadyResolver.Settings("7680x4320", 60, false, true));
        assertEquals("Super Steady on \u00b7 8K60",
                SuperSteadyResolver.summary("Super Steady", r.settings.resolution, r.settings.fps));
        assertEquals("8K", SuperSteadyResolver.resolutionLabel("7680x4320"));
        assertEquals("1080p", SuperSteadyResolver.resolutionLabel("1920x1080"));
        assertEquals("2560x1440", SuperSteadyResolver.resolutionLabel("2560x1440"));
    }
}
