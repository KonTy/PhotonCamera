package com.particlesdevs.photoncamera.processing.hyperlapse;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Device-independent hyperlapse path smoothing for absolute camera transforms.
 *
 * <p>The input path is supplied by a visual/gyro motion source. This class
 * does not estimate motion and does not claim a physical calibration; it only
 * produces bounded similarity corrections that a renderer can consume.
 */
public final class HyperlapsePathSmoother {
    public record CameraPose(double x, double y, double rotationRadians, double scale) {
        public CameraPose {
            if (!Double.isFinite(x) || !Double.isFinite(y)
                    || !Double.isFinite(rotationRadians)
                    || !Double.isFinite(scale) || scale <= 0) {
                throw new IllegalArgumentException("Invalid hyperlapse camera pose");
            }
        }
    }

    public record Affine2D(double m00, double m01, double m10, double m11,
                           double tx, double ty) {
        public double applyX(double x, double y) {
            return m00 * x + m01 * y + tx;
        }

        public double applyY(double x, double y) {
            return m10 * x + m11 * y + ty;
        }
    }

    private HyperlapsePathSmoother() {}

    public static List<Affine2D> smooth(List<CameraPose> path, int radius,
                                        double maxTranslationPixels,
                                        double maxRotationRadians,
                                        double maxScaleDelta) {
        if (path == null || path.size() < 2)
            throw new IllegalArgumentException("At least two hyperlapse poses are required");
        if (radius < 0 || maxTranslationPixels < 0 || maxRotationRadians < 0
                || maxScaleDelta < 0 || maxScaleDelta >= 1)
            throw new IllegalArgumentException("Invalid hyperlapse smoothing bounds");

        List<CameraPose> smoothed = new ArrayList<>(path.size());
        for (int index = 0; index < path.size(); index++) {
            int from = Math.max(0, index - radius);
            int to = Math.min(path.size() - 1, index + radius);
            double count = to - from + 1;
            double x = 0, y = 0, sin = 0, cos = 0, scale = 0;
            for (int sample = from; sample <= to; sample++) {
                CameraPose pose = path.get(sample);
                x += pose.x;
                y += pose.y;
                sin += Math.sin(pose.rotationRadians);
                cos += Math.cos(pose.rotationRadians);
                scale += pose.scale;
            }
            smoothed.add(new CameraPose(x / count, y / count,
                    wrap(Math.atan2(sin / count, cos / count)), scale / count));
        }

        List<Affine2D> corrections = new ArrayList<>(path.size());
        for (int i = 0; i < path.size(); i++) {
            CameraPose original = path.get(i);
            CameraPose target = smoothed.get(i);
            double dx = clamp(target.x - original.x, maxTranslationPixels);
            double dy = clamp(target.y - original.y, maxTranslationPixels);
            double angle = clamp(wrap(target.rotationRadians - original.rotationRadians),
                    maxRotationRadians);
            double ratio = clamp(target.scale / original.scale,
                    1.0 - maxScaleDelta, 1.0 + maxScaleDelta);
            double cosine = Math.cos(angle) * ratio;
            double sine = Math.sin(angle) * ratio;
            corrections.add(new Affine2D(cosine, -sine, sine, cosine, dx, dy));
        }
        return Collections.unmodifiableList(corrections);
    }

    private static double clamp(double value, double bound) {
        return clamp(value, -bound, bound);
    }

    private static double clamp(double value, double minimum, double maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private static double wrap(double value) {
        double turn = 2.0 * Math.PI;
        return value - turn * Math.round(value / turn);
    }
}
