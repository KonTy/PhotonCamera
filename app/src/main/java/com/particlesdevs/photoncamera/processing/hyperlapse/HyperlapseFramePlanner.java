package com.particlesdevs.photoncamera.processing.hyperlapse;

import java.util.Arrays;

/**
 * Banded dynamic-programming frame selector for first-person hyperlapse.
 *
 * <p>The caller supplies content-matching costs for a frame pair
 * {@code [from][stride - 1]}. Stride and acceleration penalties reproduce the
 * two-term temporal regularizer; visual geometry and image warping remain
 * separate {@code MotionSource}/{@code render} concerns.
 */
public final class HyperlapseFramePlanner {
    private final double speedWeight;
    private final double accelerationWeight;
    private final double impossibleCost;

    public HyperlapseFramePlanner(double speedWeight, double accelerationWeight) {
        this(speedWeight, accelerationWeight, Double.POSITIVE_INFINITY);
    }

    public HyperlapseFramePlanner(double speedWeight, double accelerationWeight,
                                  double impossibleCost) {
        if (!Double.isFinite(speedWeight) || speedWeight < 0
                || !Double.isFinite(accelerationWeight) || accelerationWeight < 0
                || impossibleCost < 0) {
            throw new IllegalArgumentException("Hyperlapse costs must be finite and non-negative");
        }
        this.speedWeight = speedWeight;
        this.accelerationWeight = accelerationWeight;
        this.impossibleCost = impossibleCost;
    }

    public Plan select(double[][] matchingCost, int targetStride, int maxStride) {
        if (matchingCost == null || matchingCost.length < 2)
            throw new IllegalArgumentException("At least two hyperlapse input frames are required");
        if (targetStride < 1 || targetStride > maxStride || maxStride < 1)
            throw new IllegalArgumentException("Invalid hyperlapse stride band");
        int frameCount = matchingCost.length;
        double[][] score = new double[frameCount][maxStride + 1];
        int[][] previousGap = new int[frameCount][maxStride + 1];
        for (double[] row : score) Arrays.fill(row, Double.POSITIVE_INFINITY);
        for (int[] row : previousGap) Arrays.fill(row, -1);

        for (int stride = 1; stride <= Math.min(maxStride, frameCount - 1); stride++) {
            double visual = cost(matchingCost, 0, stride);
            if (!Double.isFinite(visual)) continue;
            score[stride][stride] = visual + speedPenalty(stride, targetStride);
            previousGap[stride][stride] = 0;
        }

        for (int to = 1; to < frameCount; to++) {
            for (int stride = 1; stride <= Math.min(maxStride, to); stride++) {
                int from = to - stride;
                double visual = cost(matchingCost, from, stride);
                if (!Double.isFinite(visual)) continue;
                double best = Double.POSITIVE_INFINITY;
                int bestGap = -1;
                if (from == 0) {
                    best = score[to][stride];
                    bestGap = 0;
                } else {
                    for (int prior = 1; prior <= Math.min(maxStride, from); prior++) {
                        double priorScore = score[from][prior];
                        if (!Double.isFinite(priorScore)) continue;
                        double candidate = priorScore + visual
                                + speedPenalty(stride, targetStride)
                                + accelerationPenalty(prior, stride);
                        if (candidate < best) {
                            best = candidate;
                            bestGap = prior;
                        }
                    }
                }
                if (bestGap >= 0 && best < score[to][stride]) {
                    score[to][stride] = best;
                    previousGap[to][stride] = bestGap;
                }
            }
        }

        int finalFrame = frameCount - 1;
        double bestScore = Double.POSITIVE_INFINITY;
        int finalGap = -1;
        for (int gap = 1; gap <= maxStride; gap++) {
            if (score[finalFrame][gap] < bestScore) {
                bestScore = score[finalFrame][gap];
                finalGap = gap;
            }
        }
        if (finalGap < 0)
            throw new IllegalArgumentException("No hyperlapse path reaches the final frame");

        int[] reverse = new int[frameCount];
        int count = 0;
        for (int frame = finalFrame, gap = finalGap; frame > 0;) {
            reverse[count++] = frame;
            int priorGap = previousGap[frame][gap];
            if (priorGap < 0) throw new IllegalStateException("Broken hyperlapse path");
            int priorFrame = frame - gap;
            if (priorFrame == 0) break;
            frame = priorFrame;
            gap = priorGap;
        }
        reverse[count++] = 0;
        int[] selected = new int[count];
        for (int i = 0; i < count; i++) selected[i] = reverse[count - 1 - i];
        return new Plan(selected, bestScore);
    }

    private double cost(double[][] matchingCost, int from, int stride) {
        if (from < 0 || from >= matchingCost.length)
            return impossibleCost;
        double[] row = matchingCost[from];
        if (row == null || stride < 1 || stride > row.length)
            return impossibleCost;
        double value = row[stride - 1];
        if (!Double.isFinite(value) || value < 0) return impossibleCost;
        return value;
    }

    private double speedPenalty(int stride, int targetStride) {
        int delta = stride - targetStride;
        return speedWeight * delta * delta;
    }

    private double accelerationPenalty(int previous, int current) {
        int delta = current - previous;
        return accelerationWeight * delta * delta;
    }

    public record Plan(int[] selectedFrames, double cost) {
        public Plan {
            selectedFrames = selectedFrames.clone();
            if (selectedFrames.length < 2
                    || selectedFrames[0] != 0
                    || !Double.isFinite(cost)) {
                throw new IllegalArgumentException("Invalid hyperlapse path");
            }
            for (int i = 1; i < selectedFrames.length; i++) {
                if (selectedFrames[i] <= selectedFrames[i - 1])
                    throw new IllegalArgumentException("Hyperlapse path is not increasing");
            }
        }

        @Override public int[] selectedFrames() {
            return selectedFrames.clone();
        }
    }
}
