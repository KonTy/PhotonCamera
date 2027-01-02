package com.particlesdevs.photoncamera.control;

import org.junit.Test;

import static org.junit.Assert.*;

public class IntervalCaptureSequenceTest {
    @Test public void defaultsDoNotScheduleAnything() {
        IntervalCaptureSequence sequence = new IntervalCaptureSequence();
        assertFalse(sequence.busy());
        assertEquals(0, sequence.begin(0));
    }

    @Test public void oneShotOwnerUsesASeparateExactCountContract() {
        IntervalCaptureSequence sequence = new IntervalCaptureSequence();
        sequence.startOneShot(10);
        assertTrue(sequence.acquireProcess());
        long ticket = sequence.begin(10);
        assertTrue(ticket > 0);
        assertEquals(1, sequence.state().total());
        assertTrue(sequence.finish(ticket, true, 11));
        assertFalse(sequence.busy());
        assertFalse(IntervalCaptureSequence.processBusy());
        assertEquals(1, sequence.state().completed());
        assertThrows(IllegalArgumentException.class, () -> sequence.startOneShot(-1));
    }

    @Test public void slightlyLateStartKeepsTheNextSlot() {
        IntervalCaptureSequence sequence = new IntervalCaptureSequence();
        sequence.start(3, 30_000, 0);
        long first = sequence.begin(0);
        sequence.finish(first, true, 3000);
        long second = sequence.begin(30_900);
        sequence.finish(second, true, 33_000);
        assertEquals(27_000, sequence.delay(33_000));
    }

    @Test public void finiteSequenceWaitsForRetirementAndTheNextSlot() {
        IntervalCaptureSequence sequence = new IntervalCaptureSequence();
        sequence.start(2, 1000, 100);
        long first = sequence.begin(100);
        assertTrue(first > 0);
        assertEquals(0, sequence.begin(5000));
        assertTrue(sequence.finish(first, true, 600));
        assertEquals(500, sequence.delay(600));
        assertEquals(0, sequence.begin(1099));
        long second = sequence.begin(1100);
        assertTrue(second > first);
        assertTrue(sequence.finish(second, true, 1200));
        assertFalse(sequence.busy());
        assertEquals(2, sequence.state().completed());
        assertEquals(0, sequence.begin(10_000));
    }

    @Test public void overrunsSkipSlotsWithoutCatchupOrExactBoundaryPenalty() {
        IntervalCaptureSequence sequence = new IntervalCaptureSequence();
        sequence.start(3, 1000, 0);
        long first = sequence.begin(0);
        sequence.finish(first, true, 2500);
        assertEquals(500, sequence.delay(2500));
        long second = sequence.begin(3000);
        sequence.finish(second, true, 4000);
        assertEquals(0, sequence.delay(4000));
        assertTrue(sequence.begin(4000) > second);
    }

    @Test public void stoppingRetainsTheAcceptedShotUntilItsCompletion() {
        IntervalCaptureSequence sequence = new IntervalCaptureSequence();
        sequence.start(10, 1000, 0);
        long ticket = sequence.begin(0);
        sequence.stop();
        assertFalse(sequence.active());
        assertTrue(sequence.busy());
        assertEquals(0, sequence.begin(10_000));
        assertThrows(IllegalStateException.class, () -> sequence.start(2, 1000, 100));
        assertTrue(sequence.finish(ticket, true, 500));
        assertFalse(sequence.busy());
        sequence.start(2, 1000, 1000);
        long newer = sequence.begin(1000);
        assertFalse(sequence.finish(ticket, false, 1100));
        assertTrue(sequence.pending());
        assertTrue(newer > ticket);
    }

    @Test public void delayedDispatchCannotCompressTheNextStartToStartInterval() {
        IntervalCaptureSequence sequence = new IntervalCaptureSequence();
        sequence.start(3, 1000, 0);
        long first = sequence.begin(999);
        sequence.finish(first, true, 1000);
        assertEquals(1000, sequence.delay(1000));
        assertEquals(0, sequence.begin(1999));
        assertTrue(sequence.begin(2000) > first);
    }

    @Test public void backwardsCompletionClockDoesNotReleaseTheAcceptedTicket() {
        IntervalCaptureSequence sequence = new IntervalCaptureSequence();
        sequence.start(2, 1000, 100);
        long ticket = sequence.begin(100);
        assertThrows(IllegalArgumentException.class, () -> sequence.finish(ticket, true, 99));
        assertTrue(sequence.pending());
        assertEquals(0, sequence.state().completed());
        assertTrue(sequence.finish(ticket, true, 200));
    }

    @Test public void failureAndStaleOrDuplicateCompletionCannotScheduleAnotherShot() {
        IntervalCaptureSequence sequence = new IntervalCaptureSequence();
        sequence.start(2, 1000, 0);
        long ticket = sequence.begin(0);
        assertFalse(sequence.finish(ticket + 1, true, 100));
        assertTrue(sequence.finish(ticket, false, 100));
        assertFalse(sequence.finish(ticket, true, 100));
        assertFalse(sequence.busy());
        assertEquals(0, sequence.state().completed());
    }

