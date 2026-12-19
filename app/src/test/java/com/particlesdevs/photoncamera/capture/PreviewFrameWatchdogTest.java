package com.particlesdevs.photoncamera.capture;

import android.os.Handler;

import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

public class PreviewFrameWatchdogTest {
    private Handler handler;
    private PreviewFrameWatchdog watchdog;

    @Before public void setUp() {
        handler = mock(Handler.class);
        when(handler.postDelayed(any(Runnable.class), anyLong())).thenReturn(true);
        watchdog = new PreviewFrameWatchdog();
    }

    @Test public void configuredSessionWithoutFrameTimesOutExactlyOnce() {
        AtomicInteger timeouts = new AtomicInteger();
        ArgumentCaptor<Runnable> deadline = ArgumentCaptor.forClass(Runnable.class);

        watchdog.arm(handler, 4000L, timeouts::incrementAndGet);
        verify(handler).postDelayed(deadline.capture(), anyLong());
        deadline.getValue().run();
        deadline.getValue().run();

        assertEquals(1, timeouts.get());
        assertFalse(watchdog.active());
    }

    @Test public void firstOwnedFrameDisarmsDeadline() {
        ArgumentCaptor<Runnable> deadline = ArgumentCaptor.forClass(Runnable.class);
        AtomicInteger timeouts = new AtomicInteger();

        watchdog.arm(handler, 4000L, timeouts::incrementAndGet);
        verify(handler).postDelayed(deadline.capture(), anyLong());
        watchdog.frameObserved();
        deadline.getValue().run();

        verify(handler).removeCallbacks(deadline.getValue());
        assertEquals(0, timeouts.get());
        assertFalse(watchdog.active());
    }

    @Test public void replacingOpenMakesPreviousDeadlineStale() {
        ArgumentCaptor<Runnable> deadlines =
                ArgumentCaptor.forClass(Runnable.class);
        AtomicInteger timeouts = new AtomicInteger();

        watchdog.arm(handler, 4000L, timeouts::incrementAndGet);
        watchdog.arm(handler, 4000L, timeouts::incrementAndGet);
        verify(handler, times(2)).postDelayed(
                deadlines.capture(), anyLong());
        deadlines.getAllValues().get(0).run();
        assertEquals(0, timeouts.get());
        deadlines.getAllValues().get(1).run();
        assertEquals(1, timeouts.get());
    }

    @Test public void teardownCancelsPendingDeadline() {
        ArgumentCaptor<Runnable> deadline = ArgumentCaptor.forClass(Runnable.class);
        AtomicInteger timeouts = new AtomicInteger();

        watchdog.arm(handler, 4000L, timeouts::incrementAndGet);
        verify(handler).postDelayed(deadline.capture(), anyLong());
        watchdog.cancel();
        deadline.getValue().run();

        assertEquals(0, timeouts.get());
        verify(handler).removeCallbacks(deadline.getValue());
        assertFalse(watchdog.active());
    }

    @Test public void rapidModeOrRouteChangeKeepsOnlyLatestDeadline() {
        ArgumentCaptor<Runnable> deadlines =
                ArgumentCaptor.forClass(Runnable.class);
        AtomicInteger timeouts = new AtomicInteger();

        for (int index = 0; index < 4; index++) {
            watchdog.arm(handler, 4000L, timeouts::incrementAndGet);
        }
        verify(handler, times(4)).postDelayed(
                deadlines.capture(), anyLong());
        for (int index = 0; index < 3; index++) {
            deadlines.getAllValues().get(index).run();
        }
        assertEquals(0, timeouts.get());
        assertTrue(watchdog.active());
        deadlines.getAllValues().get(3).run();
        assertEquals(1, timeouts.get());
    }
}
