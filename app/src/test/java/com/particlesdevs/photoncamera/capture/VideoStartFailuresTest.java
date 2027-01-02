package com.particlesdevs.photoncamera.capture;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class VideoStartFailuresTest {
    @Test public void aFailureIsForgottenAfterAMinute() {
        VideoStartFailures failures = new VideoStartFailures();
        assertEquals(1, failures.add("a", 0));
        assertEquals(2, failures.add("a", 1000));
        assertEquals(2, failures.count("a", 1000 + VideoStartFailures.FORGET_MS));
        assertEquals(0, failures.count("a", 1001 + VideoStartFailures.FORGET_MS));
        assertEquals(1, failures.add("a", 1001 + VideoStartFailures.FORGET_MS));
    }
}
