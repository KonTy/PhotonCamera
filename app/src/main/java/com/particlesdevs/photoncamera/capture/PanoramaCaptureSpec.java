package com.particlesdevs.photoncamera.capture;

import com.particlesdevs.photoncamera.processing.panorama.PanoramaGuidance;

public final class PanoramaCaptureSpec {
    public static final int MIN_FRAMES = 2;
    public static final int MAX_FRAMES = 36;
    public static final int MIN_OVERLAP_PERCENT = 15;
    public static final int MAX_OVERLAP_PERCENT = 90;
    /** Smallest overlap that still stitches without ghosting; the capture window ends here. */
    public static final double MIN_STITCH_OVERLAP = 0.18d;
    public static final int SWEEP_OVERLAP_PERCENT = 66;
    public static final double SWEEP_MAX_SPEED_DPS = 45d;
    /** Begin sampling just before the nominal target. */
    public static final double TARGET_TOLERANCE_DEGREES = 1.5d;

    private final double fieldOfViewDegrees;
    private final double verticalFieldOfViewDegrees;
    private final int overlapPercent;
    private final int frameLimit;
    private final double maxPitchDriftDegrees;
    private final double maxRollDriftDegrees;
    private final double maxAngularSpeedDps;

    /** Vertical field of view of a 4:3 frame whose horizontal field of view is given. */
    public static double fourThirdsVerticalFieldOfView(double horizontalDegrees) {
        return Math.toDegrees(2d * Math.atan(Math.tan(Math.toRadians(horizontalDegrees) / 2d) * 0.75d));
    }

    public PanoramaCaptureSpec(double fieldOfViewDegrees, int overlapPercent, int frameLimit,
                               double maxPitchDriftDegrees, double maxRollDriftDegrees,
                               double maxAngularSpeedDps) {
        this(fieldOfViewDegrees, fourThirdsVerticalFieldOfView(fieldOfViewDegrees), overlapPercent,
                frameLimit, maxPitchDriftDegrees, maxRollDriftDegrees, maxAngularSpeedDps);
    }

    /** Fields of view are those of the upright captured image: horizontal and vertical. */
    public PanoramaCaptureSpec(double fieldOfViewDegrees, double verticalFieldOfViewDegrees,
                               int overlapPercent, int frameLimit,
                               double maxPitchDriftDegrees, double maxRollDriftDegrees,
                               double maxAngularSpeedDps) {
        if (!Double.isFinite(fieldOfViewDegrees)
                || fieldOfViewDegrees < 20d || fieldOfViewDegrees > 120d)
            throw new IllegalArgumentException("Panorama field of view must be 20-120 degrees");
        if (!Double.isFinite(verticalFieldOfViewDegrees)
                || verticalFieldOfViewDegrees < 10d || verticalFieldOfViewDegrees > 120d)
            throw new IllegalArgumentException("Panorama vertical field of view must be 10-120 degrees");
        if (overlapPercent < MIN_OVERLAP_PERCENT || overlapPercent > MAX_OVERLAP_PERCENT)
            throw new IllegalArgumentException("Panorama overlap must be 15-90 percent");
        if (frameLimit < MIN_FRAMES || frameLimit > MAX_FRAMES)
            throw new IllegalArgumentException("Panorama frame limit must be 2-36");
        if (!Double.isFinite(maxPitchDriftDegrees) || maxPitchDriftDegrees <= 0d
                || !Double.isFinite(maxRollDriftDegrees) || maxRollDriftDegrees <= 0d
                || !Double.isFinite(maxAngularSpeedDps) || maxAngularSpeedDps <= 0d)
            throw new IllegalArgumentException("Panorama motion limits must be positive and finite");
        this.fieldOfViewDegrees = fieldOfViewDegrees;
        this.verticalFieldOfViewDegrees = verticalFieldOfViewDegrees;
        this.overlapPercent = overlapPercent;
        this.frameLimit = frameLimit;
        this.maxPitchDriftDegrees = maxPitchDriftDegrees;
        this.maxRollDriftDegrees = maxRollDriftDegrees;
        this.maxAngularSpeedDps = maxAngularSpeedDps;
    }

    public static PanoramaCaptureSpec continuous(double horizontal, double vertical) {
        return new PanoramaCaptureSpec(horizontal, vertical, 86, MAX_FRAMES, 15d, 15d, SWEEP_MAX_SPEED_DPS);
    }

    public static PanoramaCaptureSpec phoneSweep(double fieldOfViewDegrees) {
        return new PanoramaCaptureSpec(fieldOfViewDegrees, SWEEP_OVERLAP_PERCENT, MAX_FRAMES, 15d, 15d,
                SWEEP_MAX_SPEED_DPS);
    }

    public static PanoramaCaptureSpec phoneSweep(double horizontalDegrees, double verticalDegrees) {
        // 66% overlap: a frame every third of the view (Open Camera uses 3.33 per screen), so
        // every pair shares a wide, well-textured band and only frame centres are composed.
        // 45 dps keeps preview grabs sharp at the locked exposure.
        return new PanoramaCaptureSpec(horizontalDegrees, verticalDegrees, SWEEP_OVERLAP_PERCENT,
                MAX_FRAMES, 15d, 15d, SWEEP_MAX_SPEED_DPS);
    }

    public double fieldOfViewDegrees() { return fieldOfViewDegrees; }
    public double verticalFieldOfViewDegrees() { return verticalFieldOfViewDegrees; }

    /** Field of view of the upright image along the given sweep axis. */
    public double fieldOfViewDegrees(PanoramaAxis axis) {
        return axis == PanoramaAxis.VERTICAL ? verticalFieldOfViewDegrees : fieldOfViewDegrees;
    }
    public int overlapPercent() { return overlapPercent; }
    public int frameLimit() { return frameLimit; }
    public double maxPitchDriftDegrees() { return maxPitchDriftDegrees; }
    public double maxRollDriftDegrees() { return maxRollDriftDegrees; }
    public double maxAngularSpeedDps() { return maxAngularSpeedDps; }

    public double requiredAngularStepDegrees() {
        return requiredAngularStepDegrees(PanoramaAxis.HORIZONTAL);
    }

    public double requiredAngularStepDegrees(PanoramaAxis axis) {
        return Math.toDegrees(PanoramaGuidance.yawForOverlap(
                Math.toRadians(fieldOfViewDegrees(axis)), overlapPercent / 100d));
    }

    public double minimumAngularStepDegrees() {
        return minimumAngularStepDegrees(PanoramaAxis.HORIZONTAL);
    }

    public double minimumAngularStepDegrees(PanoramaAxis axis) {
        return Math.max(1d, requiredAngularStepDegrees(axis) - TARGET_TOLERANCE_DEGREES);
    }

    public double maximumAngularStepDegrees() {
        return maximumAngularStepDegrees(PanoramaAxis.HORIZONTAL);
    }

    public double maximumAngularStepDegrees(PanoramaAxis axis) {
        // A late camera callback can still bridge the gap if the images overlap.
        return Math.max(requiredAngularStepDegrees(axis),
                fieldOfViewDegrees(axis) * (1d - MIN_STITCH_OVERLAP));
    }
}
