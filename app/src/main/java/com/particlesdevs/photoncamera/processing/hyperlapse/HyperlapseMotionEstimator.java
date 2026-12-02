package com.particlesdevs.photoncamera.processing.hyperlapse;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * Conservative visual translation estimator for pre-downsampled luma frames.
 *
 * <p>This is a host-testable motion source, not a homography solver or physical
 * camera calibration. Unreliable matches stay visible to the planner instead
 * of being silently substituted with an identity pose.
 */
public final class HyperlapseMotionEstimator {
    private static final double MIN_TEXTURE_VARIANCE = 1.0e-8;

    public static final class Frame {
        private final int width;
        private final int height;
        private final float[] luminance;

        Frame(int width, int height, float[] luminance) {
            if (luminance == null || requirePixelCount(width, height) != luminance.length) {
                throw new IllegalArgumentException("Invalid hyperlapse frame dimensions");
            }
            float[] copy = luminance.clone();
            for (float value : copy) {
                if (!Float.isFinite(value) || value < 0 || value > 1)
                    throw new IllegalArgumentException("Hyperlapse luma must be finite in [0,1]");
            }
            this.width = width;
            this.height = height;
            this.luminance = copy;
        }

        public static Frame fromLuminance(int width, int height, float[] luminance) {
            return new Frame(width, height, luminance);
        }

        public static Frame fromArgb(int[] pixels, int width, int height) {
            if (pixels == null || requirePixelCount(width, height) != pixels.length)
                throw new IllegalArgumentException("Invalid hyperlapse ARGB frame");
            float[] luma = new float[pixels.length];
            for (int index = 0; index < pixels.length; index++) {
                int pixel = pixels[index];
                double red = (pixel >>> 16) & 0xff;
                double green = (pixel >>> 8) & 0xff;
                double blue = pixel & 0xff;
                luma[index] = (float) ((0.2126 * red + 0.7152 * green + 0.0722 * blue) / 255);
            }
            return new Frame(width, height, luma);
        }

        public int width() {
            return width;
        }

        public int height() {
            return height;
        }

        public float[] luminance() {
            return luminance.clone();
        }

        private float sample(int x, int y) {
            return luminance[y * width + x];
        }
    }

    public record Estimate(double xPixels, double yPixels, double matchingCost,
                           double confidence) {
        public Estimate {
            if (!Double.isFinite(xPixels) || !Double.isFinite(yPixels)
                    || Double.isNaN(matchingCost) || matchingCost < 0
                    || !Double.isFinite(confidence) || confidence < 0 || confidence > 1) {
                throw new IllegalArgumentException("Invalid hyperlapse motion estimate");
            }
        }

        public boolean reliable(double minimumConfidence) {
            if (!Double.isFinite(minimumConfidence)
                    || minimumConfidence < 0 || minimumConfidence > 1) {
                throw new IllegalArgumentException("Invalid hyperlapse confidence threshold");
            }
            return Double.isFinite(matchingCost) && confidence >= minimumConfidence;
        }
    }

    public record MotionPath(List<HyperlapsePathSmoother.CameraPose> poses,
                             List<Boolean> reliableTransitions) {
        public MotionPath {
            poses = List.copyOf(poses);
            reliableTransitions = List.copyOf(reliableTransitions);
            if (poses.isEmpty() || reliableTransitions.size() != poses.size() - 1)
                throw new IllegalArgumentException("Invalid hyperlapse motion path");
        }

        public boolean complete() {
            return reliableTransitions.stream().allMatch(Boolean::booleanValue);
        }
    }

    public record AdjacentAnalysis(MotionPath path, int[] selectedFrames) {
        public AdjacentAnalysis {
            path = java.util.Objects.requireNonNull(path);
            selectedFrames = selectedFrames == null ? null : selectedFrames.clone();
            if (selectedFrames == null || selectedFrames.length < 2
                    || selectedFrames.length != path.poses().size())
                throw new IllegalArgumentException("Invalid adjacent hyperlapse analysis");
        }

        @Override public int[] selectedFrames() {
            return selectedFrames.clone();
        }
    }

    private HyperlapseMotionEstimator() {}

    public static Estimate estimate(Frame source, Frame target, int maxShiftPixels) {
        return estimate(source, target, maxShiftPixels, () -> false);
    }

