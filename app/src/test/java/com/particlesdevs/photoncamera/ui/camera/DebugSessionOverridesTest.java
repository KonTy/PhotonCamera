package com.particlesdevs.photoncamera.ui.camera;

import static org.junit.Assert.*;

import org.junit.Test;

public class DebugSessionOverridesTest {
    @Test public void restoresFirstPriorValueOnlyOnce() {
        int[] count = {1};
        DebugSessionOverrides o = new DebugSessionOverrides();
        o.remember("count", () -> count[0], v -> count[0] = v);
        count[0] = 3;
        o.remember("count", () -> count[0], v -> count[0] = v);
        count[0] = 9;
        assertEquals(1, o.restoreAll());
        assertEquals(1, count[0]);
        count[0] = 5;
        assertEquals(0, o.restoreAll());
        assertEquals(5, count[0]);
    }

    @Test public void unreadablePriorIsSkippedAndFailingRestoreDoesNotBlockOthers() {
        boolean[] flag = {false};
        DebugSessionOverrides o = new DebugSessionOverrides();
        o.<Integer>remember("bad", () -> { throw new IllegalArgumentException(); }, v -> fail());
        o.<Integer>remember("throws", () -> 1, v -> { throw new IllegalStateException(); });
        o.remember("flag", () -> false, v -> flag[0] = true);
        flag[0] = false;
        assertEquals(1, o.restoreAll());
        assertTrue(flag[0]);
    }
}
