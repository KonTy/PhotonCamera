package com.particlesdevs.photoncamera.processing.hyperlapse;


import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/**
 * Source-video sampler for hyperlapse analysis and exact selected-frame
 * materialization. Frame sampling is regular and explicit; it does not claim a
 * measured sensor cadence or a container's missing frame index.
 */
public final class HyperlapseVideoSource implements AutoCloseable {
    interface Decoder extends AutoCloseable {
        long durationUs() throws IOException;

        /** Clockwise display rotation of the source frames. */
        default int rotationDegrees() { return 0; }

        int[] argbAtTime(long timestampUs, int width, int height) throws IOException;

        void writeJpeg(long timestampUs, int width, int height, Path output,
                       int quality) throws IOException;

        @Override void close() throws IOException;
    }

    public record Sample(List<HyperlapseMotionEstimator.Frame> frames,
                         List<Long> timestampsUs) {
        public Sample {
            frames = List.copyOf(frames);
            timestampsUs = List.copyOf(timestampsUs);
            if (frames.size() != timestampsUs.size())
                throw new IllegalArgumentException("Hyperlapse sample lists do not match");
        }
    }

    public record VideoPlan(Sample sample, HyperlapseRenderPlanBuilder.Plan renderPlan,
                            List<Long> selectedTimestampsUs) {
        public VideoPlan {
            sample = Objects.requireNonNull(sample);
            renderPlan = Objects.requireNonNull(renderPlan);
            selectedTimestampsUs = List.copyOf(selectedTimestampsUs);
            if (selectedTimestampsUs.size() != renderPlan.sourceFrames().length)
                throw new IllegalArgumentException("Hyperlapse selected timestamps do not match");
        }
    }

    public static final class Materialized implements AutoCloseable {
        private final Path directory;
        private final List<Path> frames;

        private final boolean lazy;

        Materialized(Path directory, List<Path> frames) {
            this.directory = Objects.requireNonNull(directory);
            this.frames = List.copyOf(frames);
            this.lazy = false;
        }

        Materialized(Path directory, List<Path> frames, boolean lazy) {
            this.directory = Objects.requireNonNull(directory);
            this.frames = frames;
            this.lazy = lazy;
        }

        public List<Path> frames() {
            return frames;
        }

        @Override public void close() throws IOException {
            IOException failure = null;
            if (lazy) {
                try (var scratch = Files.list(directory)) {
                    for (Path leftover : (Iterable<Path>) scratch::iterator)
                        Files.deleteIfExists(leftover);
                }
                Files.deleteIfExists(directory);
                return;
            }
            for (Path frame : frames) {
                try {
                    Files.deleteIfExists(frame);
                } catch (IOException error) {
                    if (failure == null) failure = error;
                    else failure.addSuppressed(error);
                }
            }
            try {
                Files.deleteIfExists(directory);
            } catch (IOException error) {
                if (failure == null) failure = error;
                else failure.addSuppressed(error);
            }
            if (failure != null) throw failure;
        }
    }

    private final Decoder decoder;

    public HyperlapseVideoSource(Path source) throws IOException {
        if (source == null || !Files.isRegularFile(source))
            throw new IOException("Hyperlapse source video is missing: " + source);
        decoder = new HyperlapseSequentialDecoder(source);
    }

    HyperlapseVideoSource(Decoder decoder) {
        this.decoder = Objects.requireNonNull(decoder);
    }

    public Sample sample(long intervalUs, int width, int height, int maxFrames)
            throws IOException {
        return sample(intervalUs, width, height, maxFrames, () -> false);
    }

    public Sample sample(long intervalUs, int width, int height, int maxFrames,
                         BooleanSupplier cancelled) throws IOException {
        requireSample(intervalUs, width, height, maxFrames);
        Objects.requireNonNull(cancelled);
        long duration = decoder.durationUs();
        if (duration <= 0)
            throw new IOException("Hyperlapse source duration is unavailable");
        long count = (duration + intervalUs - 1) / intervalUs;
        if (count > maxFrames) {
            // Never refuse after capture: widen the analysis stride to fit the frame budget.
            intervalUs = (duration + maxFrames - 1) / maxFrames;
            count = (duration + intervalUs - 1) / intervalUs;
        }
        if (count < 2)
            throw new IOException("Hyperlapse source has fewer than two sampled frames");
        List<HyperlapseMotionEstimator.Frame> frames = new ArrayList<>();
        List<Long> timestamps = new ArrayList<>();
        for (long index = 0; index < count; index++) {
            requireNotCancelled(cancelled);
            long timestamp = index * intervalUs;
            if (timestamp >= duration) break;
            frames.add(HyperlapseMotionEstimator.Frame.fromArgb(
                    decoder.argbAtTime(timestamp, width, height), width, height));
            timestamps.add(timestamp);
        }
        if (frames.size() < 2)
            throw new IOException("Hyperlapse source did not yield two sampled frames");
        return new Sample(frames, timestamps);
    }

    int rotationDegrees() {
        return decoder.rotationDegrees();
    }

