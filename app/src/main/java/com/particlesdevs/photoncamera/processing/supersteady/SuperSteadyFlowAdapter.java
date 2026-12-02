package com.particlesdevs.photoncamera.processing.supersteady;

import com.particlesdevs.photoncamera.processing.ml.FlowNetNcnnProcessor;

import java.nio.FloatBuffer;
import java.util.Arrays;

/**
 * Bounded robust reduction of maintained dense FlowNet output into the global
 * translation/rotation evidence consumed by the Super Steady estimator.
 */
public final class SuperSteadyFlowAdapter {
    private static final int MAX_SAMPLED_VECTORS = 2048;

    private SuperSteadyFlowAdapter() {}

    public static SuperSteadyMotion.OpticalFlow fromFlowNet(
            FlowNetNcnnProcessor.FlowResult result,
            String timestampDomain,
            long frameSequence,
            long referenceFrameSequence,
            long timestampNs,
            long referenceTimestampNs) {
        if (result == null) throw new IllegalArgumentException("result is required");
        return summarize(
                result.asFloatBuffer(),
                result.width,
                result.height,
                timestampDomain,
                frameSequence,
                referenceFrameSequence,
                timestampNs,
                referenceTimestampNs,
                "FlowNetNcnnProcessor");
    }

    static SuperSteadyMotion.OpticalFlow summarize(
            FloatBuffer denseField,
            int width,
            int height,
            String timestampDomain,
            long frameSequence,
            long referenceFrameSequence,
            long timestampNs,
            long referenceTimestampNs,
            String estimatorId) {
        if (denseField == null || width <= 0 || height <= 0) {
            throw new IllegalArgumentException("valid dense flow field is required");
        }
        FloatBuffer view = denseField.asReadOnlyBuffer();
        view.rewind();
        int pixelCount = Math.multiplyExact(width, height);
        if (view.remaining() < pixelCount * 2) {
            throw new IllegalArgumentException("dense flow buffer is too small");
        }
        int stride = Math.max(1, pixelCount / MAX_SAMPLED_VECTORS);
        float[] x = new float[MAX_SAMPLED_VECTORS];
        float[] y = new float[MAX_SAMPLED_VECTORS];
        int finiteCount = 0;
        for (int pixel = 0; pixel < pixelCount && finiteCount < x.length; pixel += stride) {
            float fx = view.get(pixel * 2);
            float fy = view.get(pixel * 2 + 1);
            if (Float.isFinite(fx) && Float.isFinite(fy)) {
                x[finiteCount] = fx;
                y[finiteCount] = fy;
                finiteCount++;
            }
        }
        if (finiteCount == 0) {
            return new SuperSteadyMotion.OpticalFlow(
                    timestampNs,
                    referenceTimestampNs,
                    frameSequence,
                    referenceFrameSequence,
                    timestampDomain,
                    0.0, 0.0, 0.0, 0.0, 0.0,
                    width, height, estimatorId);
        }
        double medianX = median(x, finiteCount);
        double medianY = median(y, finiteCount);
        double[] rotations = new double[finiteCount];
        int inliers = 0;
        int rotationCount = 0;
        double tolerance = Math.max(2.5, Math.min(width, height) * 0.025);
        double toleranceSquared = tolerance * tolerance;
        int sampleIndex = 0;
        for (int pixel = 0; pixel < pixelCount && sampleIndex < finiteCount; pixel += stride) {
            float fx = view.get(pixel * 2);
            float fy = view.get(pixel * 2 + 1);
            if (!Float.isFinite(fx) || !Float.isFinite(fy)) continue;
            sampleIndex++;
            double residualX = fx - medianX;
            double residualY = fy - medianY;
            double px = pixel % width - width * 0.5;
            double py = pixel / width - height * 0.5;
            double radiusSquared = px * px + py * py;
            if (radiusSquared > 1.0) {
                rotations[rotationCount++] =
                        (px * residualY - py * residualX) / radiusSquared;
            }
            if (residualX * residualX + residualY * residualY <= toleranceSquared) {
                inliers++;
            }
        }
        double rotation = rotationCount == 0 ? 0.0 : median(rotations, rotationCount);
        double inlierRatio = (double) inliers / finiteCount;
        double finiteRatio = (double) finiteCount
                / Math.min(pixelCount / stride + 1, MAX_SAMPLED_VECTORS);
        double confidence = Math.min(1.0, inlierRatio * finiteRatio);
        return new SuperSteadyMotion.OpticalFlow(
                timestampNs,
                referenceTimestampNs,
                frameSequence,
                referenceFrameSequence,
                timestampDomain,
                medianX,
                medianY,
                rotation,
                confidence,
                inlierRatio,
                width,
                height,
                estimatorId);
    }

    private static double median(float[] values, int count) {
        Arrays.sort(values, 0, count);
        int middle = count >>> 1;
        return (count & 1) != 0
                ? values[middle]
                : (values[middle - 1] + values[middle]) * 0.5;
    }

    private static double median(double[] values, int count) {
        Arrays.sort(values, 0, count);
        int middle = count >>> 1;
        return (count & 1) != 0
                ? values[middle]
                : (values[middle - 1] + values[middle]) * 0.5;
    }
}
