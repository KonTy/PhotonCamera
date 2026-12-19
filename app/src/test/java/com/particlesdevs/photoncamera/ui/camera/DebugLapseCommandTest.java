package com.particlesdevs.photoncamera.ui.camera;

import static org.junit.Assert.*;

import java.io.File;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;

public class DebugLapseCommandTest {
    private static DebugLapseCommand parse(String... kv) {
        Map<String, String> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return DebugLapseCommand.parse(m::get);
    }

    @Test public void parsesAllExtras() {
        DebugLapseCommand c = parse("mode", "Hyperlapse", "speed", "120", "pwr", "true",
                "finishLater", "0", "segSeconds", "20", "tlService", "on", "cmd", "START");
        assertEquals(DebugLapseCommand.Mode.HYPERLAPSE, c.mode);
        assertEquals(Integer.valueOf(120), c.speed);
        assertEquals(Boolean.TRUE, c.processWhileRecording);
        assertEquals(Boolean.FALSE, c.finishLater);
        assertEquals(Integer.valueOf(20), c.segSeconds);
        assertEquals(DebugLapseCommand.Cmd.START, c.cmd);
        assertEquals(Boolean.TRUE, c.timelapseInService);
    }

    @Test public void absentExtrasStayNull() {
        DebugLapseCommand c = parse();
        assertNull(c.mode); assertNull(c.speed); assertNull(c.processWhileRecording);
        assertNull(c.finishLater); assertNull(c.segSeconds); assertNull(c.cmd);
    }

    @Test public void rejectsBadValues() {
        for (String[] bad : new String[][]{{"mode", "video"}, {"cmd", "go"}, {"pwr", "maybe"},
                {"segSeconds", "5"}, {"segSeconds", "301"}, {"speed", "fast"}}) {
            try { parse(bad); fail(bad[0]); } catch (IllegalArgumentException expected) { }
        }
    }

    @Test public void gateNeedsOverrideFile() throws Exception {
        File dir = Files.createTempDirectory("dbg").toFile();
        assertFalse(DebugLapseCommand.gateOpen(dir));
        assertFalse(DebugLapseCommand.gateOpen(null));
        Files.write(new File(dir, DebugLapseCommand.GATE_FILE).toPath(), "20".getBytes());
        assertTrue(DebugLapseCommand.gateOpen(dir));
    }

    @Test public void startRequiresTheRequestedModeToBeCommitted() {
        DebugLapseCommand.Mode h = DebugLapseCommand.Mode.HYPERLAPSE, t = DebugLapseCommand.Mode.TIMELAPSE;
        assertNull(DebugLapseCommand.startRejection(h, true, false));
        assertNotNull(DebugLapseCommand.startRejection(h, false, false));
        assertNull(DebugLapseCommand.startRejection(t, false, true));
        assertNotNull(DebugLapseCommand.startRejection(t, false, false));
        assertNotNull(DebugLapseCommand.startRejection(t, true, true));
        assertNull(DebugLapseCommand.startRejection(null, false, false));
    }

    @Test public void recordPathMustMatchRequestedMode() {
        DebugLapseCommand.Mode h = DebugLapseCommand.Mode.HYPERLAPSE, t = DebugLapseCommand.Mode.TIMELAPSE;
        assertNull(DebugLapseCommand.pathMismatch(h, "hyperlapse"));
        assertNotNull(DebugLapseCommand.pathMismatch(h, "video"));
        assertNull(DebugLapseCommand.pathMismatch(t, "timelapse"));
        assertNotNull(DebugLapseCommand.pathMismatch(t, "none"));
        assertNull(DebugLapseCommand.pathMismatch(null, "video"));
    }

    @Test public void invalidSpeedIsRejectedExplicitly() {
        for (String bad : new String[]{"10", "0", "3"}) {
            try {
                DebugLapseCommand.parse(k -> "speed".equals(k) ? bad : null);
                org.junit.Assert.fail("accepted " + bad);
            } catch (IllegalArgumentException expected) {
                assertTrue(expected.getMessage().contains("invalid speed"));
            }
        }
        assertEquals(Integer.valueOf(30), DebugLapseCommand.parse(k -> "speed".equals(k) ? "30" : null).speed);
    }

    @Test public void intervalExtrasAreRangeChecked() {
        DebugLapseCommand c = DebugLapseCommand.parse(k -> "tlCount".equals(k) ? "12" : "tlPeriod".equals(k) ? "2" : null);
        assertEquals(Integer.valueOf(12), c.tlCount);
        assertEquals(Integer.valueOf(2), c.tlPeriod);
        try {
            DebugLapseCommand.parse(k -> "tlCount".equals(k) ? "0" : null);
            org.junit.Assert.fail("accepted 0");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("tlCount"));
        }
    }

    @Test public void parsesPanoramaRunWithDefaultsAndBounds() {
        java.util.Map<String, String> m = new java.util.HashMap<>();
        assertNull(DebugLapseCommand.parsePano(m::get));
        m.put("pano", "stitch");
        DebugLapseCommand.PanoRun d = DebugLapseCommand.parsePano(m::get);
        assertEquals(6, d.frames());
        assertEquals(-1L, d.cancelAfterMs());
        m.put("panoFrames", "16"); m.put("panoW", "8000"); m.put("panoH", "6000"); m.put("panoCancelMs", "1500");
        DebugLapseCommand.PanoRun r = DebugLapseCommand.parsePano(m::get);
        assertEquals(16, r.frames()); assertEquals(1500L, r.cancelAfterMs());
        m.put("panoFrames", "17");
        assertThrows(IllegalArgumentException.class, () -> DebugLapseCommand.parsePano(m::get));
        m.put("panoFrames", "4"); m.put("pano", "other");
        assertThrows(IllegalArgumentException.class, () -> DebugLapseCommand.parsePano(m::get));
    }
}
