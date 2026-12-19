package com.particlesdevs.photoncamera.processing.opengl;

import static org.junit.Assert.*;

import java.io.File;
import java.nio.file.Files;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class ProgramDiskCacheTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    @Test public void roundTripAndKeying() throws Exception {
        File d = tmp.newFolder("c");
        ProgramDiskCache c = new ProgramDiskCache(d, "Adreno|OpenGL ES 3.2 v1");
        byte[] b = {1, 2, 3, 4};
        c.store("shaderA|frag", 7, b);
        ProgramDiskCache.Entry e = c.load("shaderA|frag");
        assertNotNull(e);
        assertEquals(7, e.format);
        assertArrayEquals(b, e.bytes);
        assertNull(c.load("shaderA|compute"));
        assertNotEquals(ProgramDiskCache.fileName("k", "d1"), ProgramDiskCache.fileName("k", "d2"));
        assertEquals(1, c.hits());
        assertEquals(1, c.misses());
    }

    @Test public void driverChangeWipesCache() throws Exception {
        File d = tmp.newFolder("c");
        new ProgramDiskCache(d, "drv1").store("k", 1, new byte[]{9});
        ProgramDiskCache c2 = new ProgramDiskCache(d, "drv2");
        assertNull(c2.load("k"));
        assertEquals(new ProgramDiskCache(d, "drv2").hits(), 0);
    }

    @Test public void persistsAcrossInstancesWithSameDriver() throws Exception {
        File d = tmp.newFolder("c");
        new ProgramDiskCache(d, "drv").store("k", 3, new byte[]{5, 6});
        assertNotNull(new ProgramDiskCache(d, "drv").load("k"));
    }

    @Test public void corruptFileIsDeletedAndMisses() throws Exception {
        File d = tmp.newFolder("c");
        ProgramDiskCache c = new ProgramDiskCache(d, "drv");
        c.store("k", 3, new byte[]{5, 6, 7, 8});
        File f = new File(d, ProgramDiskCache.fileName("k", "drv"));
        byte[] raw = Files.readAllBytes(f.toPath());
        raw[raw.length - 10] ^= 0x55;
        Files.write(f.toPath(), raw);
        assertNull(c.load("k"));
        assertFalse(f.exists());
    }

    @Test public void invalidateRemovesEntry() throws Exception {
        File d = tmp.newFolder("c");
        ProgramDiskCache c = new ProgramDiskCache(d, "drv");
        c.store("k", 3, new byte[]{1});
        c.invalidate("k");
        assertNull(c.load("k"));
    }
}
