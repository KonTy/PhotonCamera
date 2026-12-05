package com.particlesdevs.photoncamera.capture;

import com.particlesdevs.photoncamera.processing.panorama.PanoramaGuidance;

public final class PanoramaCaptureSpec {
    public static final int MIN_FRAMES = 2;
    public static final int MAX_FRAMES = 16;
    public static final int MIN_OVERLAP_PERCENT = 15;
    public static final int MAX_OVERLAP_PERCENT = 60;
    /** Smallest overlap the stitcher can still match; the capture window ends here. */
    public static final double MIN_STITCH_OVERLAP = 0.10d;

    private final double fieldOfViewDegrees;
    private final int overlapPercent;
    private final int frameLimit;
    private final double maxPitchDriftDegrees;
    private final double maxRollDriftDegrees;
    private final double maxAngularSpeedDps;

    public PanoramaCaptureSpec(double fieldOfViewDegrees, int overlapPercent, int frameLimit,
                               double maxPitchDriftDegrees, double maxRollDriftDegrees,
                               double maxAngularSpeedDps) {
        if (!Double.isFinite(fieldOfViewDegrees)
                || fieldOfViewDegrees < 20d || fieldOfViewDegrees > 120d)
            throw new IllegalArgumentException("Panorama field of view must be 20-120 degrees");
        if (overlapPercent < MIN_OVERLAP_PERCENT || overlapPercent > MAX_OVERLAP_PERCENT)
            throw new IllegalArgumentException("Panorama overlap must be 15-60 percent");
        if (frameLimit < MIN_FRAMES || frameLimit > MAX_FRAMES)
            throw new IllegalArgumentException("Panorama frame limit must be 2-16");
        if (!Double.isFinite(maxPitchDriftDegrees) || maxPitchDriftDegrees <= 0d
                || !Double.isFinite(maxRollDriftDegrees) || maxRollDriftDegrees <= 0d
                || !Double.isFinite(maxAngularSpeedDps) || maxAngularSpeedDps <= 0d)
            throw new IllegalArgumentException("Panorama motion limits must be positive and finite");
        this.fieldOfViewDegrees = fieldOfViewDegrees;
        this.overlapPercent = overlapPercent;
        this.frameLimit = frameLimit;
        this.maxPitchDriftDegrees = maxPitchDriftDegrees;
        this.maxRollDriftDegrees = maxRollDriftDegrees;
        this.maxAngularSpeedDps = maxAngularSpeedDps;
    }

    public static PanoramaCaptureSpec phoneSweep(double fieldOfViewDegrees) {
        return new PanoramaCaptureSpec(fieldOfViewDegrees, 45, MAX_FRAMES, 15d, 15d, 25d);
    }

    public double fieldOfViewDegrees() { return fieldOfViewDegrees; }
    public int overlapPercent() { return overlapPercent; }
    public int frameLimit() { return frameLimit; }
    public double maxPitchDriftDegrees() { return maxPitchDriftDegrees; }
    public double maxRollDriftDegrees() { return maxRollDriftDegrees; }
    public double maxAngularSpeedDps() { return maxAngularSpeedDps; }

    public double requiredAngularStepDegrees() {
        return Math.toDegrees(PanoramaGuidance.yawForOverlap(
                Math.toRadians(fieldOfViewDegrees), overlapPercent / 100d));
    }

    public double minimumAngularStepDegrees() {
        return requiredAngularStepDegrees();
    }

    public double maximumAngularStepDegrees() {
        return Math.max(minimumAngularStepDegrees(),
                Math.toDegrees(PanoramaGuidance.yawForOverlap(
                        Math.toRadians(fieldOfViewDegrees), MIN_STITCH_OVERLAP)));
    }
}
