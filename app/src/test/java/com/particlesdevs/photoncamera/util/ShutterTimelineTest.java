package com.particlesdevs.photoncamera.util;

import static org.junit.Assert.*;

import org.junit.Test;

public class ShutterTimelineTest {
    @Test public void reportsStagesWithDeltas() {
        ShutterTimeline t = new ShutterTimeline();
        t.begin(1000);
        t.mark("captured", 1100);
        t.mark("captured", 1500);
        assertEquals("captured=100ms saved=400ms(+300)", t.finish("saved", 1400));
    }

    @Test public void ignoredWithoutShutter() {
        ShutterTimeline t = new ShutterTimeline();
        t.mark("captured", 5);
        assertNull(t.finish("saved", 9));
    }
}
