package com.particlesdevs.photoncamera.capture;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicInteger;

public class ReaderHoldTest {
    private final AtomicInteger closes = new AtomicInteger();
    private final ReaderHold hold = new ReaderHold(closes::incrementAndGet);

    @Test public void closesAtOnceWhenNobodyReads() {
        hold.close();
        hold.close();
        assertEquals(1, closes.get());
    }

    @Test public void waitsForTheLastImage() {
        hold.retain();
        hold.retain();
        hold.close();
        hold.release();
        assertEquals(0, closes.get());
        hold.release();
        assertEquals(1, closes.get());
    }

    @Test public void finishedImagesDoNotCloseAReaderInUse() {
        hold.retain();
        hold.release();
        assertEquals(0, closes.get());
    }
}
