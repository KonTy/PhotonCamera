package com.particlesdevs.photoncamera.processing.hyperlapse;

import com.particlesdevs.photoncamera.capture.TimelapseCaptureSpec;
import com.particlesdevs.photoncamera.processing.encoder.TimelapseMovieEncoder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.ArrayList;
import java.util.function.BooleanSupplier;

/** Canonical source-to-output hyperlapse job. No Camera2 or capture lifecycle owns this class. */
public final class HyperlapseMoviePipeline {
    public record Sampling(long intervalUs, int analysisWidth, int analysisHeight,
                           int maxFrames) {
        public Sampling {
            if (intervalUs <= 0 || analysisWidth <= 0 || analysisHeight <= 0
                    || maxFrames < 2) {
                throw new IllegalArgumentException("Invalid hyperlapse sampling configuration");
            }
        }
    }

    public record Output(int width, int height, int fps, int bitrateBps, boolean hevc) {
        public Output {
            if (width <= 0 || height <= 0 || (width & 1) != 0 || (height & 1) != 0
                    || fps <= 0 || fps > 120 || bitrateBps <= 0
                    || bitrateBps > TimelapseCaptureSpec.MAX_BITRATE_BPS) {
                throw new IllegalArgumentException("Invalid hyperlapse output configuration");
            }
        }
    }

    @FunctionalInterface
    interface Encoder {
        Path encode(TimelapseCaptureSpec spec, List<Path> frames,
                    List<HyperlapsePathSmoother.Affine2D> corrections,
                    Path output, BooleanSupplier cancelled) throws Exception;
    }

    private static final int ENCODE_RETRIES = 2;

    private HyperlapseMoviePipeline() {}

    public static Path encode(
            Path sourceVideo, Path output, Path scratchRoot,
            Sampling sampling, HyperlapseRenderPlanBuilder.Config planning,
            Output render, BooleanSupplier cancelled) throws Exception {
        return encode(sourceVideo, output, scratchRoot, sampling, planning, render,
                List.of(), cancelled);
    }

    public static Path encode(
            Path sourceVideo, Path output, Path scratchRoot,
            Sampling sampling, HyperlapseRenderPlanBuilder.Config planning,
            Output render, List<HyperlapseGyroPath.Sample> gyro,
            BooleanSupplier cancelled) throws Exception {
        Objects.requireNonNull(sourceVideo);
        Objects.requireNonNull(cancelled);
        try (HyperlapseVideoSource source = new HyperlapseVideoSource(sourceVideo)) {
            return encode(source, output, scratchRoot, sampling, planning, render,
                    gyro, cancelled, TimelapseMovieEncoder::encodeStabilized);
        }
    }

    static Path encode(
            HyperlapseVideoSource source, Path output, Path scratchRoot,
            Sampling sampling, HyperlapseRenderPlanBuilder.Config planning,
            Output render, BooleanSupplier cancelled, Encoder encoder) throws Exception {
        return encode(source, output, scratchRoot, sampling, planning, render,
                List.of(), cancelled, encoder);
    }

    static Path encode(
            HyperlapseVideoSource source, Path output, Path scratchRoot,
            Sampling sampling, HyperlapseRenderPlanBuilder.Config planning,
            Output render, List<HyperlapseGyroPath.Sample> gyro,
            BooleanSupplier cancelled, Encoder encoder) throws Exception {
        Objects.requireNonNull(source);
        Objects.requireNonNull(output);
        Objects.requireNonNull(scratchRoot);
        Objects.requireNonNull(sampling);
        Objects.requireNonNull(planning);
        Objects.requireNonNull(render);
        Objects.requireNonNull(gyro);
        Objects.requireNonNull(cancelled);
        Objects.requireNonNull(encoder);
        if (Files.exists(output))
            throw new IOException("Hyperlapse output already exists: " + output);
        requireNotCancelled(cancelled);
        render = oriented(render, source.rotationDegrees());
        HyperlapseVideoSource.VideoPlan videoPlan = source.plan(
                sampling.intervalUs(), sampling.analysisWidth(), sampling.analysisHeight(),
                sampling.maxFrames(), planning, cancelled);
        requireNotCancelled(cancelled);
        try (HyperlapseVideoSource.Materialized materialized =
                     source.streamSelected(videoPlan.selectedTimestampsUs(),
                             render.width(), render.height(), scratchRoot, cancelled)) {
            requireNotCancelled(cancelled);
            HyperlapseRenderPlanBuilder.Plan plan = videoPlan.renderPlan();
            TimelapseCaptureSpec spec = TimelapseCaptureSpec.hyperlapse(
                    plan.sourceFrames().length, render.width(), render.height(),
                    render.fps(), render.bitrateBps(), render.hevc());
            try {
                // Gyro roll only: yaw and pitch axes are not mapped to the held orientation.
                List<HyperlapsePathSmoother.Affine2D> corrections =
                        HyperlapseGyroPath.combine(
                                scaleCorrections(plan.corrections(), sampling.analysisWidth(),
                                        sampling.analysisHeight(), render.width(), render.height()),
                                gyro, videoPlan.selectedTimestampsUs());
                Path encoded = null;
                for (int attempt = 0; ; attempt++) {
                    try {
                        encoded = encoder.encode(spec, materialized.frames(),
                                corrections, output, cancelled);
                        break;
                    } catch (IllegalStateException | java.io.UncheckedIOException error) {
                        // A reclaimed or failed codec must not cost the whole render: the plan and
                        // corrections are kept, so only the encode pass runs again.
                        if (cancelled.getAsBoolean() || attempt >= ENCODE_RETRIES) throw error;
                        Files.deleteIfExists(output);
                    }
                }
                if (encoded == null)
                    throw new IllegalStateException("Hyperlapse encoder returned no output");
                if (cancelled.getAsBoolean()) {
                    Files.deleteIfExists(encoded);
                    throw new IllegalStateException("Hyperlapse rendering cancelled");
                }
                return encoded;
            } catch (Exception error) {
                try {
                    Files.deleteIfExists(output);
                } catch (IOException cleanup) {
                    error.addSuppressed(cleanup);
                }
                throw error;
            }
        }
    }

    /** The output keeps the displayed aspect: a portrait source gives a portrait result. */
    static Output oriented(Output render, int rotation) {
        if (rotation % 180 == 0) return render;
        return new Output(render.height(), render.width(), render.fps(),
                render.bitrateBps(), render.hevc());
    }

    private static void requireNotCancelled(BooleanSupplier cancelled) {
        if (cancelled.getAsBoolean())
            throw new IllegalStateException("Hyperlapse rendering cancelled");
    }

    static List<HyperlapsePathSmoother.Affine2D> scaleCorrections(
            List<HyperlapsePathSmoother.Affine2D> source,
            int sourceWidth, int sourceHeight, int outputWidth, int outputHeight) {
        double scaleX = (double) outputWidth / sourceWidth;
        double scaleY = (double) outputHeight / sourceHeight;
        List<HyperlapsePathSmoother.Affine2D> scaled = new ArrayList<>(source.size());
        for (HyperlapsePathSmoother.Affine2D correction : source)
            scaled.add(new HyperlapsePathSmoother.Affine2D(
                    correction.m00(), correction.m01(),
                    correction.m10(), correction.m11(),
                    correction.tx() * scaleX, correction.ty() * scaleY));
        return List.copyOf(scaled);
    }
}
