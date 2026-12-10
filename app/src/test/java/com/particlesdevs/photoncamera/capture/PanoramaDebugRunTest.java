package com.particlesdevs.photoncamera.capture;

import static org.junit.Assert.*;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Test;

public class PanoramaDebugRunTest {
    @Test
    public void deletesOnlyOwnedDebugWorkspace() throws Exception {
        Path cache = Files.createTempDirectory("pano");
        Path mine = Files.createDirectory(cache.resolve("debug-a"));
        Path other = Files.createDirectory(cache.resolve("debug-b"));
        Path prod = Files.createDirectory(cache.resolve("session-1"));
        Files.write(mine.resolve("f"), new byte[1]);
        Files.write(other.resolve("f"), new byte[1]);
        assertTrue(PanoramaDebugRun.deleteOwned(cache, mine));
        assertFalse(Files.exists(mine));
        assertTrue(Files.exists(other.resolve("f")));
        assertFalse(PanoramaDebugRun.deleteOwned(cache, prod));
        assertTrue(Files.exists(prod));
        assertFalse(PanoramaDebugRun.deleteOwned(cache, cache.getParent()));
    }

    @Test
    public void refusesWorkspaceWithSubdirectories() throws Exception {
        Path cache = Files.createTempDirectory("pano");
        Path ws = Files.createDirectory(cache.resolve("debug-x"));
        Files.createDirectory(ws.resolve("nested"));
        assertFalse(PanoramaDebugRun.deleteOwned(cache, ws));
        assertTrue(Files.exists(ws));
    }
}
