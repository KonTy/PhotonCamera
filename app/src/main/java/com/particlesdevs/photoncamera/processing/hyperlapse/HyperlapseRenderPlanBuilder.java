package com.particlesdevs.photoncamera.processing.hyperlapse;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/** Joins visual motion, path selection and bounded stabilization corrections. */
public final class HyperlapseRenderPlanBuilder {
    public record Config(
            int targetStride,
            int maxStride,
            int maxShiftPixels,
            double minimumConfidence,
            double speedWeight,
            double accelerationWeight,
            int smoothingRadius,
            double maxTranslationPixels,
            double maxRotationRadians,
            double maxScaleDelta) {
        public Config {
            if (targetStride < 1 || maxStride < targetStride || maxShiftPixels < 0
                    || !finiteUnit(minimumConfidence)
                    || speedWeight < 0 || !Double.isFinite(speedWeight)
                    || accelerationWeight < 0 || !Double.isFinite(accelerationWeight)
                    || smoothingRadius < 0 || maxTranslationPixels < 0
                    || !Double.isFinite(maxTranslationPixels)
                    || maxRotationRadians < 0 || !Double.isFinite(maxRotationRadians)
                    || maxScaleDelta < 0 || !Double.isFinite(maxScaleDelta)
                    || maxScaleDelta >= 1) {
                throw new IllegalArgumentException("Invalid hyperlapse render plan configuration");
            }
        }

        private static boolean finiteUnit(double value) {
            return Double.isFinite(value) && value >= 0 && value <= 1;
        }
    }

    public record Plan(int[] sourceFrames,
                       List<HyperlapsePathSmoother.Affine2D> corrections,
                       double cost) {
        public Plan {
            sourceFrames = sourceFrames == null ? null : sourceFrames.clone();
            corrections = List.copyOf(corrections);
            if (sourceFrames == null || sourceFrames.length < 2
                    || corrections.size() != sourceFrames.length
                    || !Double.isFinite(cost)) {
                throw new IllegalArgumentException("Invalid hyperlapse render plan");
            }
        }

        @Override public int[] sourceFrames() {
            return sourceFrames.clone();
        }
    }

    private HyperlapseRenderPlanBuilder() {}

    public static Plan build(List<HyperlapseMotionEstimator.Frame> frames, Config config) {
        return build(frames, config, () -> false);
    }

    public static Plan build(List<HyperlapseMotionEstimator.Frame> frames, Config config,
                             BooleanSupplier cancelled) {
        if (config == null)
            throw new IllegalArgumentException("Hyperlapse render plan configuration is required");
        java.util.Objects.requireNonNull(cancelled);
        requireNotCancelled(cancelled);
        if (config.maxStride() == 1) {
            HyperlapseMotionEstimator.AdjacentAnalysis analysis =
                    HyperlapseMotionEstimator.analyzeAdjacent(
                            frames, config.maxShiftPixels(),
                            config.minimumConfidence(), cancelled);
            requireNotCancelled(cancelled);
            List<HyperlapsePathSmoother.Affine2D> corrections =
                    HyperlapsePathSmoother.smooth(analysis.path().poses(),
                            config.smoothingRadius(), config.maxTranslationPixels(),
                            config.maxRotationRadians(), config.maxScaleDelta());
            return new Plan(analysis.selectedFrames(), corrections, 0d);
        }
        double[][] costs = HyperlapseMotionEstimator.matchingCosts(
                frames, config.maxStride(), config.maxShiftPixels(),
                config.minimumConfidence(), cancelled);
        HyperlapseMotionEstimator.MotionPath motion =
                HyperlapseMotionEstimator.cumulativePath(
                        frames, config.maxShiftPixels(), config.minimumConfidence(), cancelled);
        if (!motion.complete())
            throw new IllegalStateException("Hyperlapse motion path contains unreliable transitions");
        HyperlapseFramePlanner.Plan selected =
                new HyperlapseFramePlanner(config.speedWeight(), config.accelerationWeight())
                        .select(costs, config.targetStride(), config.maxStride());

        List<HyperlapsePathSmoother.CameraPose> selectedPoses = new ArrayList<>();
        for (int frame : selected.selectedFrames()) selectedPoses.add(motion.poses().get(frame));
        List<HyperlapsePathSmoother.Affine2D> corrections =
                HyperlapsePathSmoother.smooth(selectedPoses, config.smoothingRadius(),
                        config.maxTranslationPixels(), config.maxRotationRadians(),
                        config.maxScaleDelta());
        return new Plan(selected.selectedFrames(), corrections, selected.cost());
    }

    private static void requireNotCancelled(BooleanSupplier cancelled) {
        if (cancelled.getAsBoolean())
            throw new IllegalStateException("Hyperlapse rendering cancelled");
    }
}
