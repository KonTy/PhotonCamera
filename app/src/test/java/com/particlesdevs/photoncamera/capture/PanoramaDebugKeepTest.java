package com.particlesdevs.photoncamera.capture;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class PanoramaDebugKeepTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    private PanoramaCaptureSession sweep() throws Exception {
        PanoramaCaptureSession session = new PanoramaCaptureSession(PanoramaCaptureSpec.phoneSweep(70d, 55d));
        double[] yaw = {20d, 42.4d, 64.8d};
        for (int i = 0; i < yaw.length; i++) {
            Path frame = temporary.newFile("f" + i + ".jpg").toPath();
            Files.write(frame, new byte[]{(byte) i});
            assertTrue(session.accept(frame, new PanoramaMotion(1_000L * (i + 1), yaw[i], 0d, 0d, 7d)));
        }
        return session;
    }

    @Test public void keepsFramesAndAReplayableManifest() throws Exception {
        Path root = temporary.newFolder("panorama-debug").toPath();
        Path kept = PanoramaDebugKeep.keep(root, sweep(), "failed", "OpenCV assertion", 1_766_000_000_000L);
        assertTrue(Files.isRegularFile(kept.resolve("frame-00.jpg")));
        assertTrue(Files.isRegularFile(kept.resolve("frame-02.jpg")));
        String manifest = new String(Files.readAllBytes(kept.resolve("manifest.json")), StandardCharsets.UTF_8);
        assertTrue(manifest, manifest.contains("\"status\":\"failed\""));
        assertTrue(manifest, manifest.contains("harness stitch out.jpg 70.000 20.000:0.000:0.000,42.400:0.000:0.000,64.800:0.000:0.000 frame-00.jpg frame-01.jpg frame-02.jpg"));
    }

    @Test public void prunesToTheNewestSweeps() throws Exception {
        Path root = temporary.newFolder("panorama-debug").toPath();
        PanoramaCaptureSession session = sweep();
        for (int i = 0; i < PanoramaDebugKeep.MAX_KEPT + 3; i++)
            PanoramaDebugKeep.keep(root, session, "ok", null, 1_766_000_000_000L + i * 1000L);
        try (var dirs = Files.list(root)) {
            assertEquals(PanoramaDebugKeep.MAX_KEPT, dirs.count());
        }
        assertFalse(PanoramaDebugKeep.keepAlways(root));
        Files.createFile(root.resolve(PanoramaDebugKeep.ALWAYS_FLAG));
        assertTrue(PanoramaDebugKeep.keepAlways(root));
    }
}
