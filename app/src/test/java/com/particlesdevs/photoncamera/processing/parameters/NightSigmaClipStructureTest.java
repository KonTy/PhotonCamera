package com.particlesdevs.photoncamera.processing.parameters;

import static org.junit.Assert.*;
import java.nio.file.*;
import org.junit.Test;

public class NightSigmaClipStructureTest {
    /** The admission-buffer size query reads the currently bound SSBO, so no other buffer may be created before it. */
    @Test public void clipBufferCreatedAfterAdmissionSizeCheck() throws Exception {
        Path p = Paths.get("src/main/java/com/particlesdevs/photoncamera/processing/opengl/scripts/ESD4D.java");
        String s = new String(Files.readAllBytes(p));
        int admission = s.indexOf("admissionStats = new GLBuffer");
        int check = s.indexOf("Night contributor evidence allocation failed");
        int clip = s.indexOf("clipStats = new GLBuffer");
        assertTrue(admission > 0 && check > admission && clip > check);
        assertEquals(clip, s.lastIndexOf("clipStats = new GLBuffer"));
    }
}
