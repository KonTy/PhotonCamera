package com.particlesdevs.photoncamera.processing.supersteady;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class SuperSteadyMediaAlignmentTest {
    private static final long FRAME_PERIOD_NS = 33_333_333L;
    private static final long MAXIMUM_RELATIVE_SKEW_US =
            FRAME_PERIOD_NS / 1000L / 5L;

    @Test
    public void camera5StartupGapAdmitsOnlyTheContinuousSuffix() {
        List<Long> videoTimes = videoTimes(80);
        List<SuperSteadyFrameTiming> timings = camera5Timings(82);

        SuperSteadyMediaAlignment alignment = SuperSteadyMediaAlignment.find(
                videoTimes, timings, FRAME_PERIOD_NS, MAXIMUM_RELATIVE_SKEW_US);

        assertEquals(2, alignment.videoStartIndex());
        assertEquals(1, alignment.timingStartIndex());
        assertEquals(78, alignment.frameCount());
    }

    @Test
    public void unrelatedRecorderAndSensorSequencesAreRejected() {
        List<SuperSteadyFrameTiming> timings = camera5Timings(6);
        List<Long> videoTimes = List.of(
                1_000_000L,
                1_033_389L,
                1_066_778L,
                1_100_167L,
                1_133_556L,
                1_166_945L);

        SuperSteadyException failure = assertThrows(
                SuperSteadyException.class,
                () -> SuperSteadyMediaAlignment.find(
                        videoTimes,
                        timings,
                        FRAME_PERIOD_NS,
                        MAXIMUM_RELATIVE_SKEW_US));

        assertEquals(
                SuperSteadyException.Code.INVALID_TIMING,
                failure.code());
    }

    private static List<Long> videoTimes(int frameCount) {
        List<Long> times = new ArrayList<>(frameCount);
        for (int index = 0; index < frameCount; index++)
            times.add(1_300L + index * 33_389L);
        return times;
    }

    private static List<SuperSteadyFrameTiming> camera5Timings(int frameCount) {
        List<SuperSteadyFrameTiming> timings = new ArrayList<>(frameCount);
        long sessionOriginNs = 100_000_000_000L;
        for (int sequence = 0; sequence < frameCount; sequence++) {
            long timestampNs = sequence == 0
                    ? sessionOriginNs
                    : sessionOriginNs + 66_777_000L
                            + (sequence - 1L) * 33_388_000L;
            timings.add(new SuperSteadyFrameTiming(
                    sequence,
                    sequence + 100L,
                    timestampNs,
                    18_000_000L,
                    SuperSteadyTestFixtures.runtime()));
        }
        return timings;
    }
}
