package com.particlesdevs.photoncamera.capture;

import org.junit.Test;

import static org.junit.Assert.*;

public class TimelapseCaptureSpecTest {
    @Test public void outputTimingUsesFrameRateNotCaptureInterval() {
        TimelapseCaptureSpec spec = TimelapseCaptureSpec.normal(
                300, 30_000, 1920, 1080, 30, 8_000_000, true);
        assertEquals(300 / 30d, spec.outputDurationSeconds(), 0);
        assertEquals(0L, spec.presentationTimeNs(0));
        assertEquals(0L, spec.presentationTimeUs(0));
        assertEquals(1_000_000_000L / 30, spec.presentationTimeNs(1));
        assertEquals(1_000_000L / 30, spec.presentationTimeUs(1));
        assertEquals(299L * 1_000_000_000L / 30, spec.presentationTimeNs(299));
        assertEquals(10_000_000L, spec.exclusiveEndTimeUs());
        assertFalse(spec.nightSky());
        assertEquals("video/hevc", spec.mimeType());
    }

    @Test public void exclusiveEndIsOnePlaybackIntervalAfterTheLastPicture() {
        TimelapseCaptureSpec spec = TimelapseCaptureSpec.normal(
                4, 1_000, 320, 180, 25, 8_000_000, false);
        assertEquals(120_000_000L, spec.presentationTimeNs(3));
        assertEquals(120_000L, spec.presentationTimeUs(3));
        assertEquals(160_000L, spec.exclusiveEndTimeUs());
        assertEquals(40_000L,
                spec.exclusiveEndTimeUs() - spec.presentationTimeNs(3) / 1_000L);
    }

    @Test public void boundedHyperlapseLengthCanUseSixHundredFrames() {
        TimelapseCaptureSpec spec = TimelapseCaptureSpec.normal(
                600, 1_000, 1920, 1080, 30, 30_000_000, true);
        assertEquals(20d, spec.outputDurationSeconds(), 0d);
    }

    @Test public void nightVariantIsDistinctFromNormalPhotoTimelapse() {
        TimelapseCaptureSpec spec = TimelapseCaptureSpec.nightSky(
                60, 45_000, 1920, 1080, 24, 10_000_000, false);
        assertTrue(spec.nightSky());
        assertEquals(TimelapseCaptureSpec.Variant.NIGHT_SKY, spec.variant());
        assertEquals("video/avc", spec.mimeType());
    }

    @Test public void durationCreatesACompleteOrderedCaptureSchedule() {
        TimelapseCaptureSpec spec = TimelapseCaptureSpec.fromDuration(
                TimelapseCaptureSpec.Variant.NORMAL, 65_000, 5_000,
                1920, 1080, 30, 8_000_000, true);
        assertEquals(14, spec.frameCount());
        assertEquals(65_000, spec.captureDurationMillis());
        assertThrows(IllegalArgumentException.class,
                () -> TimelapseCaptureSpec.fromDuration(
                        TimelapseCaptureSpec.Variant.NORMAL, 300_000_000, 1_000,
                        1920, 1080, 30, 8_000_000, true));
    }

    @Test public void invalidCaptureOutputAndClockValuesAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> TimelapseCaptureSpec.normal(
                1, 1_000, 1920, 1080, 30, 8_000_000, true));
        assertThrows(IllegalArgumentException.class, () -> TimelapseCaptureSpec.normal(
                2, 999, 1920, 1080, 30, 8_000_000, true));
        assertThrows(IllegalArgumentException.class, () -> TimelapseCaptureSpec.normal(
                2, 1_000, 1919, 1080, 30, 8_000_000, true));
        assertThrows(IllegalArgumentException.class, () -> TimelapseCaptureSpec.normal(
                2, 1_000, 1920, 1080, 0, 8_000_000, true));
        assertThrows(IllegalArgumentException.class, () -> TimelapseCaptureSpec.normal(
                2, 1_000, 1920, 1080, 30, 0, true));
        assertThrows(IllegalArgumentException.class, () -> TimelapseCaptureSpec.normal(
                2, 1_000, 1920, 1080, 30, 200_000_001, true));
    }
}
