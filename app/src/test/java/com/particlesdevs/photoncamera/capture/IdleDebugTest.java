package com.particlesdevs.photoncamera.capture;

import static org.junit.Assert.*;

import org.junit.After;
import org.junit.Test;

public class IdleDebugTest {
    @After public void reset() { IdleDebug.set("default"); }

    @Test public void variantsSetSessionFlags() {
        assertTrue(IdleDebug.set("noraw")); assertTrue(IdleDebug.noRaw()); assertFalse(IdleDebug.fps30());
        assertTrue(IdleDebug.set("FPS30")); assertFalse(IdleDebug.noRaw()); assertTrue(IdleDebug.fps30());
        assertTrue(IdleDebug.set("both")); assertTrue(IdleDebug.noRaw() && IdleDebug.fps30());
        assertTrue(IdleDebug.set("baseline")); assertFalse(IdleDebug.noRaw() || IdleDebug.fps30());
    }

    @Test public void productionDefaultDoesNotCapIdlePreview() {
        IdleDebug.set("default");
        assertFalse(IdleDebug.fps30());
        assertEquals(0, IdleDebug.idleCapFps(true, false, 3));
    }

    @Test public void idleCapOnlyForIdle60InVideo() {
        IdleDebug.set("fps30");
        assertEquals(30, IdleDebug.idleCapFps(true, false, 3));
        assertEquals(0, IdleDebug.idleCapFps(true, true, 3));   // recording restores the selected rate
        assertEquals(0, IdleDebug.idleCapFps(false, false, 3)); // photo untouched
        assertEquals(0, IdleDebug.idleCapFps(true, false, 1));  // 24 never raised
        assertEquals(0, IdleDebug.idleCapFps(true, false, 5));  // high-speed untouched
        IdleDebug.set("baseline");
        assertEquals(0, IdleDebug.idleCapFps(true, false, 3));
    }

    @Test public void unknownVariantIsRejectedAndKeepsState() {
        IdleDebug.set("both");
        assertFalse(IdleDebug.set("bogus")); assertFalse(IdleDebug.set(null));
        assertTrue(IdleDebug.noRaw());
    }
}