    static Estimate estimate(Frame source, Frame target, int maxShiftPixels,
                             BooleanSupplier cancelled) {
        requirePair(source, target, maxShiftPixels);
        requireNotCancelled(cancelled);
        int sampleWidth = source.width - 2 * maxShiftPixels;
        int sampleHeight = source.height - 2 * maxShiftPixels;
        int count = sampleWidth * sampleHeight;

        double sum = 0;
        double squared = 0;
        for (int y = maxShiftPixels; y < maxShiftPixels + sampleHeight; y++) {
            for (int x = maxShiftPixels; x < maxShiftPixels + sampleWidth; x++) {
                double value = source.sample(x, y);
                sum += value;
                squared += value * value;
            }
        }
        double mean = sum / count;
        double variance = Math.max(0, squared / count - mean * mean);
        if (variance < MIN_TEXTURE_VARIANCE)
            return new Estimate(0, 0, Double.POSITIVE_INFINITY, 0);

        double best = Double.POSITIVE_INFINITY;
        double second = Double.POSITIVE_INFINITY;
        int bestX = 0;
        int bestY = 0;
        for (int shiftY = -maxShiftPixels; shiftY <= maxShiftPixels; shiftY++) {
            requireNotCancelled(cancelled);
            for (int shiftX = -maxShiftPixels; shiftX <= maxShiftPixels; shiftX++) {
                double cost = 0;
                for (int y = maxShiftPixels; y < maxShiftPixels + sampleHeight; y++) {
                    for (int x = maxShiftPixels; x < maxShiftPixels + sampleWidth; x++) {
                        double delta = source.sample(x, y)
                                - target.sample(x + shiftX, y + shiftY);
                        cost += Math.abs(delta);
                    }
                }
                cost /= count;
                long distance = (long) shiftX * shiftX + (long) shiftY * shiftY;
                long bestDistance = (long) bestX * bestX + (long) bestY * bestY;
                if (cost < best - 1.0e-12
                        || (Math.abs(cost - best) <= 1.0e-12 && distance < bestDistance)) {
                    second = best;
                    best = cost;
                    bestX = shiftX;
                    bestY = shiftY;
                } else if (cost < second) {
                    second = cost;
                }
            }
        }

        double contrast = Math.sqrt(variance);
        double fit = clamp(1 - best / Math.max(2 * contrast, 1.0e-9), 0, 1);
        double separation = Double.isInfinite(second)
                ? 1 : clamp((second - best) / Math.max(second, 1.0e-9), 0, 1);
        double confidence = clamp((fit + separation) / 2, 0, 1);
        return new Estimate(bestX, bestY, best, confidence);
    }

    public static double[][] matchingCosts(List<Frame> frames, int maxStride,
                                           int maxShiftPixels, double minimumConfidence) {
        return matchingCosts(frames, maxStride, maxShiftPixels,
                minimumConfidence, () -> false);
    }

    static double[][] matchingCosts(List<Frame> frames, int maxStride,
                                    int maxShiftPixels, double minimumConfidence,
                                    BooleanSupplier cancelled) {
        requireFrames(frames);
        requireNotCancelled(cancelled);
        if (maxStride < 1 || !Double.isFinite(minimumConfidence)
                || minimumConfidence < 0 || minimumConfidence > 1) {
            throw new IllegalArgumentException("Invalid hyperlapse matching bounds");
        }
        double[][] costs = new double[frames.size()][maxStride];
        for (int from = 0; from < frames.size(); from++) {
            for (int stride = 1; stride <= maxStride; stride++) {
                int to = from + stride;
                if (to >= frames.size()) {
                    costs[from][stride - 1] = Double.POSITIVE_INFINITY;
                    continue;
                }
                Estimate estimate = estimate(frames.get(from), frames.get(to),
                        maxShiftPixels, cancelled);
                costs[from][stride - 1] = estimate.reliable(minimumConfidence)
                        ? estimate.matchingCost + 1 - estimate.confidence
                        : Double.POSITIVE_INFINITY;
            }
        }
        return costs;
    }

