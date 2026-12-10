package com.particlesdevs.photoncamera.capture;

import org.junit.Test;

import static org.junit.Assert.*;

public class NightSkyTimelapsePlanTest {
    @Test public void slotsAreOrderedAndExposureCannotOverlapTheNextCapture() {
        TimelapseCaptureSpec spec = TimelapseCaptureSpec.nightSky(
                4, 45_000, 1920, 1080, 30, 10_000_000, true);
        NightSkyTimelapsePlan plan = plan(spec, 1_000_000_000L, 30_000_000_000L,
                100, 3200, 0.0, 0, 0, 24.0);

        assertEquals(4, plan.slots().size());
        for (int index = 0; index < plan.slots().size(); index++) {
            assertEquals(index, plan.slots().get(index).index());
            assertEquals(index * 45_000_000_000L,
                    plan.slots().get(index).startOffsetNs());
            assertTrue(plan.slots().get(index).exposure().exposureNs()
                    < 45_000_000_000L);
        }
        assertEquals(0.0, plan.fixedFocusDiopters(), 0.0);

        TimelapseCaptureSpec shortInterval = TimelapseCaptureSpec.nightSky(
                2, 1_000, 1920, 1080, 30, 10_000_000, true);
        assertThrows(IllegalStateException.class, () ->
                plan(shortInterval, 2_000_000_000L, 30_000_000_000L,
                        100, 3200, 0.0, 2_000_000_000L, 400, 24.0));
    }

    @Test public void shortSavedPeriodIsRaisedAndConflictReportsIntervalAndExposure() {
        assertEquals(45_000L, TimelapseCaptureSpec.nightSkyAdmissionInterval(8_000L));
        assertEquals(120_000L, TimelapseCaptureSpec.nightSkyAdmissionInterval(120_000L));
        TimelapseCaptureSpec raised = TimelapseCaptureSpec.nightSky(
                2, TimelapseCaptureSpec.nightSkyAdmissionInterval(8_000L),
                1920, 1080, 30, 10_000_000, true);
        assertEquals(45_000L, raised.intervalMillis());
        TimelapseCaptureSpec conflict = TimelapseCaptureSpec.nightSky(
                2, 8_000, 1920, 1080, 30, 10_000_000, true);
        IllegalStateException e = assertThrows(IllegalStateException.class, () ->
                plan(conflict, 1_000_000_000L, 30_000_000_000L,
                        100, 3200, 0.0, 20_000_000_000L, 400, 24.0));
        assertTrue(e.getMessage(), e.getMessage().contains("interval 8000 ms")
                && e.getMessage().contains("exposure 20000 ms"));
    }

    @Test public void autoFocusCannotOwnANightSkyPlan() {
        TimelapseCaptureSpec spec = TimelapseCaptureSpec.nightSky(
                2, 45_000, 1920, 1080, 30, 10_000_000, true);
        assertThrows(IllegalStateException.class, () ->
                plan(spec, 1_000_000_000L, 30_000_000_000L,
                        100, 3200, -1.0, 0, 0, 24.0));
    }

    @Test public void lumaCorrectionIsClampedPerFrameAndInsideSensorBounds() {
        TimelapseCaptureSpec spec = TimelapseCaptureSpec.nightSky(
                3, 45_000, 1920, 1080, 30, 10_000_000, true);
        NightSkyTimelapsePlan plan = plan(
                spec, 1_000_000_000L, 30_000_000_000L,
                100, 3200, 0.5, 10_000_000_000L, 800, 24.0);
        var previous = plan.slots().get(0).exposure();

        var brighter = plan.adjust(previous, 0.45);
        var darker = plan.adjust(previous, 0.03);

        assertTrue(brighter.exposureNs() <= previous.exposureNs()
                * (1.0 + NightSkyTimelapsePlan.MAXIMUM_PER_FRAME_EXPOSURE_CHANGE + 0.01));
        assertTrue(darker.exposureNs() >= previous.exposureNs()
                && darker.exposureNs() <= 30_000_000_000L);
        assertTrue(darker.iso() >= 100 && darker.iso() <= 3200);
    }

    private static NightSkyTimelapsePlan plan(
            TimelapseCaptureSpec spec,
            long minimumExposureNs,
            long maximumExposureNs,
            int minimumIso,
            int maximumIso,
            double focus,
            long exposureNs,
            int iso,
            double focalMm) {
        return new NightSkyTimelapsePlan(
                spec, minimumExposureNs, maximumExposureNs,
                minimumIso, maximumIso, focus, exposureNs, iso,
                focalMm, 0.18);
    }
}
