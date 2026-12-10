package com.particlesdevs.photoncamera.capture;

import android.app.Application;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class NightSkyTimelapsePipelineTest {
    @Test public void sourceStacksMaterializeThenEncodeWithManifestBeforeReturn()
            throws Exception {
        NightSkyTimelapseSource.Source source = source();
        Path root = Files.createTempDirectory("night-sky-pipeline-");
        Path output = root.resolve("night-sky.mp4");
        AtomicReference<List<Path>> encodedFrames = new AtomicReference<>();
        AtomicReference<TimelapseCaptureSpec> encodedSpec = new AtomicReference<>();

        Path result = NightSkyTimelapsePipeline.encode(
                source, output, root, spec(),
                () -> false, (specification, frames, target, cancelled) -> {
                    encodedSpec.set(specification);
                    encodedFrames.set(new java.util.ArrayList<>(frames));
                    for (Path frame : frames) assertTrue(Files.isRegularFile(frame));
                    Files.createFile(target);
                    return target;
                });

        assertEquals(output, result);
        assertEquals(2, encodedFrames.get().size());
        assertTrue(encodedSpec.get().nightSky());
        assertTrue(Files.isRegularFile(output));
        Path manifest = NightSkyTimelapseManifest.pathForMovie(output);
        assertTrue(Files.isRegularFile(manifest));
        for (Path frame : encodedFrames.get()) assertFalse(Files.exists(frame));
        Files.delete(manifest);
        Files.delete(output);
        try (var entries = Files.list(root)) {
            assertEquals(0, entries.count());
        }
        Files.delete(root);
    }

    @Test public void lateCancellationDeletesOnlyTheNewMovieAndManifest()
            throws Exception {
        NightSkyTimelapseSource.Source source = source();
        Path root = Files.createTempDirectory("night-sky-cancel-");
        Path output = root.resolve("night-sky.mp4");
        AtomicBoolean cancelled = new AtomicBoolean();

        assertThrows(IllegalStateException.class,
                () -> NightSkyTimelapsePipeline.encode(
                        source, output, root, spec(), cancelled::get,
                        (specification, frames, target, cancel) -> {
                            Files.createFile(target);
                            cancelled.set(true);
                            return target;
                        }));

        assertFalse(Files.exists(output));
        assertFalse(Files.exists(NightSkyTimelapseManifest.pathForMovie(output)));
        try (var entries = Files.list(root)) {
            assertEquals(0, entries.count());
        }
        Files.delete(root);
    }

    @Test public void streamedFramesAreIdenticalToMaterializedAndKeepOneOnDisk()
            throws Exception {
        NightSkyTimelapseSource.Source source = source();
        Path root = Files.createTempDirectory("night-sky-stream-");
        java.security.MessageDigest eager = java.security.MessageDigest.getInstance("SHA-256");
        java.security.MessageDigest lazy = java.security.MessageDigest.getInstance("SHA-256");
        try (NightSkyTimelapseSource.Materialized all =
                     NightSkyTimelapseSource.materialize(source, root, 92)) {
            for (Path frame : all.frames()) eager.update(Files.readAllBytes(frame));
        }
        try (NightSkyTimelapseSource.Materialized streamed =
                     NightSkyTimelapseSource.stream(source, root, 92)) {
            for (int pass = 0; pass < 2; pass++) {
                if (pass == 1) lazy.reset();
                for (int index = 0; index < streamed.frames().size(); index++) {
                    Path frame = streamed.frames().get(index);
                    lazy.update(Files.readAllBytes(frame));
                    long onDisk;
                    try (var entries = Files.list(frame.getParent())) { onDisk = entries.count(); }
                    assertEquals(1, onDisk);
                }
            }
        }
        assertArrayEquals(eager.digest(), lazy.digest());
        try (var entries = Files.list(root)) {
            assertEquals(0, entries.count());
        }
        Files.delete(root);
    }

    private static TimelapseCaptureSpec spec() {
        return TimelapseCaptureSpec.nightSky(
                2, 1_000, 1920, 1080, 8, 10_000_000, true);
    }

    private static NightSkyTimelapseSource.Source source() {
        float[] luma = new float[4 * 4];
        for (int index = 0; index < luma.length; index++) luma[index] = index / 15f;
        NightSkyTimelapseStacker.Stack stack = new NightSkyTimelapseStacker.Stack(
                500_000, luma, List.of(
                        new NightSkyTimelapseStacker.Shift(0, 0, 0, 0, 1),
                        new NightSkyTimelapseStacker.Shift(2_500_000, 2, 1, .01, .8)));
        return new NightSkyTimelapseSource.Source(List.of(
                new NightSkyTimelapseSource.Frame(0, 0, stack),
                new NightSkyTimelapseSource.Frame(1, 125_000, stack)), 125_000, 4, 4);
    }
}
