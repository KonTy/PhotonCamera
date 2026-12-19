package com.particlesdevs.photoncamera.capture;

import static org.junit.Assert.*;

import org.junit.Test;

public class HikeHyperlapsePlanTest {
    private static final long TWO_HOURS = 2 * 3600_000L;

    @Test public void twoHourHikeIntoTwoMinutesStreamsAtLowFps() {
        HikeHyperlapsePlan p = HikeHyperlapsePlan.defaults(TWO_HOURS);
        assertEquals(3600, p.outputFrames);
        assertEquals(2000, p.intervalMillis);
        assertEquals(60.0, p.speed, 1e-9);
        assertEquals(HikeHyperlapsePlan.Strategy.LOW_FPS_STREAM, p.strategy);
        assertEquals(1, p.sensorFps);
    }

    @Test public void longIntervalsIdleBetweenShots() {
        HikeHyperlapsePlan p = HikeHyperlapsePlan.forInterval(TWO_HOURS, 5000, 30);
        assertEquals(HikeHyperlapsePlan.Strategy.IDLE_BETWEEN_SHOTS, p.strategy);
        assertEquals(0, p.sensorFps);
        assertEquals(1441, p.shots);
        assertEquals(TWO_HOURS / 1000 * 50 * 16, p.gyroBytes);
    }

    @Test public void shortIntervalSetsSensorFpsFromInterval() {
        HikeHyperlapsePlan p = HikeHyperlapsePlan.forInterval(600_000L, 500, 30);
        assertEquals(HikeHyperlapsePlan.Strategy.LOW_FPS_STREAM, p.strategy);
        assertEquals(2, p.sensorFps);
        assertTrue(p.outputFrames > TimelapseCaptureSpec.MAX_FRAMES);
    }

    @Test(expected = IllegalArgumentException.class) public void rejectsTooShortInterval() {
        HikeHyperlapsePlan.forInterval(60_000L, 10, 30);
    }
}
