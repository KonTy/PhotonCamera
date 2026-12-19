package com.particlesdevs.photoncamera.capture;

import org.junit.After;
import org.junit.Test;

import java.lang.reflect.Field;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class RawCaptureOwnerTest {
    @After public void clearFixtureOwner() throws Exception {
        Field field = RawCaptureOwner.class.getDeclaredField("current");
        field.setAccessible(true);
        RawCaptureOwner owner = (RawCaptureOwner) field.get(null);
        if (owner != null && owner.state() != RawCaptureOwner.State.FAILED) {
            owner.retire();
            awaitRetired(owner);
        }
        field.set(null, null);
    }

    @Test public void abortedPreparationAndOldRetirementCannotReleaseTheNextOwner() {
        RawCaptureOwner old = RawCaptureOwner.acquire(error -> fail(error.toString()));
        assertNotNull(old);
        old.retire();
        assertEquals(RawCaptureOwner.State.RETIRED, old.state());
        RawCaptureOwner next = RawCaptureOwner.acquire(error -> fail(error.toString()));
        assertNotNull(next);
        old.retire();
        assertTrue(RawCaptureOwner.busy());
        assertFalse(old.bind(new Object(), () -> fail("retired owner rebound")));
        assertFalse(old.start(() -> fail("retired owner started")));
        next.retire();
        assertFalse(RawCaptureOwner.busy());
    }

    @Test public void pauseDuringStartDrainsOffCallerAndHoldsReaderUntilActualFinish() throws Exception {
        RawCaptureOwner owner = RawCaptureOwner.acquire(error -> fail(error.toString()));
        Object reader = new Object();
        CountDownLatch starting = new CountDownLatch(1), allowStart = new CountDownLatch(1);
        CountDownLatch draining = new CountDownLatch(1), allowDrain = new CountDownLatch(1);
        AtomicBoolean closed = new AtomicBoolean(), admitted = new AtomicBoolean(true);
        Thread caller = Thread.currentThread();
        assertTrue(owner.bind(reader, () -> {
            assertNotSame(caller, Thread.currentThread());
            draining.countDown();
            await(allowDrain);
        }));
        Thread start = new Thread(() -> admitted.set(owner.start(() -> {
            starting.countDown();
            await(allowStart);
        })));
        start.start();
        assertTrue(starting.await(5, TimeUnit.SECONDS));
        owner.retire();
        assertEquals(RawCaptureOwner.State.DRAINING, owner.state());
        assertTrue(owner.deferReaderClose(reader, () -> closed.set(true)));
        assertNull(RawCaptureOwner.acquire(error -> fail("borrowed unretired owner")));
        assertFalse(closed.get());
        allowStart.countDown();
        start.join(5000);
        assertFalse(start.isAlive());
        assertFalse(admitted.get());
        assertTrue(draining.await(5, TimeUnit.SECONDS));
        assertFalse(closed.get());
        assertTrue(RawCaptureOwner.busy());
        allowDrain.countDown();
        awaitRetired(owner);
        assertTrue(closed.get());
        assertFalse(RawCaptureOwner.busy());
    }

    @Test public void partialStartFailureStillRunsTheBoundGracefulEndExactlyOnce() {
        RawCaptureOwner owner = RawCaptureOwner.acquire(error -> fail(error.toString()));
        AtomicInteger ends = new AtomicInteger();
        assertTrue(owner.bind(new Object(), ends::incrementAndGet));
        try {
            owner.start(() -> { throw new IllegalStateException("partial start"); });
            fail("start should fail");
        } catch (IllegalStateException expected) {
            assertEquals("partial start", expected.getMessage());
        }
        awaitRetired(owner);
        owner.retire();
        assertEquals(1, ends.get());
        assertFalse(RawCaptureOwner.busy());
    }

    @Test public void unavailableNativeStartStillRunsGracefulRetirement() {
        RawCaptureOwner owner = RawCaptureOwner.acquire(error -> fail(error.toString()));
        AtomicInteger ends = new AtomicInteger();
        assertTrue(owner.bind(new Object(), ends::incrementAndGet));
        try {
            owner.start(() -> { throw new UnsatisfiedLinkError("fixture unavailable native backend"); });
            fail("unavailable native backend must reject start");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getCause() instanceof UnsatisfiedLinkError);
        }
        awaitRetired(owner);
        assertEquals(1, ends.get());
        assertFalse(RawCaptureOwner.busy());
    }

    @Test public void unavailableNativeDrainRetainsFailedProcessOwnership() throws Exception {
        CountDownLatch failed = new CountDownLatch(1);
        RawCaptureOwner owner = RawCaptureOwner.acquire(error -> {
            assertTrue(error.getCause() instanceof UnsatisfiedLinkError);
            failed.countDown();
        });
        assertTrue(owner.bind(new Object(), () -> { throw new UnsatisfiedLinkError("fixture native drain failure"); }));
        owner.retire();
        assertTrue(failed.await(5, TimeUnit.SECONDS));
        assertEquals(RawCaptureOwner.State.FAILED, owner.state());
        assertTrue(RawCaptureOwner.busy());
    }

    @Test public void actualAsyncPreparationIsSingleAdmissionAndPauseCannotPublishItsLateSuccess() throws Exception {
        RawCaptureOwner owner = RawCaptureOwner.acquire(error -> fail(error.toString()));
        CountDownLatch preparing = new CountDownLatch(1), finishPreparation = new CountDownLatch(1);
        AtomicInteger starts = new AtomicInteger(), ends = new AtomicInteger(), admissions = new AtomicInteger();
        assertTrue(owner.bind(new Object(), ends::incrementAndGet));
        owner.startAsync(() -> {
            starts.incrementAndGet();
            preparing.countDown();
            await(finishPreparation);
        }, admissions::incrementAndGet, error -> fail(error.toString()));
        try {
            assertTrue(preparing.await(5, TimeUnit.SECONDS));
            owner.startAsync(starts::incrementAndGet, admissions::incrementAndGet, error -> fail(error.toString()));
            owner.retire();
            assertEquals(RawCaptureOwner.State.DRAINING, owner.state());
            assertNull(RawCaptureOwner.acquire(error -> fail("borrowed preparing owner")));
        } finally {
            finishPreparation.countDown();
        }
        awaitRetired(owner);
        assertEquals(1, starts.get());
        assertEquals(1, ends.get());
        assertEquals(0, admissions.get());
    }

    @Test public void failedDrainNeverClaimsIdleClosesReaderOrLendsItsOwner() throws Exception {
        CountDownLatch failure = new CountDownLatch(1);
        RawCaptureOwner owner = RawCaptureOwner.acquire(error -> failure.countDown());
        Object reader = new Object();
        AtomicBoolean closed = new AtomicBoolean();
        assertTrue(owner.bind(reader, () -> { throw new IllegalStateException("writer unresolved"); }));
        assertTrue(owner.deferReaderClose(reader, () -> closed.set(true)));
        owner.retire();
        assertTrue(failure.await(5, TimeUnit.SECONDS));
        assertEquals(RawCaptureOwner.State.FAILED, owner.state());
        assertTrue(RawCaptureOwner.busy());
        assertFalse(closed.get());
        assertNull(RawCaptureOwner.acquire(error -> fail("failed owner reused")));
    }

    static void awaitRetired(RawCaptureOwner owner) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (owner.state() != RawCaptureOwner.State.RETIRED && System.nanoTime() < deadline) Thread.yield();
        assertEquals(RawCaptureOwner.State.RETIRED, owner.state());
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS));
        } catch (InterruptedException error) {
            throw new AssertionError(error);
        }
    }
}
