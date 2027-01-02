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

    @Test public void yawAndPitchRoundTrip() throws Exception {
        Path dir = Files.createTempDirectory("lapse");
        var e = new HyperlapseRenderQueue.Entry(dir.resolve("v.mp4"), 60, 10, 1920, 1080, 12_000_000, true,
                List.of(new HyperlapseGyroPath.Sample(1000L, 0.25, 0.5, -0.75)));
        Path side = HyperlapseRenderQueue.write(dir, "y", e);
        assertEquals(e, HyperlapseRenderQueue.read(side));
    }

    @Test public void segmentFieldsRoundTrip() throws Exception {
        Path dir = Files.createTempDirectory("lapse");
        var e = new HyperlapseRenderQueue.Entry(dir.resolve("s.mp4"), 60, 10, 1920, 1080, 12_000_000, true,
                List.of(), "sess-1", 3, false);
        Path side = HyperlapseRenderQueue.write(dir, "s", e);
        var read = HyperlapseRenderQueue.read(side);
        assertEquals(e, read);
        assertTrue(read.segmented());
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

    @Test
    public void movedSourcesKeepReadableUniqueNames() throws Exception {
        Path root = Files.createTempDirectory("lapse");
        Path dir = root.resolve("Lapse sources");
        Path a = Files.write(root.resolve("a.mp4"), new byte[]{1});
        Path b = Files.write(root.resolve("b.mp4"), new byte[]{2});
        Path first = HyperlapseRenderQueue.moveSource(a, dir, "HYPERLAPSE_SOURCE_x_60x");
        Path second = HyperlapseRenderQueue.moveSource(b, dir, "HYPERLAPSE_SOURCE_x_60x");
        assertEquals("HYPERLAPSE_SOURCE_x_60x.mp4", first.getFileName().toString());
        assertEquals("HYPERLAPSE_SOURCE_x_60x_2.mp4", second.getFileName().toString());
        assertFalse(Files.exists(a));
    }

    private static Path fakeMp4(Path dir, String name) throws Exception {
        byte[] ftyp = {0, 0, 0, 16, 'f', 't', 'y', 'p', 'm', 'p', '4', '2', 0, 0, 0, 0};
        byte[] mdat = {0, 0, 0, 12, 'm', 'd', 'a', 't', 1, 2, 3, 4};
        Path mp4 = dir.resolve(name);
        Files.write(mp4, ftyp);
        Files.write(mp4, mdat, java.nio.file.StandardOpenOption.APPEND);
        return mp4;
    }

    @Test public void embeddedMetadataSurvivesMoveAndRebuildsIndex() throws Exception {
        Path media = Files.createTempDirectory("media");
        Path index = Files.createTempDirectory("index");
        Path mp4 = fakeMp4(media, "HYPERLAPSE_SOURCE_a_60x.mp4");
        HyperlapseRenderQueue.embed(mp4, entry(mp4));
        Path moved = Files.move(mp4, media.resolve("HYPERLAPSE_SOURCE_b_60x.mp4"));
        assertEquals(entry(moved), HyperlapseRenderQueue.readEmbedded(moved));

        HyperlapseRenderQueue.rebuildIndex(media, index, "HYPERLAPSE_SOURCE_");
        List<Path> pending = HyperlapseRenderQueue.pending(index);
        assertEquals(1, pending.size());
        assertEquals(moved, HyperlapseRenderQueue.read(pending.get(0)).source());

        HyperlapseRenderQueue.complete(pending.get(0));
        HyperlapseRenderQueue.rebuildIndex(media, index, "HYPERLAPSE_SOURCE_");
        assertTrue(HyperlapseRenderQueue.pending(index).isEmpty());
    }

    @Test public void plainVideoHasNoEmbeddedMetadata() throws Exception {
        Path mp4 = fakeMp4(Files.createTempDirectory("media"), "VID.mp4");
        assertThrows(java.io.IOException.class, () -> HyperlapseRenderQueue.readEmbedded(mp4));
    }

    @Test public void failedRendersAreRetriedBeforeGivingUp() throws Exception {
        java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("lapse-retry");
        java.nio.file.Path sidecar = HyperlapseRenderQueue.write(dir, "a",
                new HyperlapseRenderQueue.Entry(dir.resolve("a.mp4"), 8, 30, 1920, 1080,
                        1_000_000, true, java.util.List.of(), "s1", 0, false));
        org.junit.Assert.assertTrue(HyperlapseRenderQueue.retry(sidecar, 3));
        org.junit.Assert.assertTrue(HyperlapseRenderQueue.retry(sidecar, 3));
        org.junit.Assert.assertFalse(HyperlapseRenderQueue.retry(sidecar, 3));
        HyperlapseRenderQueue.markFailed(sidecar);
        org.junit.Assert.assertTrue(HyperlapseRenderQueue.failedSessions(dir).contains("s1"));
        HyperlapseRenderQueue.requeueFailedSegments(dir);
        org.junit.Assert.assertTrue(java.nio.file.Files.exists(sidecar));
        org.junit.Assert.assertTrue(HyperlapseRenderQueue.failedSessions(dir).isEmpty());
    }
}
