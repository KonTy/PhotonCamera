package com.particlesdevs.photoncamera.probe;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;

public class ProbeGateTest {
    private static ProbeSuite.Result r(String id, ProbeSuite.State s) {
        return new ProbeSuite.Result(id, s, "", "", 0, 0);
    }

    @Test public void mapsCombosToCapabilities() {
        assertEquals("video-8k60", ProbeGate.capabilityId("7680x4320", 60, "hevc", false));
        assertEquals("video-8k30", ProbeGate.capabilityId("7680x4320", 30, "hevc", false));
        assertEquals("apv-8k30", ProbeGate.capabilityId("7680x4320", 30, "apv", false));
        assertEquals("video-4k60", ProbeGate.capabilityId("3840x2160", 60, "hevc", false));
        assertEquals("apv-4k30", ProbeGate.capabilityId("3840x2160", 30, "apv", false));
        assertEquals("hfr-240", ProbeGate.capabilityId("1920x1080", 240, "avc", false));
        assertEquals("hfr-120", ProbeGate.capabilityId("1920x1080", 120, "avc", false));
        assertEquals("hdr-hlg", ProbeGate.capabilityId("3840x2160", 30, "hevc", true));
        assertNull(ProbeGate.capabilityId("1920x1080", 30, "hevc", false));
        assertNull(ProbeGate.capabilityId("7680x5760", 60, "hevc", false));
        assertNull(ProbeGate.capabilityId("4080x3064", 60, "hevc", false));
        assertNull(ProbeGate.capabilityId("7680x4320", 50, "hevc", false));
    }

    @Test public void onlyFailedUnstableOrDisabledBlock() {
        Map<String, ProbeSuite.Result> m = new HashMap<>();
        m.put("a", r("a", ProbeSuite.State.FAILED));
        m.put("b", r("b", ProbeSuite.State.UNSTABLE));
        m.put("c", r("c", ProbeSuite.State.VERIFIED));
        m.put("d", r("d", ProbeSuite.State.UNVERIFIED));
        m.put("e", r("e", ProbeSuite.State.OPENED));
        assertTrue(ProbeGate.blocked(m, Collections.emptyList(), "a"));
        assertTrue(ProbeGate.blocked(m, Collections.emptyList(), "b"));
        assertFalse(ProbeGate.blocked(m, Collections.emptyList(), "c"));
        assertFalse(ProbeGate.blocked(m, Collections.emptyList(), "d"));
        assertFalse(ProbeGate.blocked(m, Collections.emptyList(), "e"));
        assertTrue(ProbeGate.blocked(m, Arrays.asList("c"), "c"));
        assertFalse(ProbeGate.blocked(m, Collections.emptyList(), null));
        assertFalse(ProbeGate.blocked(null, null, "zz"));
    }
}
