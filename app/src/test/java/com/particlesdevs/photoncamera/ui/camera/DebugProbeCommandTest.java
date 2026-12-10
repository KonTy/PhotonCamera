package com.particlesdevs.photoncamera.ui.camera;

import static org.junit.Assert.*;

import java.io.File;
import java.nio.file.Files;
import org.junit.Test;

public class DebugProbeCommandTest {
    @Test public void gateNeedsOverrideFile() throws Exception {
        File dir = Files.createTempDirectory("probegate").toFile();
        assertFalse(DebugProbeCommand.gateOpen(dir));
        assertFalse(DebugProbeCommand.gateOpen(null));
        Files.write(new File(dir, DebugProbeCommand.GATE_FILE).toPath(), "20".getBytes());
        assertTrue(DebugProbeCommand.gateOpen(dir));
    }

    @Test public void mapsKnownProbes() {
        assertEquals("lens-1", DebugProbeCommand.probeId("lens1"));
        assertEquals("lens-6", DebugProbeCommand.probeId(" Lens-6 "));
        assertEquals("hfr-120", DebugProbeCommand.probeId("hfr120"));
        assertEquals("hfr-240", DebugProbeCommand.probeId("HFR-240"));
    }

    @Test public void mapsModes() {
        assertEquals("built-in:photo", DebugProbeCommand.modeId(" Photo "));
        assertEquals("built-in:video", DebugProbeCommand.modeId("VIDEO"));
        for (String bad : new String[]{null, "night", ""}) {
            try { DebugProbeCommand.modeId(bad); fail(String.valueOf(bad)); }
            catch (IllegalArgumentException expected) { }
        }
    }

    @Test public void rejectsUnknownOrMissing() {
        for (String bad : new String[]{null, "", "lens", "rm -rf", "lens123"}) {
            try { DebugProbeCommand.probeId(bad); fail(String.valueOf(bad)); }
            catch (IllegalArgumentException expected) { }
        }
    }
}
