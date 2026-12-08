package com.particlesdevs.photoncamera.ui.camera;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class PendingSelectionTest {
    private static final class Env implements PendingSelection.Env<String> {
        boolean idle, recording;
        final List<String> applied = new ArrayList<>();
        final List<Boolean> failures = new ArrayList<>();
        public boolean idle() { return idle; }
        public boolean recording() { return recording; }
        public void apply(String f, String v) { applied.add(f + "=" + v); }
        public void failed(boolean r) { failures.add(r); }
    }

    @Test public void latestRequestWinsAndAppliesOnceWhenIdle() {
        PendingSelection<String> p = new PendingSelection<>();
        Env e = new Env();
        p.queue("RES", "7680x4320");
        p.queue("RES", "3840x2160");
        assertTrue(p.poll(e));
        e.idle = true;
        assertFalse(p.poll(e));
        assertEquals(List.of("RES=3840x2160"), e.applied);
        assertFalse(p.poll(e));
        assertEquals(1, e.applied.size());
    }

    @Test public void recordingFailsImmediatelyWithoutApplying() {
        PendingSelection<String> p = new PendingSelection<>();
        Env e = new Env();
        e.recording = true;
        p.queue("FPS", "60");
        assertFalse(p.poll(e));
        assertEquals(List.of(true), e.failures);
        assertTrue(e.applied.isEmpty());
    }

    @Test public void givesUpAfterTimeout() {
        PendingSelection<String> p = new PendingSelection<>();
        Env e = new Env();
        p.queue("FPS", "60");
        int polls = 0;
        while (p.poll(e)) polls++;
        assertEquals(PendingSelection.MAX_TRIES, polls);
        assertEquals(List.of(false), e.failures);
    }
}
