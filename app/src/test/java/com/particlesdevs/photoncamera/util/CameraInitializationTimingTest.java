package com.particlesdevs.photoncamera.util;

import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.os.Trace;

import com.particlesdevs.photoncamera.BuildConfig;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.io.IOException;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class CameraInitializationTimingTest {
    @Before @After public void resetFixture() throws ReflectiveOperationException {
        for (String name : new String[]{"boundaryCount", "lastCompletedBoundary",
                "lastCompletedPhase", "lastCompletedTid"}) {
            Field field = CameraBootTiming.class.getDeclaredField(name);
            field.setAccessible(true);
            field.setInt(null, 0);
        }
        Field field = CameraBootTiming.class.getDeclaredField("currentBoundary");
        field.setAccessible(true);
        ((ThreadLocal<?>) field.get(null)).remove();
    }

    @Test public void disabledGateReturnsOriginalRunnableWithoutAndroidCalls() {
        if (BuildConfig.CAMERA_STARTUP_TIMING) return;
        Runnable task = mock(Runnable.class);
        try (MockedStatic<SystemClock> clock = mockStatic(SystemClock.class);
             MockedStatic<android.util.Log> log = mockStatic(android.util.Log.class);
             MockedStatic<Trace> trace = mockStatic(Trace.class)) {
            assertSame(task, CameraBootTiming.asyncBoundary(CameraBootTiming.CAMERA_OPEN_WORK, task));
            try (CameraBootTiming.Boundary boundary =
                         CameraBootTiming.beginBoundary(CameraBootTiming.CAMERA_OPEN_API)) {
                boundary.complete();
            }
            clock.verifyNoInteractions();
            log.verifyNoInteractions();
            trace.verifyNoInteractions();
        }
    }

    @Test public void asyncExceptionKeepsExactThrowableAndCauseWithoutLoggingMessage() {
        RuntimeException cause = new IllegalArgumentException("synthetic private cause");
        RuntimeException original = new IllegalStateException("synthetic private message", cause);
        List<String> records = new ArrayList<>();
        try (MockedStatic<android.util.Log> log = mockStatic(android.util.Log.class);
             MockedStatic<SystemClock> clock = mockStatic(SystemClock.class);
             MockedStatic<Trace> trace = mockStatic(Trace.class);
             MockedStatic<Process> process = mockStatic(Process.class);
             MockedStatic<Looper> loopers = mockStatic(Looper.class)) {
            log.when(() -> android.util.Log.i(eq("PhotonStartup"), anyString()))
                    .thenAnswer(call -> { records.add(call.getArgument(1)); return 0; });
            Runnable wrapped = CameraBootTiming.asyncBoundary(CameraBootTiming.PREVIEW_UI_TRANSFORM,
                    7, () -> { throw original; });
            assertSame(original, assertThrows(IllegalStateException.class, wrapped::run));
            assertSame(cause, original.getCause());
            assertEquals(BuildConfig.CAMERA_STARTUP_TIMING ? 3 : 0, records.size());
            if (BuildConfig.CAMERA_STARTUP_TIMING) {
                assertTrue(records.get(2).contains("boundary_event=3 owner=7"));
                assertTrue(records.get(2).contains(" main=0 "));
            }
            for (String record : records) assertFalse(record.contains("synthetic private"));
        }
    }

    @Test public void checkedExceptionAndErrorAreNotWrappedOrSwallowed() {
        IOException checked = new IOException("synthetic");
        Error error = new UnsatisfiedLinkError("synthetic");
        try (MockedStatic<android.util.Log> log = mockStatic(android.util.Log.class);
             MockedStatic<SystemClock> clock = mockStatic(SystemClock.class);
             MockedStatic<Trace> trace = mockStatic(Trace.class);
             MockedStatic<Process> process = mockStatic(Process.class);
             MockedStatic<Looper> loopers = mockStatic(Looper.class)) {
            assertSame(checked, assertThrows(IOException.class, () -> {
                try (CameraBootTiming.Boundary boundary =
                             CameraBootTiming.beginBoundary(CameraBootTiming.CAMERA_OPEN_API)) {
                    throw checked;
                }
            }));
            assertSame(error, assertThrows(UnsatisfiedLinkError.class,
                    () -> CameraBootTiming.asyncBoundary(CameraBootTiming.FLOW_LIBRARY_LOAD,
                            () -> { throw error; }).run()));
        }
    }

    @Test public void queueExecutionWallCpuAndMainThreadAreSeparateNumericEvidence() {
        AtomicLong ns = new AtomicLong(100);
        AtomicLong cpu = new AtomicLong(20);
        List<String> records = new ArrayList<>();
        Looper main = mock(Looper.class);
        try (MockedStatic<android.util.Log> log = mockStatic(android.util.Log.class);
             MockedStatic<SystemClock> clock = mockStatic(SystemClock.class);
             MockedStatic<Trace> trace = mockStatic(Trace.class);
             MockedStatic<Process> process = mockStatic(Process.class);
             MockedStatic<Looper> loopers = mockStatic(Looper.class)) {
            clock.when(SystemClock::elapsedRealtimeNanos).thenAnswer(call -> ns.get());
            clock.when(SystemClock::currentThreadTimeMillis).thenAnswer(call -> cpu.get());
            process.when(Process::myTid).thenReturn(41);
            loopers.when(Looper::getMainLooper).thenReturn(main);
            loopers.when(Looper::myLooper).thenReturn(main);
            log.when(() -> android.util.Log.i(eq("PhotonStartup"), anyString()))
                    .thenAnswer(call -> { records.add(call.getArgument(1)); return 0; });
            Runnable wrapped = CameraBootTiming.asyncBoundary(CameraBootTiming.PREVIEW_UI_TRANSFORM,
                    () -> { ns.set(160); cpu.set(22); });
            ns.set(130);
            wrapped.run();
            assertEquals(BuildConfig.CAMERA_STARTUP_TIMING ? 3 : 0, records.size());
            if (BuildConfig.CAMERA_STARTUP_TIMING) {
                assertTrue(records.get(2).contains("queue_ns=30 wall_ns=30 cpu_ms=2"));
                assertTrue(records.get(2).contains(" tid=41 main=1 "));
                trace.verify(() -> Trace.beginSection("PhotonInit.105"));
                trace.verify(Trace::endSection);
            }
        }
    }

    @Test public void nestedCompletionAndParentAreRetainedWithoutExceptionReclassification() {
        List<String> records = new ArrayList<>();
        try (MockedStatic<android.util.Log> log = mockStatic(android.util.Log.class);
             MockedStatic<SystemClock> clock = mockStatic(SystemClock.class);
             MockedStatic<Trace> trace = mockStatic(Trace.class);
             MockedStatic<Process> process = mockStatic(Process.class);
             MockedStatic<Looper> loopers = mockStatic(Looper.class)) {
            log.when(() -> android.util.Log.i(eq("PhotonStartup"), anyString()))
                    .thenAnswer(call -> { records.add(call.getArgument(1)); return 0; });
            CameraBootTiming.asyncBoundary(CameraBootTiming.CAMERA_OPEN_WORK, () -> {
                try (CameraBootTiming.Boundary child =
                             CameraBootTiming.beginBoundary(CameraBootTiming.CAMERA_OUTPUT_SETUP)) {
                    child.complete();
                }
            }).run();
            if (BuildConfig.CAMERA_STARTUP_TIMING) {
                assertTrue(records.get(2).contains("parent=1 "));
                assertTrue(records.get(4).contains("last_boundary=2 last_phase=104"));
            } else assertTrue(records.isEmpty());
        }
    }

    @Test public void finiteBudgetDoesNotSuppressOrRepeatOriginalWork() {
        AtomicInteger calls = new AtomicInteger();
        List<String> records = new ArrayList<>();
        Runnable task = calls::incrementAndGet;
        try (MockedStatic<android.util.Log> log = mockStatic(android.util.Log.class);
             MockedStatic<SystemClock> clock = mockStatic(SystemClock.class);
             MockedStatic<Trace> trace = mockStatic(Trace.class);
             MockedStatic<Process> process = mockStatic(Process.class);
             MockedStatic<Looper> loopers = mockStatic(Looper.class)) {
            log.when(() -> android.util.Log.i(eq("PhotonStartup"), anyString()))
                    .thenAnswer(call -> { records.add(call.getArgument(1)); return 0; });
            for (int i = 0; i < 80; i++) {
                Runnable wrapped = CameraBootTiming.asyncBoundary(CameraBootTiming.CAMERA_OPEN_WORK, task);
                if (!BuildConfig.CAMERA_STARTUP_TIMING || i >= 64) assertSame(task, wrapped);
                wrapped.run();
            }
            assertEquals(80, calls.get());
            assertEquals(BuildConfig.CAMERA_STARTUP_TIMING ? 192 : 0, records.size());
        }
    }

    @Test public void diagnosticCloseFailureCannotReplaceOriginalThrowable() {
        if (!BuildConfig.CAMERA_STARTUP_TIMING) return;
        RuntimeException original = new IllegalStateException("synthetic original");
        RuntimeException diagnostic = new IllegalArgumentException("synthetic diagnostic");
        try (MockedStatic<android.util.Log> log = mockStatic(android.util.Log.class);
             MockedStatic<SystemClock> clock = mockStatic(SystemClock.class);
             MockedStatic<Trace> trace = mockStatic(Trace.class);
             MockedStatic<Process> process = mockStatic(Process.class);
             MockedStatic<Looper> loopers = mockStatic(Looper.class)) {
            log.when(() -> android.util.Log.i(eq("PhotonStartup"), anyString()))
                    .thenAnswer(call -> {
                        if (((String) call.getArgument(1)).contains("boundary_event=3 ")) throw diagnostic;
                        return 0;
                    });
            assertSame(original, assertThrows(IllegalStateException.class,
                    () -> CameraBootTiming.asyncBoundary(CameraBootTiming.CAMERA_OPEN_WORK,
                            () -> { throw original; }).run()));
            assertArrayEquals(new Throwable[]{diagnostic}, original.getSuppressed());
        }
    }

    @Test public void failedBoundaryStartRestoresScalarThreadContext() throws Exception {
        if (!BuildConfig.CAMERA_STARTUP_TIMING) return;
        RuntimeException diagnostic = new IllegalStateException("synthetic trace start failure");
        try (MockedStatic<android.util.Log> log = mockStatic(android.util.Log.class);
             MockedStatic<SystemClock> clock = mockStatic(SystemClock.class);
             MockedStatic<Trace> trace = mockStatic(Trace.class)) {
            trace.when(() -> Trace.beginSection("PhotonInit.108")).thenThrow(diagnostic);
            assertSame(diagnostic, assertThrows(IllegalStateException.class,
                    () -> CameraBootTiming.beginBoundary(CameraBootTiming.CAMERA_OPEN_API)));
            Field field = CameraBootTiming.class.getDeclaredField("currentBoundary");
            field.setAccessible(true);
            assertNull(((ThreadLocal<?>) field.get(null)).get());
            trace.verify(Trace::endSection, never());
        }
    }
}
