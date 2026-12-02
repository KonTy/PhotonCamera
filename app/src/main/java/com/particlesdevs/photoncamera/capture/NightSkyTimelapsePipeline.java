package com.particlesdevs.photoncamera.capture;

import com.particlesdevs.photoncamera.processing.NightStackResult;
import com.particlesdevs.photoncamera.processing.encoder.TimelapseMovieEncoder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/** Offline host/source path for grouped Night-sky stills to one movie. */
public final class NightSkyTimelapsePipeline {
    @FunctionalInterface
    interface Encoder {
        Path encode(TimelapseCaptureSpec spec, List<Path> frames,
                    Path output, BooleanSupplier cancelled) throws Exception;
    }

    private NightSkyTimelapsePipeline() {}

    public static Path encode(Path index, Path output, Path scratchRoot,
                              TimelapseCaptureSpec spec, int maxShiftPixels,
                              BooleanSupplier cancelled) throws Exception {
        try {
            NightSkyTimelapseSource.Source source =
                    NightSkyTimelapseSource.load(index, maxShiftPixels);
            return encode(source, output, scratchRoot, spec, cancelled,
                    TimelapseMovieEncoder::encode);
        } catch (Exception error) {
            throw error;
        }
    }

    static Path encode(NightSkyTimelapseSource.Source source, Path output,
                       Path scratchRoot, TimelapseCaptureSpec spec,
                       BooleanSupplier cancelled, Encoder encoder) throws Exception {
        Objects.requireNonNull(source);
        Objects.requireNonNull(output);
        Objects.requireNonNull(scratchRoot);
        Objects.requireNonNull(spec);
        Objects.requireNonNull(cancelled);
        Objects.requireNonNull(encoder);
        if (!spec.nightSky())
            throw new IllegalArgumentException("Night-sky pipeline requires a Night-sky spec");
        if (Files.exists(output))
            throw new IOException("Night-sky output already exists: " + output);
        if (source.frames().size() != spec.frameCount())
            throw new IllegalArgumentException("Night-sky source frame count does not match spec");
        long expectedFrameDuration = 1_000_000L / spec.outputFps();
        if (source.frameDurationUs() != expectedFrameDuration)
            throw new IllegalArgumentException("Night-sky movie PTS does not match output FPS");
        if (cancelled.getAsBoolean())
            throw new IllegalStateException("Night-sky rendering cancelled");

        Path manifest = null;
        try (NightSkyTimelapseSource.Materialized materialized =
                     NightSkyTimelapseSource.materialize(source, scratchRoot, 92)) {
            if (cancelled.getAsBoolean())
                throw new IllegalStateException("Night-sky rendering cancelled");
            TimelapseCaptureSession session = new TimelapseCaptureSession(spec);
            for (int index = 0; index < materialized.frames().size(); index++) {
                NightSkyTimelapseSource.Frame frame = source.frames().get(index);
                List<Long> timestamps = frame.stack().shifts().stream()
                        .map(NightSkyTimelapseStacker.Shift::captureMidUs).toList();
                session.accept(materialized.frames().get(index),
                        new NightStackResult(true, frame.stack().contributors(), timestamps));
            }
            if (!session.beginRendering())
                throw new IllegalStateException("Night-sky render ownership is incomplete");
            Path encoded = encoder.encode(spec, materialized.frames(), output, cancelled);
            if (encoded == null)
                throw new IllegalStateException("Night-sky encoder returned no output");
            if (cancelled.getAsBoolean())
                throw new IllegalStateException("Night-sky rendering cancelled");
            manifest = NightSkyTimelapseManifest.write(session, encoded);
            if (cancelled.getAsBoolean())
                throw new IllegalStateException("Night-sky rendering cancelled");
            return encoded;
        } catch (Exception error) {
            IOException cleanup = cleanup(output, manifest);
            if (cleanup != null) error.addSuppressed(cleanup);
            throw error;
        }
    }

    private static IOException cleanup(Path output, Path manifest) {
        IOException failure = null;
        for (Path path : new Path[]{manifest, output}) {
            if (path == null) continue;
            try {
                Files.deleteIfExists(path);
            } catch (IOException error) {
                if (failure == null) failure = error;
                else failure.addSuppressed(error);
            }
        }
        return failure;
    }
}
