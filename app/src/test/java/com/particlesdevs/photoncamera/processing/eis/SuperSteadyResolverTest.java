package com.particlesdevs.photoncamera.processing.eis;

import static org.junit.Assert.*;

import org.junit.Test;

public class SuperSteadyResolverTest {
    @Test public void eightKHdr60LabMovesTo4kSdr30WithoutDisablingAnything() {
        SuperSteadyResolver.Result r = SuperSteadyResolver.toSuperSteady(
                new SuperSteadyResolver.Settings("7680x4320", 60, true, true));
        assertEquals(new SuperSteadyResolver.Settings("3840x2160", 30, false, false), r.settings);
        assertEquals(4, r.changes.size());
        assertTrue(SuperSteadyResolver.fits(r.settings));
    }

    @Test public void validSettingsAreUntouchedAndResolutionIsKeptWhenSmaller() {
        SuperSteadyResolver.Settings ok = new SuperSteadyResolver.Settings("1920x1080", 24, false, false);
        SuperSteadyResolver.Result r = SuperSteadyResolver.toSuperSteady(ok);
        assertEquals(ok, r.settings);
        assertTrue(r.changes.isEmpty());
    }

    @Test public void fitsRejectsEveryOutOfBudgetAxis() {
        assertFalse(SuperSteadyResolver.fits(new SuperSteadyResolver.Settings("7680x4320", 30, false, false)));
        assertFalse(SuperSteadyResolver.fits(new SuperSteadyResolver.Settings("3840x2160", 60, false, false)));
        assertFalse(SuperSteadyResolver.fits(new SuperSteadyResolver.Settings("3840x2160", 30, true, false)));
        assertFalse(SuperSteadyResolver.fits(new SuperSteadyResolver.Settings("3840x2160", 30, false, true)));
        assertTrue(SuperSteadyResolver.fits(new SuperSteadyResolver.Settings("3840x2160", 30, false, false)));
    }

    @Test public void neutralSummaryNamesTheResultingMode() {
        SuperSteadyResolver.Result r = SuperSteadyResolver.toSuperSteady(
                new SuperSteadyResolver.Settings("7680x4320", 60, false, true));
        assertEquals("Super Steady on \u00b7 4K30",
                SuperSteadyResolver.summary("Super Steady", r.settings.resolution, r.settings.fps));
        assertEquals("8K", SuperSteadyResolver.resolutionLabel("7680x4320"));
        assertEquals("1080p", SuperSteadyResolver.resolutionLabel("1920x1080"));
        assertEquals("2560x1440", SuperSteadyResolver.resolutionLabel("2560x1440"));
    }
}