    @Test public void stoppingWhileWaitingNeedsNoSyntheticShotCompletion() {
        IntervalCaptureSequence sequence = new IntervalCaptureSequence();
        sequence.start(2, 1000, 0);
        sequence.finish(sequence.begin(0), true, 100);
        sequence.stop();
        assertFalse(sequence.busy());
        assertEquals(0, sequence.begin(1000));
    }

    @Test public void invalidCountsIntervalsAndClockCannotActivateTheSequence() {
        IntervalCaptureSequence sequence = new IntervalCaptureSequence();
        for (int count : new int[]{-1, 0, 1, 301})
            assertThrows(IllegalArgumentException.class, () -> sequence.start(count, 1000, 0));
        for (long interval : new long[]{-1, 0, 999, 300_001, Long.MAX_VALUE})
            assertThrows(IllegalArgumentException.class, () -> sequence.start(2, interval, 0));
        assertThrows(IllegalArgumentException.class, () -> sequence.start(2, 1000, -1));
        assertThrows(IllegalArgumentException.class, () -> sequence.start(2, 1000, Long.MAX_VALUE));
        assertFalse(sequence.busy());
    }

    @Test public void processLeaseSurvivesStopUntilTheAcceptedShotActuallyRetires() {
        IntervalCaptureSequence first = new IntervalCaptureSequence();
        IntervalCaptureSequence replacement = new IntervalCaptureSequence();
        long ticket = 0;
        try {
            assertThrows(IllegalStateException.class, first::acquireProcess);
            first.start(2, 1000, 0);
            assertTrue(first.acquireProcess());
            ticket = first.begin(0);
            first.stop();
            replacement.start(2, 1000, 0);
            assertFalse(replacement.acquireProcess());
            assertTrue(replacement.anotherProcessOwner());
            assertEquals(first.state(), replacement.processState());
            assertFalse(first.finish(ticket + 1, true, 10));
            assertTrue(IntervalCaptureSequence.processBusy());
            assertTrue(first.finish(ticket, true, 10));
            assertFalse(IntervalCaptureSequence.processBusy());
            assertTrue(replacement.acquireProcess());
        } finally {
            first.stop();
            first.finish(ticket, false, Long.MAX_VALUE);
            replacement.stop();
        }
        assertFalse(IntervalCaptureSequence.processBusy());
    }

    @Test public void processLeaseReleasesOnNormalFiniteCompletionAndFailure() {
        for (boolean lastSaved : new boolean[]{true, false}) {
            IntervalCaptureSequence sequence = new IntervalCaptureSequence();
            long ticket = 0;
            try {
                sequence.start(2, 1000, 0);
                assertTrue(sequence.acquireProcess());
                ticket = sequence.begin(0);
                assertTrue(sequence.finish(ticket, true, 10));
                assertTrue(IntervalCaptureSequence.processBusy());
                ticket = sequence.begin(1000);
                assertTrue(sequence.finish(ticket, lastSaved, 1010));
                assertFalse(sequence.busy());
                assertFalse(IntervalCaptureSequence.processBusy());
                assertEquals(lastSaved ? 2 : 1, sequence.state().completed());
            } finally {
                sequence.stop();
                sequence.finish(ticket, false, Long.MAX_VALUE);
            }
        }
    }

    @Test public void stillTakenBeforeAnIntervalIsProcessedAfterItInsteadOfLost() throws Exception {
        IntervalCaptureSequence sequence = new IntervalCaptureSequence();
        sequence.start(2, 1000, 0);
        assertTrue(sequence.acquireProcess());
        Thread still = new Thread(() -> {
            IntervalCaptureSequence.beginRawProcessing(false);
            IntervalCaptureSequence.endRawProcessing();
        });
        try {
            still.start();
            still.join(200);
            assertTrue(still.isAlive());
            IntervalCaptureSequence.beginRawProcessing(true);
            IntervalCaptureSequence.endRawProcessing();
            still.join(100);
            assertTrue(still.isAlive());
        } finally {
            sequence.stop();
        }
        still.join(5000);
        assertFalse(still.isAlive());
        assertFalse(IntervalCaptureSequence.rawProcessingBusy());
    }

    @Test public void aQueuedStillDoesNotWaitForeverForAnIntervalCapture() {
        long usual = IntervalCaptureSequence.ownerWaitMillis;
        IntervalCaptureSequence.ownerWaitMillis = 20;
        IntervalCaptureSequence sequence = new IntervalCaptureSequence();
        try {
            sequence.startOneShot(0);
            assertTrue(sequence.acquireProcess());
            IntervalCaptureSequence.beginRawProcessing(false);
            IntervalCaptureSequence.endRawProcessing();
        } finally {
            sequence.stop();
            IntervalCaptureSequence.ownerWaitMillis = usual;
        }
    }
}
