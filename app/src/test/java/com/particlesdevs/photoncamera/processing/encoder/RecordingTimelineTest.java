package com.particlesdevs.photoncamera.processing.encoder;

import static org.junit.Assert.*;
import org.junit.Test;

public class RecordingTimelineTest {
    private static final long START = 253_000_000_000L, SUSPEND = 7_257_476_896L;

    @Test public void concertOffsetsDoNotDependOnWhichEncoderDrainsFirst() {
        for (long offset : new long[]{0, SUSPEND, 7_172_052_604L, 7_257_538_104L}) {
            for (boolean audioFirst : new boolean[]{true, false}) {
                RecordingTimeline clock = new RecordingTimeline(START, offset, 30, 48000);
                long frame = START + 12_000;
                if (audioFirst) assertEquals(0, clock.next(false, START + offset, START + 100_000));
                assertEquals(12_000, clock.next(true, frame, START + 100_000));
                if (!audioFirst) assertEquals(0, clock.next(false, START + offset, START + 100_000));
                for (int i = 1; i < 394; i++) {
                    long delta = i * 1_000_000L / 30;
                    assertEquals(12_000 + delta, clock.next(true, frame + delta, START + delta + 100_000));
                }
                assertEquals(0, clock.corrections());
            }
        }
    }

    @Test public void repeatedPtsCannotCollapse394FramesTo39Milliseconds() {
        RecordingTimeline clock = new RecordingTimeline(START, SUSPEND, 30, 48000);
        long last = 0;
        for (int i = 0; i < 394; i++) last = clock.next(true, 0, START + i * 33333L);
        assertEquals(13_100_000, last, 200);
        assertEquals(393, clock.corrections());
        assertNotNull(clock.problem(true));
        assertNull(clock.problem(false));
    }

    @Test public void preservesRealGapsAndRebasesClockResetsWithoutLosingFollowingCadence() {
        RecordingTimeline t = new RecordingTimeline(START, SUSPEND, 30, 48000);
        assertEquals(0, t.next(true, START + SUSPEND, START + 100_000));
        assertEquals(100_000, t.next(true, START + SUSPEND + 100_000, START + 150_000));
        assertEquals(133_333, t.next(true, 0, START + 160_000));
        assertEquals(166_667, t.next(true, 33_334, START + 180_000));
        assertEquals(200_000, t.next(true, SUSPEND, START + 250_000));
        assertEquals(2, t.corrections());
    }

    @Test public void longTakeWithIndependentAudioAndVideoRatesStaysAligned() {
        RecordingTimeline t = new RecordingTimeline(START, SUSPEND, 30, 48000);
        for (long i=0; i<108_000; i++) {
            long dt=i*1_000_000/30;
            t.next(true, START + dt, START + dt + 60_000);
        }
        assertNotNull(t.problem(true));
        for (long i=0; i<168_750; i++) {
            long dt=i*1_024_000_000/48_000;
            t.next(false, START + dt, START + dt + 80_000);
        }
        assertNull(t.problem(true));
        assertEquals(0,t.corrections());
    }
}
