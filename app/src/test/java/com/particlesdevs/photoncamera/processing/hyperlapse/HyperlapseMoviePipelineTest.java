package com.particlesdevs.photoncamera.processing.hyperlapse;

import com.particlesdevs.photoncamera.capture.TimelapseCaptureSpec;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.Test;

import static org.junit.Assert.*;

public class HyperlapseMoviePipelineTest {
    @Test public void analysisPixelCorrectionsScaleToTheRenderedFrame() {
        var source = List.of(new HyperlapsePathSmoother.Affine2D(
                1, 0, 0, 1, 3, 4));
        HyperlapsePathSmoother.Affine2D scaled =
                HyperlapseMoviePipeline.scaleCorrections(
                        source, 24, 18, 320, 180).get(0);
        assertEquals(40d, scaled.tx(), 1e-9);
        assertEquals(40d, scaled.ty(), 1e-9);
    }

    @Test public void portraitSourcesGivePortraitOutput() {
        var render = new HyperlapseMoviePipeline.Output(1920, 1080, 30, 8_000_000, true);
        assertEquals(1080, HyperlapseMoviePipeline.oriented(render, 90).width());
        assertEquals(1920, HyperlapseMoviePipeline.oriented(render, 270).height());
        assertSame(render, HyperlapseMoviePipeline.oriented(render, 0));
        assertSame(render, HyperlapseMoviePipeline.oriented(render, 180));
    }

    @Test public void selectedFramesAndCorrectionsOwnTheStabilizedEncoderHandoff()
            throws Exception {
        FakeDecoder decoder = new FakeDecoder(5_000_000);
        Path scratch = Files.createTempDirectory("hyperlapse-pipeline-");
        Path output = scratch.resolve("output.mp4");
        AtomicReference<List<Path>> encodedFrames = new AtomicReference<>();
        AtomicReference<TimelapseCaptureSpec> encodedSpec = new AtomicReference<>();
        AtomicReference<List<HyperlapsePathSmoother.Affine2D>> encodedCorrections =
                new AtomicReference<>();
        HyperlapseMoviePipeline.Encoder encoder = (spec, frames, corrections, target, cancelled) -> {
            encodedSpec.set(spec);
            for (Path frame : frames) assertTrue(Files.isRegularFile(frame));
            encodedFrames.set(frames);
            encodedCorrections.set(corrections);
            Files.createFile(target);
            return target;
        };

        try (HyperlapseVideoSource source = new HyperlapseVideoSource(decoder)) {
            Path result = HyperlapseMoviePipeline.encode(
                    source, output, scratch,
                    sampling(), planning(), new HyperlapseMoviePipeline.Output(
                            320, 180, 30, 8_000_000, true),
                    () -> false, encoder);
            assertEquals(output, result);
        }

        assertEquals(3, encodedSpec.get().frameCount());
        assertEquals(3, encodedFrames.get().size()); // size is known without decoding
        assertEquals(3, encodedCorrections.get().size());
        Files.deleteIfExists(output);
        try (var entries = Files.list(scratch)) {
            assertEquals(0, entries.count());
        }
        Files.deleteIfExists(scratch);
    }

    @Test public void codecReleasedMidEncodeIsRetriedInsteadOfFailingTheRender() throws Exception {
        Path scratch = Files.createTempDirectory("hyperlapse-retry-");
        Path output = scratch.resolve("retry.mp4");
        java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        try (HyperlapseVideoSource source = new HyperlapseVideoSource(new FakeDecoder(5_000_000))) {
            Path result = HyperlapseMoviePipeline.encode(source, output, scratch, sampling(), planning(),
                    new HyperlapseMoviePipeline.Output(320, 180, 30, 8_000_000, true),
                    () -> false, (spec, frames, corrections, target, cancelled) -> {
                        if (calls.incrementAndGet() == 1) {
                            Files.createFile(target);
                            throw new IllegalStateException(
                                    "Invalid to call at Released state; only valid in executing state");
                        }
                        return Files.createFile(target);
                    });
            assertEquals(output, result);
        }
        assertEquals(2, calls.get());
        Files.deleteIfExists(output);
    }