    public VideoPlan plan(long intervalUs, int analysisWidth, int analysisHeight,
                          int maxFrames, HyperlapseRenderPlanBuilder.Config config)
            throws IOException {
        return plan(intervalUs, analysisWidth, analysisHeight, maxFrames, config,
                () -> false);
    }

    public VideoPlan plan(long intervalUs, int analysisWidth, int analysisHeight,
                          int maxFrames, HyperlapseRenderPlanBuilder.Config config,
                          BooleanSupplier cancelled) throws IOException {
        Objects.requireNonNull(cancelled);
        Sample sample = sample(intervalUs, analysisWidth, analysisHeight,
                maxFrames, cancelled);
        HyperlapseRenderPlanBuilder.Plan plan =
                HyperlapseRenderPlanBuilder.build(sample.frames(), config, cancelled);
        int[] selected = plan.sourceFrames();
        List<Long> timestamps = new ArrayList<>(selected.length);
        for (int frame : selected) timestamps.add(sample.timestampsUs().get(frame));
        return new VideoPlan(sample, plan, timestamps);
    }

    public Materialized materializeSelected(
            List<Long> timestampsUs, int width, int height, Path scratchRoot)
            throws IOException {
        return materializeSelected(
                timestampsUs, width, height, scratchRoot, () -> false);
    }

    public Materialized materializeSelected(
            List<Long> timestampsUs, int width, int height, Path scratchRoot,
            BooleanSupplier cancelled) throws IOException {
        Objects.requireNonNull(cancelled);
        if (timestampsUs == null || timestampsUs.size() < 2)
            throw new IllegalArgumentException("At least two hyperlapse frames must be selected");
        if (width <= 0 || height <= 0)
            throw new IllegalArgumentException("Invalid hyperlapse output dimensions");
        Objects.requireNonNull(scratchRoot);
        Files.createDirectories(scratchRoot);
        Path directory = Files.createTempDirectory(scratchRoot, "hyperlapse-");
        List<Path> created = new ArrayList<>(timestampsUs.size());
        try {
            for (int index = 0; index < timestampsUs.size(); index++) {
                requireNotCancelled(cancelled);
                Path frame = directory.resolve(String.format(
                        java.util.Locale.ROOT, "frame-%06d.jpg", index));
                decoder.writeJpeg(timestampsUs.get(index), width, height, frame, 92);
                created.add(frame);
            }
            return new Materialized(directory, created);
        } catch (IOException | RuntimeException error) {
            IOException cleanup = cleanupCreated(directory, created);
            if (cleanup != null) error.addSuppressed(cleanup);
            throw error;
        }
    }

    /**
     * Lazily decodes each selected frame to a scratch JPEG when first read in order and deletes the
     * previous one, so disk use stays at one frame regardless of output length.
     */
    public Materialized streamSelected(
            List<Long> timestampsUs, int width, int height, Path scratchRoot,
            BooleanSupplier cancelled) throws IOException {
        Objects.requireNonNull(cancelled);
        if (timestampsUs == null || timestampsUs.size() < 2)
            throw new IllegalArgumentException("At least two hyperlapse frames must be selected");
        if (width <= 0 || height <= 0)
            throw new IllegalArgumentException("Invalid hyperlapse output dimensions");
        Files.createDirectories(scratchRoot);
        Path directory = Files.createTempDirectory(scratchRoot, "hyperlapse-");
        List<Long> times = List.copyOf(timestampsUs);
        List<Path> lazy = new java.util.AbstractList<>() {
            private int lastIndex = -1;
            @Override public int size() { return times.size(); }
            @Override public Path get(int index) {
                try {
                    requireNotCancelled(cancelled);
                    Path frame = directory.resolve(String.format(
                            java.util.Locale.ROOT, "frame-%06d.jpg", index));
                    if (index != lastIndex) {
                        if (lastIndex >= 0) Files.deleteIfExists(directory.resolve(String.format(
                                java.util.Locale.ROOT, "frame-%06d.jpg", lastIndex)));
                        decoder.writeJpeg(times.get(index), width, height, frame, 92);
                        lastIndex = index;
                    }
                    return frame;
                } catch (IOException error) {
                    throw new java.io.UncheckedIOException(error);
                }
            }
        };
        return new Materialized(directory, lazy, true);
    }

    @Override public void close() throws IOException {
        decoder.close();
    }

    private static void requireSample(long intervalUs, int width, int height, int maxFrames) {
        if (intervalUs <= 0 || width <= 0 || height <= 0 || maxFrames < 2)
            throw new IllegalArgumentException("Invalid hyperlapse sampling request");
    }

    private static IOException cleanupCreated(Path directory, List<Path> created) {
        IOException failure = null;
        for (Path path : created) {
            try {
                Files.deleteIfExists(path);
            } catch (IOException error) {
                if (failure == null) failure = error;
                else failure.addSuppressed(error);
            }
        }
        try {
            Files.deleteIfExists(directory);
        } catch (IOException error) {
            if (failure == null) failure = error;
            else failure.addSuppressed(error);
        }
        return failure;
    }

    private static void requireNotCancelled(BooleanSupplier cancelled) {
        if (cancelled.getAsBoolean())
            throw new IllegalStateException("Hyperlapse rendering cancelled");
    }
}
