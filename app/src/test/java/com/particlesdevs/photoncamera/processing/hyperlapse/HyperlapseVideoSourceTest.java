package com.particlesdevs.photoncamera.processing.hyperlapse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Test;

import static org.junit.Assert.*;

public class HyperlapseVideoSourceTest {
    @Test public void sampledVideoProducesSelectedTimestampsAndMaterializedFrames()
            throws Exception {
        FakeDecoder decoder = new FakeDecoder(5_000_000);
        Path scratch = Files.createTempDirectory("hyperlapse-source-");
        try (HyperlapseVideoSource source = new HyperlapseVideoSource(decoder)) {
            HyperlapseRenderPlanBuilder.Config config =
                    new HyperlapseRenderPlanBuilder.Config(
                            2, 2, 6, .7, 1, 1, 1, 8, .2, .05);
            HyperlapseVideoSource.VideoPlan plan =
                    source.plan(1_000_000, 24, 18, 8, config);
            assertArrayEquals(new int[]{0, 2, 4}, plan.renderPlan().sourceFrames());
            assertEquals(List.of(0L, 2_000_000L, 4_000_000L),
                    plan.selectedTimestampsUs());

            try (HyperlapseVideoSource.Materialized materialized =
                         source.materializeSelected(
                                 plan.selectedTimestampsUs(), 320, 180, scratch)) {
                assertEquals(3, materialized.frames().size());
                for (Path frame : materialized.frames())
                    assertTrue(Files.isRegularFile(frame));
            }
            assertTrue(Files.isDirectory(scratch));
            try (var entries = Files.list(scratch)) {
                assertEquals(0, entries.count());
            }
        } finally {
            Files.deleteIfExists(scratch);
        }
    }

    @Test public void streamedFramesKeepAtMostOneScratchFileOnDisk() throws Exception {
        Path scratch = Files.createTempDirectory("hyperlapse-stream-");
        try (HyperlapseVideoSource source = new HyperlapseVideoSource(new FakeDecoder(5_000_000))) {
            Path directory;
            try (HyperlapseVideoSource.Materialized streamed = source.streamSelected(
                    List.of(0L, 1_000_000L, 2_000_000L, 3_000_000L), 32, 18, scratch, () -> false)) {
                directory = Files.list(scratch).findFirst().orElseThrow();
                for (int i = 0; i < 4; i++) {
                    assertTrue(Files.isRegularFile(streamed.frames().get(i)));
                    try (var files = Files.list(directory)) {
                        assertEquals(1, files.count());
                    }
                }
            }
            assertTrue(!Files.exists(directory));
        } finally {
            Files.deleteIfExists(scratch);
        }
    }

    @Test public void sourceLongerThanFrameBudgetIsDownsampledNotRefused() throws Exception {
        try (HyperlapseVideoSource source =
                     new HyperlapseVideoSource(new FakeDecoder(100_000_000))) {
            HyperlapseVideoSource.Sample sample = source.sample(1_000_000, 24, 18, 8);
            org.junit.Assert.assertTrue(sample.frames().size() <= 8);
            org.junit.Assert.assertTrue(sample.frames().size() >= 2);
        }
    }

    @Test public void sourceRequiresEnoughFramesAndRejectsUnreliableMotion()
            throws Exception {
        try (HyperlapseVideoSource shortSource =
                     new HyperlapseVideoSource(new FakeDecoder(900_000))) {
            assertThrows(IOException.class,
                    () -> shortSource.sample(1_000_000, 24, 18, 8));
        }
        FakeDecoder flat = new FakeDecoder(3_000_000);
        flat.flatAt.add(1);
        try (HyperlapseVideoSource source = new HyperlapseVideoSource(flat)) {
            HyperlapseRenderPlanBuilder.Config config =
                    new HyperlapseRenderPlanBuilder.Config(
                            1, 1, 4, .7, 1, 1, 1, 8, .2, .05);
            assertThrows(IllegalStateException.class,
                    () -> source.plan(1_000_000, 24, 18, 3, config));
        }
    }

    @Test public void closeIsOwnedExactlyOnceAndMalformedSamplingFailsBeforeDecode()
            throws Exception {
        FakeDecoder decoder = new FakeDecoder(5_000_000);
        HyperlapseVideoSource source = new HyperlapseVideoSource(decoder);
        assertThrows(IllegalArgumentException.class,
                () -> source.sample(0, 24, 18, 8));
        assertThrows(IllegalArgumentException.class,
                () -> source.sample(1_000_000, 0, 18, 8));
        assertThrows(IllegalArgumentException.class,
                () -> source.sample(1_000_000, 24, 18, 1));
        source.close();
        assertEquals(1, decoder.closeCount);
    }

    @Test public void cancellationStopsSamplingAndMaterializationBetweenOwnedFrames()
            throws Exception {
        FakeDecoder decoder = new FakeDecoder(5_000_000);
        Path scratch = Files.createTempDirectory("hyperlapse-source-cancel-");
        try (HyperlapseVideoSource source = new HyperlapseVideoSource(decoder)) {
            AtomicInteger samplingChecks = new AtomicInteger();
            assertThrows(IllegalStateException.class, () ->
                    source.sample(1_000_000, 24, 18, 8,
                            () -> samplingChecks.getAndIncrement() > 0));
            AtomicInteger materializationChecks = new AtomicInteger();
            assertThrows(IllegalStateException.class, () ->
                    source.materializeSelected(List.of(0L, 1_000_000L),
                            320, 180, scratch,
                            () -> materializationChecks.getAndIncrement() > 0));
        }
        try (var entries = Files.list(scratch)) {
            assertEquals(0, entries.count());
        }
        Files.deleteIfExists(scratch);
    }

    private static final class FakeDecoder implements HyperlapseVideoSource.Decoder {
        private final long durationUs;
        final List<Integer> flatAt = new ArrayList<>();
        int closeCount;

        FakeDecoder(long durationUs) {
            this.durationUs = durationUs;
        }

        @Override public long durationUs() {
            return durationUs;
        }

        @Override public int[] argbAtTime(long timestampUs, int width, int height) {
            int index = (int) (timestampUs / 1_000_000);
            int[] pixels = texture(width, height, 7);
            if (flatAt.contains(index)) {
                Arrays.fill(pixels, 0xff808080);
                return pixels;
            }
            return shifted(pixels, width, height, index, 0);
        }

        @Override public void writeJpeg(long timestampUs, int width, int height,
                                        Path output, int quality) throws IOException {
            Files.write(output, new byte[]{(byte) (timestampUs / 1_000_000)});
        }

        @Override public void close() {
            closeCount++;
        }

        private static int[] texture(int width, int height, long seed) {
            Random random = new Random(seed);
            int[] pixels = new int[width * height];
            for (int index = 0; index < pixels.length; index++)
                pixels[index] = 0xff000000 | (random.nextInt(256) << 16)
                        | (random.nextInt(256) << 8) | random.nextInt(256);
            return pixels;
        }

        private static int[] shifted(int[] pixels, int width, int height, int dx, int dy) {
            int[] values = new int[pixels.length];
            Arrays.fill(values, 0xff808080);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int targetX = x + dx;
                    int targetY = y + dy;
                    if (targetX < 0 || targetX >= width
                            || targetY < 0 || targetY >= height) continue;
                    values[targetY * width + targetX] = pixels[y * width + x];
                }
            }
            return values;
        }
    }
}
