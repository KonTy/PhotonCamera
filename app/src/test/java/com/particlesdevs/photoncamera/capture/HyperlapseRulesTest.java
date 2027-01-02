package com.particlesdevs.photoncamera.capture;

import org.junit.Test;

import static org.junit.Assert.*;

public class HyperlapseRulesTest {
    @Test public void everyCleanlyStoppedHyperlapseIsRendered() {
        assertTrue(HyperlapseRules.renders(true, true));
        assertFalse(HyperlapseRules.renders(true, false));
        assertFalse(HyperlapseRules.renders(false, true));
    }

    @Test public void hikeSpeedsAlwaysRenderInParts() {
        assertTrue(HyperlapseRules.livePartsWanted(true, false));
        assertTrue(HyperlapseRules.livePartsWanted(false, true));
        assertFalse(HyperlapseRules.livePartsWanted(false, false));
    }

    @Test public void onlyALeasedHikeRecordingSurvivesAPause() {
        assertTrue(HyperlapseRules.survivesPause(true, true, true));
        assertFalse(HyperlapseRules.survivesPause(true, true, false));
        assertFalse(HyperlapseRules.survivesPause(true, false, true));
        assertFalse(HyperlapseRules.survivesPause(false, true, true));
    }

    @Test public void volumeKeysCannotStopAHikeRecording() {
        assertTrue(HyperlapseRules.swallowsKey(android.view.KeyEvent.KEYCODE_VOLUME_UP, true));
        assertTrue(HyperlapseRules.swallowsKey(android.view.KeyEvent.KEYCODE_VOLUME_DOWN, true));
        assertFalse(HyperlapseRules.swallowsKey(android.view.KeyEvent.KEYCODE_VOLUME_DOWN, false));
        assertFalse(HyperlapseRules.swallowsKey(android.view.KeyEvent.KEYCODE_CAMERA, true));
    }

    @Test public void partsStayUnderFourGigabytes() {
        assertEquals(450_000_000L, HyperlapseRules.partBytes(true, 12_000_000, 300_000));
        assertEquals(8L << 20, HyperlapseRules.partBytes(true, 1_000_000, 10_000));
        assertTrue(HyperlapseRules.partBytes(true, 200_000_000, 300_000) < 4_294_967_295L);
        assertTrue(HyperlapseRules.partBytes(false, 24_000_000, 300_000) < 4_294_967_295L);
        assertFalse(HyperlapseRules.parted(false, 0));
        assertTrue(HyperlapseRules.parted(false, 1));
        assertTrue(HyperlapseRules.parted(true, 0));
    }
}
