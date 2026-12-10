package com.particlesdevs.photoncamera.probe;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.file.Files;
import org.junit.Test;

public class ProbeClipTest {
    private static void write(ProbeClip c) throws Exception { Files.write(c.file().toPath(), new byte[]{1, 2, 3}); }

    @Test public void deletesAfterSuccess() throws Exception {
        File d = Files.createTempDirectory("clip").toFile();
        ProbeClip c = new ProbeClip(d, "x");
        write(c);
        assertTrue(c.size() == 3);
        c.close();
        assertFalse(c.file().exists());
        assertTrue(c.deleted());
        c.close();
    }

    @Test public void deletesOnFailureAndCancel() throws Exception {
        File d = Files.createTempDirectory("clip").toFile();
        File keep = new File(d, "user.mp4");
        Files.write(keep.toPath(), new byte[]{9});
        for (String mode : new String[]{"fail", "cancel"}) {
            ProbeClip c = new ProbeClip(d, mode);
            try (ProbeClip k = c) {
                write(k);
                throw new IllegalStateException(mode);
            } catch (IllegalStateException expected) { }
            assertFalse(c.file().exists());
        }
        assertTrue(keep.exists());
    }

    @Test public void neverCreatedIsFine() throws Exception {
        ProbeClip c = new ProbeClip(Files.createTempDirectory("clip").toFile(), "n");
        c.close();
        assertTrue(c.deleted());
    }

    @Test public void verifyJudgesMuxedClip() {
        org.junit.Assert.assertNull(ProbeClip.verify(12, 4096, 8));
        org.junit.Assert.assertNotNull(ProbeClip.verify(3, 4096, 8));
        org.junit.Assert.assertNotNull(ProbeClip.verify(12, 0, 8));
    }
}
