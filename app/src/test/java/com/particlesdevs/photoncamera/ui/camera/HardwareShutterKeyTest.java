package com.particlesdevs.photoncamera.ui.camera;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class HardwareShutterKeyTest {
    private static final class Fake implements HardwareShutterKey.Host {
        final List<String> calls = new ArrayList<>();
        boolean holdSupported = true;
        Runnable pending;

        @Override public void postDelayed(Runnable r, long delayMillis) { pending = r; }
        @Override public void remove(Runnable r) { pending = null; }
        @Override public void takeShot() { calls.add("shot"); }
        @Override public boolean startHold() {
            calls.add("hold");
            return holdSupported;
        }
        @Override public void endHold() { calls.add("end"); }
    }

    private final Fake fake = new Fake();
    private final HardwareShutterKey key = new HardwareShutterKey(fake);

    @Test
    public void shortPressShootsOnRelease() {
        key.onKey(true, 0, false);
        assertEquals(List.of(), fake.calls);
        key.onKey(false, 0, false);
        assertEquals(List.of("shot"), fake.calls);
    }

    @Test
    public void holdRecordsAndReleaseStops() {
        key.onKey(true, 0, false);
        fake.pending.run();
        key.onKey(true, 1, false);
        key.onKey(false, 0, false);
        assertEquals(List.of("hold", "end"), fake.calls);
    }

    @Test
    public void holdWithoutHoldActionStillShoots() {
        fake.holdSupported = false;
        key.onKey(true, 0, false);
        fake.pending.run();
        key.onKey(false, 0, false);
        assertEquals(List.of("hold", "shot"), fake.calls);
    }

    @Test
    public void canceledStrayAndPauseDoNotShoot() {
        key.onKey(false, 0, false);
        key.onKey(true, 0, false);
        key.onKey(false, 0, true);
        key.onKey(true, 0, false);
        key.reset();
        assertEquals(List.of(), fake.calls);
    }
}
