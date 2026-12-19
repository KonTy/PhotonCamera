package com.particlesdevs.photoncamera.util;

import android.os.SystemClock;

import com.particlesdevs.photoncamera.BuildConfig;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class CameraBootTimingTest {
    @Before @After public void resetProcessFixture() throws Exception {
        Field seen = CameraBootTiming.class.getDeclaredField("seen");
        seen.setAccessible(true);
        seen.setInt(null, 0);
        Field seenMain = CameraBootTiming.class.getDeclaredField("seenMain");
        seenMain.setAccessible(true);
        seenMain.setInt(null, 0);
        Field seenView = CameraBootTiming.class.getDeclaredField("seenView");
        seenView.setAccessible(true);
        seenView.setInt(null, 0);
    }

    @Test public void bootLandmarksAreNumericBoundedAndDefaultOff() {
        List<String> records = new ArrayList<>();
        try (MockedStatic<android.util.Log> log = mockStatic(android.util.Log.class);
             MockedStatic<SystemClock> clock = mockStatic(SystemClock.class)) {
            clock.when(SystemClock::elapsedRealtimeNanos).thenReturn(123456L);
            log.when(() -> android.util.Log.i(eq("PhotonStartup"), anyString()))
                    .thenAnswer(call -> { records.add(call.getArgument(1)); return 0; });
            for (int repetition = 0; repetition < 3; repetition++) {
                for (int phase = 1; phase <= 12; phase++) CameraBootTiming.mark(phase);
            }
            assertEquals(BuildConfig.CAMERA_STARTUP_TIMING ? 12 : 0, records.size());
            for (int i = 0; i < records.size(); i++) {
                assertEquals("boot_phase=" + (i + 1) + " ns=123456", records.get(i));
            }
        }
    }

    @Test public void unsupportedPhasesAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> CameraBootTiming.mark(0));
        assertThrows(IllegalArgumentException.class, () -> CameraBootTiming.mark(13));
        assertThrows(IllegalArgumentException.class, () -> CameraBootTiming.markMain(0));
        assertThrows(IllegalArgumentException.class, () -> CameraBootTiming.markMain(20));
        assertThrows(IllegalArgumentException.class, () -> CameraBootTiming.markView(0));
        assertThrows(IllegalArgumentException.class, () -> CameraBootTiming.markView(10));
    }

    @Test public void mainLandmarksHaveAnIndependentNumericProcessBoundAndDefaultOff() {
        List<String> records = new ArrayList<>();
        try (MockedStatic<android.util.Log> log = mockStatic(android.util.Log.class);
             MockedStatic<SystemClock> clock = mockStatic(SystemClock.class)) {
            clock.when(SystemClock::elapsedRealtimeNanos).thenReturn(123456L);
            log.when(() -> android.util.Log.i(eq("PhotonStartup"), anyString()))
                    .thenAnswer(call -> { records.add(call.getArgument(1)); return 0; });
            CameraBootTiming.mark(1);
            for (int repetition = 0; repetition < 3; repetition++) {
                for (int phase = 1; phase <= 19; phase++) CameraBootTiming.markMain(phase);
            }
            assertEquals(BuildConfig.CAMERA_STARTUP_TIMING ? 20 : 0, records.size());
            if (BuildConfig.CAMERA_STARTUP_TIMING) {
                assertEquals("boot_phase=1 ns=123456", records.get(0));
                for (int i = 1; i < records.size(); i++) {
                    assertEquals("main_phase=" + i + " ns=123456", records.get(i));
                }
            }
        }
    }

    @Test public void viewLandmarksAreNumericIndependentlyBoundedAndDefaultOff() {
        List<String> records = new ArrayList<>();
        try (MockedStatic<android.util.Log> log = mockStatic(android.util.Log.class);
             MockedStatic<SystemClock> clock = mockStatic(SystemClock.class)) {
            clock.when(SystemClock::elapsedRealtimeNanos).thenReturn(123456L);
            log.when(() -> android.util.Log.i(eq("PhotonStartup"), anyString()))
                    .thenAnswer(call -> { records.add(call.getArgument(1)); return 0; });
            CameraBootTiming.mark(1);
            CameraBootTiming.markMain(1);
            for (int repetition = 0; repetition < 3; repetition++) {
                for (int phase = 1; phase <= 9; phase++) CameraBootTiming.markView(phase);
            }
            assertEquals(BuildConfig.CAMERA_STARTUP_TIMING ? 11 : 0, records.size());
            if (BuildConfig.CAMERA_STARTUP_TIMING) {
                assertEquals("boot_phase=1 ns=123456", records.get(0));
                assertEquals("main_phase=1 ns=123456", records.get(1));
                for (int i = 2; i < records.size(); i++) {
                    assertEquals("view_phase=" + (i - 1) + " ns=123456", records.get(i));
                }
            }
        }
    }
}
