package com.particlesdevs.photoncamera.processing.hyperlapse;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.Test;

import static org.junit.Assert.*;

public class HyperlapseRenderQueueTest {
    private static HyperlapseRenderQueue.Entry entry(Path source) {
        return new HyperlapseRenderQueue.Entry(source, 60, 10, 1920, 1080, 12_000_000, true,
                List.of(new HyperlapseGyroPath.Sample(1000L, 0.25),
                        new HyperlapseGyroPath.Sample(2000L, -0.125)));
    }

    @Test public void sidecarRoundTripsAndSurvivesReopen() throws Exception {
        Path dir = Files.createTempDirectory("lapse");
        Path source = dir.resolve("VID.mp4");
        HyperlapseRenderQueue.write(dir, "a", entry(source));
        List<Path> pending = HyperlapseRenderQueue.pending(dir);
        assertEquals(1, pending.size());
        HyperlapseRenderQueue.Entry read = HyperlapseRenderQueue.read(pending.get(0));
        assertEquals(entry(source), read);
    }

    @Test public void failedEntryIsNotRetriedAndCompletedIsRemoved() throws Exception {
        Path dir = Files.createTempDirectory("lapse");
        Path a = HyperlapseRenderQueue.write(dir, "a", entry(dir.resolve("a.mp4")));
        Path b = HyperlapseRenderQueue.write(dir, "b", entry(dir.resolve("b.mp4")));
        HyperlapseRenderQueue.markFailed(a);
        assertEquals(List.of(b), HyperlapseRenderQueue.pending(dir));
        HyperlapseRenderQueue.complete(b);
        assertTrue(HyperlapseRenderQueue.pending(dir).isEmpty());
    }

    @Test public void truncatedSidecarIsRejectedNotRendered() throws Exception {
        Path dir = Files.createTempDirectory("lapse");
        Path bad = dir.resolve("x" + HyperlapseRenderQueue.SUFFIX);
        Files.write(bad, "photon-lapse-v1\nspeed=60\n".getBytes());
        try {
            HyperlapseRenderQueue.read(bad);
            fail();
        } catch (java.io.IOException expected) {
        }
    }
}