    @Test public void cancellationBeforeMaterializationNeverInvokesTheEncoder()
            throws Exception {
        FakeDecoder decoder = new FakeDecoder(5_000_000);
        Path scratch = Files.createTempDirectory("hyperlapse-cancel-");
        AtomicBoolean encoded = new AtomicBoolean();
        try (HyperlapseVideoSource source = new HyperlapseVideoSource(decoder)) {
            assertThrows(IllegalStateException.class, () ->
                    HyperlapseMoviePipeline.encode(
                            source, scratch.resolve("cancelled.mp4"), scratch,
                            sampling(), planning(),
                            new HyperlapseMoviePipeline.Output(
                                    320, 180, 30, 8_000_000, true),
                            () -> true,
                            (spec, frames, corrections, output, cancelled) -> {
                                encoded.set(true);
                                return output;
                            }));
        }
        assertFalse(encoded.get());
        try (var entries = Files.list(scratch)) {
            assertEquals(0, entries.count());
        }
        Files.deleteIfExists(scratch);
    }

    @Test public void existingOutputIsNeverDeletedToRunAHyperlapseJob() throws Exception {
        Path scratch = Files.createTempDirectory("hyperlapse-existing-");
        Path output = Files.createFile(scratch.resolve("existing.mp4"));
        AtomicBoolean encoded = new AtomicBoolean();
        try (HyperlapseVideoSource source =
                     new HyperlapseVideoSource(new FakeDecoder(5_000_000))) {
            assertThrows(IOException.class, () -> HyperlapseMoviePipeline.encode(
                    source, output, scratch, sampling(), planning(),
                    new HyperlapseMoviePipeline.Output(
                            320, 180, 30, 8_000_000, true),
                    () -> false,
                    (spec, frames, corrections, target, cancelled) -> {
                        encoded.set(true);
                        return target;
                    }));
        }
        assertFalse(encoded.get());
        assertTrue(Files.exists(output));
        Files.deleteIfExists(output);
        Files.deleteIfExists(scratch);
    }

    @Test public void cancellationAfterEncoderReturnDeletesOnlyTheNewOutput()
            throws Exception {
        Path scratch = Files.createTempDirectory("hyperlapse-late-cancel-");
        Path output = scratch.resolve("late.mp4");
        AtomicBoolean cancelled = new AtomicBoolean();
        AtomicReference<List<Path>> encodedFrames = new AtomicReference<>();
        try (HyperlapseVideoSource source =
                     new HyperlapseVideoSource(new FakeDecoder(5_000_000))) {
            assertThrows(IllegalStateException.class, () -> HyperlapseMoviePipeline.encode(
                    source, output, scratch, sampling(), planning(),
                    new HyperlapseMoviePipeline.Output(
                            320, 180, 30, 8_000_000, true),
                    cancelled::get,
                    (spec, frames, corrections, target, cancellation) -> {
                        encodedFrames.set(frames);
                        Files.createFile(target);
                        cancelled.set(true);
                        return target;
                    }));
        }
        assertFalse(Files.exists(output));
        try (var entries = Files.list(scratch)) {
            assertEquals(0, entries.count());
        }
        Files.deleteIfExists(scratch);
    }

    private static HyperlapseMoviePipeline.Sampling sampling() {
        return new HyperlapseMoviePipeline.Sampling(1_000_000, 24, 18, 8);
    }

    private static HyperlapseRenderPlanBuilder.Config planning() {
        return new HyperlapseRenderPlanBuilder.Config(
                2, 2, 6, .7, 1, 1, 1, 8, .2, .05);
    }

    private static final class FakeDecoder implements HyperlapseVideoSource.Decoder {
        private final long durationUs;

        FakeDecoder(long durationUs) {
            this.durationUs = durationUs;
        }

        @Override public long durationUs() {
            return durationUs;
        }

        @Override public int[] argbAtTime(long timestampUs, int width, int height) {
            int index = (int) (timestampUs / 1_000_000);
            Random random = new Random(7);
            int[] pixels = new int[width * height];
            for (int pixel = 0; pixel < pixels.length; pixel++) {
                int gray = random.nextInt(256);
                pixels[pixel] = 0xff000000 | (gray << 16) | (gray << 8) | gray;
            }
            int[] shifted = new int[pixels.length];
            Arrays.fill(shifted, 0xff808080);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    int target = x + index;
                    if (target < width) shifted[y * width + target] = pixels[y * width + x];
                }
            }
            return shifted;
        }

        @Override public void writeJpeg(long timestampUs, int width, int height,
                                        Path output, int quality) throws IOException {
            Files.write(output, new byte[]{(byte) (timestampUs / 1_000_000)});
        }

        @Override public void close() {}
    }
}
