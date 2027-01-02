package com.particlesdevs.photoncamera.capture;

import org.junit.Test;

import static org.junit.Assert.*;

public class HyperlapseRulesTest {
    @Test public void everyCleanlyStoppedHyperlapseIsRendered() {
        assertTrue(HyperlapseRules.renders(true, true));
        assertFalse(HyperlapseRules.renders(true, false));
        assertFalse(HyperlapseRules.renders(false, true));
    }
}