    public static MotionPath cumulativePath(List<Frame> frames, int maxShiftPixels,
                                            double minimumConfidence) {
        return cumulativePath(frames, maxShiftPixels, minimumConfidence, () -> false);
    }

    static MotionPath cumulativePath(List<Frame> frames, int maxShiftPixels,
                                     double minimumConfidence,
                                     BooleanSupplier cancelled) {
        requireFrames(frames);
        requireNotCancelled(cancelled);
        if (!Double.isFinite(minimumConfidence)
                || minimumConfidence < 0 || minimumConfidence > 1) {
            throw new IllegalArgumentException("Invalid hyperlapse confidence threshold");
        }
        List<HyperlapsePathSmoother.CameraPose> poses = new ArrayList<>();
        List<Boolean> transitions = new ArrayList<>();
        double x = 0;
        double y = 0;
        poses.add(new HyperlapsePathSmoother.CameraPose(x, y, 0, 1));
        for (int index = 1; index < frames.size(); index++) {
            Estimate estimate = estimate(frames.get(index - 1), frames.get(index),
                    maxShiftPixels, cancelled);
            boolean reliable = estimate.reliable(minimumConfidence);
            if (reliable) {
                x += estimate.xPixels;
                y += estimate.yPixels;
            }
            transitions.add(reliable);
            poses.add(new HyperlapsePathSmoother.CameraPose(x, y, 0, 1));
        }
        return new MotionPath(Collections.unmodifiableList(poses),
                Collections.unmodifiableList(transitions));
    }

    static AdjacentAnalysis analyzeAdjacent(List<Frame> frames, int maxShiftPixels,
                                            double minimumConfidence,
                                            BooleanSupplier cancelled) {
        requireFrames(frames);
        requireNotCancelled(cancelled);
        List<HyperlapsePathSmoother.CameraPose> poses = new ArrayList<>();
        List<Boolean> transitions = new ArrayList<>();
        double x = 0;
        double y = 0;
        poses.add(new HyperlapsePathSmoother.CameraPose(x, y, 0, 1));
        for (int index = 1; index < frames.size(); index++) {
            Estimate estimate = estimate(frames.get(index - 1), frames.get(index),
                    maxShiftPixels, cancelled);
            boolean reliable = estimate.reliable(minimumConfidence);
            if (reliable) {
                x += estimate.xPixels;
                y += estimate.yPixels;
            }
            transitions.add(reliable);
            poses.add(new HyperlapsePathSmoother.CameraPose(x, y, 0, 1));
        }
        MotionPath path = new MotionPath(poses, transitions);
        if (!path.complete())
            throw new IllegalStateException(
                    "Hyperlapse motion path contains unreliable transitions");
        int[] selected = new int[frames.size()];
        for (int index = 0; index < selected.length; index++) selected[index] = index;
        return new AdjacentAnalysis(path, selected);
    }

    private static void requireFrames(List<Frame> frames) {
        if (frames == null || frames.size() < 2)
            throw new IllegalArgumentException("At least two hyperlapse frames are required");
        if (frames.stream().anyMatch(frame -> frame == null))
            throw new IllegalArgumentException("Hyperlapse frames cannot be null");
    }

    private static void requirePair(Frame source, Frame target, int maxShiftPixels) {
        if (source == null || target == null)
            throw new IllegalArgumentException("Hyperlapse frame pair is required");
        if (maxShiftPixels < 0
                || 2L * maxShiftPixels >= Math.min(source.width, source.height))
            throw new IllegalArgumentException("Hyperlapse shift radius is too large");
        if (source.width != target.width || source.height != target.height)
            throw new IllegalArgumentException("Hyperlapse frames must have identical dimensions");
    }

    private static double clamp(double value, double minimum, double maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private static void requireNotCancelled(BooleanSupplier cancelled) {
        if (cancelled == null)
            throw new IllegalArgumentException("Hyperlapse cancellation source is required");
        if (cancelled.getAsBoolean())
            throw new IllegalStateException("Hyperlapse rendering cancelled");
    }

    private static int requirePixelCount(int width, int height) {
        long count = (long) width * height;
        if (width <= 0 || height <= 0 || count > Integer.MAX_VALUE)
            throw new IllegalArgumentException("Invalid hyperlapse frame dimensions");
        return (int) count;
    }
}
