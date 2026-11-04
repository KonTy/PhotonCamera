package com.particlesdevs.photoncamera.util;

import android.os.SystemClock;

import com.particlesdevs.photoncamera.BuildConfig;

import org.junit.Test;
import org.mockito.MockedStatic;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class CameraStartupTimingTest {
    @Test public void milestonesAreNumericDeduplicatedAndDefaultOff() {
        List<String> records = new ArrayList<>();
        try (MockedStatic<android.util.Log> log = mockStatic(android.util.Log.class);
             MockedStatic<SystemClock> clock = mockStatic(SystemClock.class)) {
            clock.when(SystemClock::elapsedRealtimeNanos).thenReturn(123456L);
            log.when(() -> android.util.Log.i(eq("PhotonStartup"), anyString()))
                    .thenAnswer(call -> { records.add(call.getArgument(1)); return 0; });
            CameraStartupTiming timing = new CameraStartupTiming();
            timing.begin();
            timing.mark(CameraStartupTiming.OPENED);
            timing.mark(CameraStartupTiming.OPENED);
            timing.end();
            timing.mark(CameraStartupTiming.SHARP_DRAW_SUBMITTED);
            assertEquals(BuildConfig.CAMERA_STARTUP_TIMING ? 3 : 0, records.size());
            for (String record : records) {
                assertTrue(record.matches("run=[1-9][0-9]* phase=[0-9]+ ns=123456"));
            }
            assertEquals(0, timing.currentRun());
        }
    }

    @Test public void oldResumeCannotPublishIntoNewResume() {
        List<String> records = new ArrayList<>();
        try (MockedStatic<android.util.Log> log = mockStatic(android.util.Log.class)) {
            log.when(() -> android.util.Log.i(eq("PhotonStartup"), anyString()))
                    .thenAnswer(call -> { records.add(call.getArgument(1)); return 0; });
            CameraStartupTiming timing = new CameraStartupTiming();
            timing.begin();
            long oldRun = timing.currentRun();
            timing.end();
            timing.begin();
            long newRun = timing.currentRun();
            timing.mark(oldRun, CameraStartupTiming.TEXTURE_ACQUIRED);
            timing.mark(newRun, CameraStartupTiming.TEXTURE_ACQUIRED);
            assertEquals(BuildConfig.CAMERA_STARTUP_TIMING ? 4 : 0, records.size());
            if (BuildConfig.CAMERA_STARTUP_TIMING) {
                assertNotEquals(oldRun, newRun);
                assertTrue(records.get(3).startsWith("run=" + newRun + " phase=9 "));
            }
        }

    }

    @Test public void prerequisiteSnapshotsAreNumericBoundedAndRetiredWithResume() {
        List<String> records = new ArrayList<>();
        try (MockedStatic<android.util.Log> log = mockStatic(android.util.Log.class)) {
            log.when(() -> android.util.Log.i(eq("PhotonStartup"), anyString()))
                    .thenAnswer(call -> { records.add(call.getArgument(1)); return 0; });
            CameraStartupTiming timing = new CameraStartupTiming();
            timing.begin();
            long run = timing.currentRun();
            timing.recordGuard(run, 55, -1, 5);
            timing.recordGuard(run, 55, -1, 5);
            for (int i = 0; i < 12; i++) timing.recordGuard(run, i, -1, 5);
            timing.end();
            timing.recordGuard(run, 63, 0, 5);
            long guards = records.stream().filter(s -> s.contains(" guard=")).count();
            assertEquals(BuildConfig.CAMERA_STARTUP_TIMING ? 8 : 0, guards);
            assertTrue(records.stream().filter(s -> s.contains(" guard="))
                    .allMatch(s -> s.matches("run=[1-9][0-9]* guard=[1-8] mask=[0-9]+ state=-1 mode=5 ns=[0-9]+")));
        }
    }

    @Test public void requestRecordsAreNumericBoundedDeduplicatedAndEpochOwned() {
        List<String> records = new ArrayList<>();
        try (MockedStatic<android.util.Log> log = mockStatic(android.util.Log.class);
             MockedStatic<SystemClock> clock = mockStatic(SystemClock.class)) {
            clock.when(SystemClock::elapsedRealtimeNanos).thenReturn(123456L);
            log.when(() -> android.util.Log.i(eq("PhotonStartup"), anyString()))
                    .thenAnswer(call -> { records.add(call.getArgument(1)); return 0; });
            CameraStartupTiming timing = new CameraStartupTiming();
            timing.begin();
            long run = timing.currentRun();
            for (int i = 0; i < 5; i++) {
                timing.recordRequest(run, CameraRequestTiming.RESULT_ENTER, 3, run, 2, 2,
                        1, 2, 7, 8, 55, 5);
            }
            assertEquals(BuildConfig.CAMERA_STARTUP_TIMING ? 1 : 0,
                    records.stream().filter(s -> s.contains(" request=")).count());
            for (int i = 0; i < 100; i++) {
                timing.recordRequest(run, CameraRequestTiming.PUBLISHED, 3, run, 2, 2,
                        i, i, -1, 8, 63, 0);
            }
            timing.end();
            timing.recordRequest(run, CameraRequestTiming.PUBLISHED, 4, run, 2, 3,
                    9, 9, -1, 8, 0, 0);
            assertEquals(BuildConfig.CAMERA_STARTUP_TIMING ? 64 : 0,
                    records.stream().filter(s -> s.contains(" request=")).count());
            assertTrue(records.stream().filter(s -> s.contains(" request=")).allMatch(s -> s.matches(
                    "run=[1-9][0-9]* request=[0-9]+ event=[0-9]+ reason=[0-9]+ source_run=[0-9]+"
                            + " source_open=-?[0-9]+ active_open=[0-9]+ revision=[0-9]+ current_revision=[0-9]+"
                            + " sequence=-?[0-9]+ latest_sequence=-?[0-9]+ gate=[0-9]+ state=-?[0-9]+ ns=123456")));
            timing.begin();
            long next = timing.currentRun();
            timing.recordRequest(run, CameraRequestTiming.PUBLISHED, 0, 0, -1, 3, 0, 0, -1, -1, 0, 5);
            timing.recordRequest(next, CameraRequestTiming.PUBLISHED, 0, 0, -1, 3, 0, 0, -1, -1, 0, 5);
            assertEquals(BuildConfig.CAMERA_STARTUP_TIMING ? 65 : 0,
                    records.stream().filter(s -> s.contains(" request=")).count());
        }
    }
}
