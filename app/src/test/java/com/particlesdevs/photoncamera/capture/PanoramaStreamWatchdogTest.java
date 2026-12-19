package com.particlesdevs.photoncamera.capture;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class PanoramaStreamWatchdogTest {
    @Test public void silentStreamFallsBackAfterTheGrace() {
        PanoramaStreamWatchdog watchdog = new PanoramaStreamWatchdog();
        watchdog.missed(1_000L);
        watchdog.missed(1_200L);
        assertFalse(watchdog.useScreenCopy());
        watchdog.missed(1_300L);
        assertTrue(watchdog.useScreenCopy());
        watchdog.delivered();
        assertTrue("the sweep stays on the screen copy once it fell back", watchdog.useScreenCopy());
        watchdog.reset();
        assertFalse(watchdog.useScreenCopy());
    }

    @Test public void aDeliveredFrameRestartsTheWait() {
        PanoramaStreamWatchdog watchdog = new PanoramaStreamWatchdog();
        watchdog.missed(1_000L);
        watchdog.missed(1_250L);
        watchdog.delivered();
        watchdog.missed(1_400L);
        watchdog.missed(1_650L);
        assertFalse(watchdog.useScreenCopy());
        watchdog.missed(1_700L);
        assertTrue(watchdog.useScreenCopy());
    }
}
