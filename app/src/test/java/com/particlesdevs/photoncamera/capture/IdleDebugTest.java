package com.particlesdevs.photoncamera.capture;

import static org.junit.Assert.*;

import org.junit.After;
import org.junit.Test;

public class IdleDebugTest {
    @After public void reset() { IdleDebug.set("baseline"); }

    @Test public void variantsSetSessionFlags() {
        assertTrue(IdleDebug.set("noraw")); assertTrue(IdleDebug.noRaw()); assertFalse(IdleDebug.fps30());
        assertTrue(IdleDebug.set("FPS30")); assertFalse(IdleDebug.noRaw()); assertTrue(IdleDebug.fps30());
        assertTrue(IdleDebug.set("both")); assertTrue(IdleDebug.noRaw() && IdleDebug.fps30());
        assertTrue(IdleDebug.set("baseline")); assertFalse(IdleDebug.noRaw() || IdleDebug.fps30());
    }

    @Test public void unknownVariantIsRejectedAndKeepsState() {
        IdleDebug.set("both");
        assertFalse(IdleDebug.set("bogus")); assertFalse(IdleDebug.set(null));
        assertTrue(IdleDebug.noRaw());
    }
}
