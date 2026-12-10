package com.particlesdevs.photoncamera.processing.hyperlapse;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Adds bounded gyro-roll corrections to the visual hyperlapse path. */
public final class HyperlapseGyroPath {
    /** Integrated camera angles; yaw and pitch are 0 for roll-only recordings. */
    public record Sample(long timestampUs, double rollRadians, double yawRadians, double pitchRadians) {
        public Sample {
            if (timestampUs < 0 || !Double.isFinite(rollRadians)
                    || !Double.isFinite(yawRadians) || !Double.isFinite(pitchRadians))
                throw new IllegalArgumentException("Invalid hyperlapse gyro sample");
        }

        public Sample(long timestampUs, double rollRadians) {
            this(timestampUs, rollRadians, 0d, 0d);
        }
    }

    private HyperlapseGyroPath() {}

    public static List<HyperlapsePathSmoother.Affine2D> combine(
            List<HyperlapsePathSmoother.Affine2D> visual,
            List<Sample> samples, List<Long> selectedTimestampsUs) {
        return combine(visual, samples, selectedTimestampsUs, 0d, 0d);
    }

    /**
     * Roll plus yaw/pitch correction. Yaw and pitch become bounded image shifts of
     * focalPixels * tan(angle) smoothing residue, at most maxShiftPixels; 0 disables them.
     */
    public static List<HyperlapsePathSmoother.Affine2D> combine(
            List<HyperlapsePathSmoother.Affine2D> visual,
            List<Sample> samples, List<Long> selectedTimestampsUs,
            double focalPixels, double maxShiftPixels) {
        Objects.requireNonNull(visual);
        Objects.requireNonNull(samples);
        Objects.requireNonNull(selectedTimestampsUs);
        if (visual.size() != selectedTimestampsUs.size() || visual.size() < 2)
            throw new IllegalArgumentException("Hyperlapse gyro and visual paths do not match");
        if (samples.size() < 2)
            return List.copyOf(visual);
        List<Sample> ordered = List.copyOf(samples);
        for (int index = 1; index < ordered.size(); index++) {
            if (ordered.get(index).timestampUs() < ordered.get(index - 1).timestampUs())
                throw new IllegalArgumentException("Hyperlapse gyro timestamps are not ordered");
        }
        List<HyperlapsePathSmoother.CameraPose> rollPath =
                new ArrayList<>(selectedTimestampsUs.size());
        int sampleIndex = 0;
        double firstRoll = 0d, firstYaw = 0d, firstPitch = 0d;
        for (int index = 0; index < selectedTimestampsUs.size(); index++) {
            Sample sample = nearest(ordered, sampleIndex, selectedTimestampsUs.get(index));
            sampleIndex = sampleIndex(ordered, sample);
            double roll = sample.rollRadians();
            if (index == 0) {
                firstRoll = roll;
                firstYaw = sample.yawRadians();
                firstPitch = sample.pitchRadians();
            }
            // Scene motion is opposite to camera rotation.
            double x = -focalPixels * Math.tan(clampAngle(sample.yawRadians() - firstYaw));
            double y = -focalPixels * Math.tan(clampAngle(sample.pitchRadians() - firstPitch));
            rollPath.add(new HyperlapsePathSmoother.CameraPose(
                    x, y, wrap(roll - firstRoll), 1d));
        }
        List<HyperlapsePathSmoother.Affine2D> gyroCorrections =
                HyperlapsePathSmoother.smooth(rollPath, 2, maxShiftPixels, 0.08d, 0d);
        List<HyperlapsePathSmoother.Affine2D> combined =
                new ArrayList<>(visual.size());
        for (int index = 0; index < visual.size(); index++)
            combined.add(compose(gyroCorrections.get(index), visual.get(index)));
        return List.copyOf(combined);
    }

    private static Sample nearest(List<Sample> samples, int from, long timestampUs) {
        int index = Math.min(from, samples.size() - 1);
        while (index + 1 < samples.size()
                && Math.abs(samples.get(index + 1).timestampUs() - timestampUs)
                <= Math.abs(samples.get(index).timestampUs() - timestampUs)) {
            index++;
        }
        return samples.get(index);
    }

    private static int sampleIndex(List<Sample> samples, Sample selected) {
        return Math.min(samples.indexOf(selected), samples.size() - 1);
    }

    private static HyperlapsePathSmoother.Affine2D compose(
            HyperlapsePathSmoother.Affine2D outer,
            HyperlapsePathSmoother.Affine2D inner) {
        return new HyperlapsePathSmoother.Affine2D(
                outer.m00() * inner.m00() + outer.m01() * inner.m10(),
                outer.m00() * inner.m01() + outer.m01() * inner.m11(),
                outer.m10() * inner.m00() + outer.m11() * inner.m10(),
                outer.m10() * inner.m01() + outer.m11() * inner.m11(),
                outer.m00() * inner.tx() + outer.m01() * inner.ty() + outer.tx(),
                outer.m10() * inner.tx() + outer.m11() * inner.ty() + outer.ty());
    }

    private static double clampAngle(double angle) {
        return Math.max(-1.2d, Math.min(1.2d, angle));
    }

    private static double wrap(double value) {
        double turn = 2d * Math.PI;
        return value - turn * Math.round(value / turn);
    }
}
