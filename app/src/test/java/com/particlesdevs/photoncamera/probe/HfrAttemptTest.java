package com.particlesdevs.photoncamera.probe;

import static org.junit.Assert.*;

import java.util.List;
import org.junit.Test;

public class HfrAttemptTest {
    @Test public void startsWithAppLayoutAndEndsWithoutHints() {
        List<HfrAttempt> p = HfrAttempt.plan();
        assertEquals(3, p.size());
        assertTrue(p.get(0).withPreview && p.get(0).rateHints);
        assertFalse(p.get(1).withPreview);
        assertFalse(p.get(2).rateHints);
    }
}
