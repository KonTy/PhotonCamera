package com.particlesdevs.photoncamera.capture;

/**
 * Pure, view-independent description of what the panorama overlay should show for one
 * guidance tick: sweep direction, how far the next-frame target dot still is from the
 * centre ring, level-line tilt and the active warning.
 */
public record PanoramaGuideState(int direction, double targetOffset, boolean aligned,
                                 double progress, double tiltDegrees, double heightDegrees,
                                 Warning warning, PanoramaAxis axis) {
    public enum Warning { NONE, TOO_FAST, TILT, HEIGHT, WRONG_WAY, TOO_FAR, SIDEWAYS, DIAGONAL }

    /**
     * axis is null while the sweep is still undecided; direction is then 0 and the overlay stays
     * neutral. Otherwise direction is +1 for right/up and -1 for left/down.
     */
    public static PanoramaGuideState from(PanoramaCaptureSession.Guide guide, int frames,
                                          PanoramaCaptureSpec spec, PanoramaAxis axis,
                                          int direction, PanoramaMotion first,
                                          PanoramaMotion last) {
        double baseRoll = first == null ? guide.rollDegrees() : first.rollDegrees();
        double tilt = PanoramaMotion.wrappedDeltaDegrees(baseRoll, guide.rollDegrees());
        PanoramaAxis cross = axis == PanoramaAxis.VERTICAL
                ? PanoramaAxis.HORIZONTAL : PanoramaAxis.VERTICAL;
        // Drift off the sweep line: pitch for horizontal sweeps (as before), yaw for vertical.
        double guideCross = cross == PanoramaAxis.VERTICAL
                ? guide.pitchDegrees() : guide.yawDegrees();
        double baseCross = first == null ? guideCross
                : cross == PanoramaAxis.VERTICAL ? first.pitchDegrees() : first.yawDegrees();
        double height = PanoramaMotion.wrappedDeltaDegrees(baseCross, guideCross);
        double progress = Math.min(1d, (double) frames / spec.frameLimit());
        Warning warning = switch (guide.reason()) {
            case "too_fast" -> Warning.TOO_FAST;
            case "roll_drift" -> Warning.TILT;
            case "pitch_drift" -> Warning.HEIGHT;
            case "yaw_drift" -> Warning.SIDEWAYS;
            case "wrong_direction" -> Warning.WRONG_WAY;
            case "overlap_exceeded" -> Warning.TOO_FAR;
            case "ambiguous_diagonal" -> Warning.DIAGONAL;
            default -> Warning.NONE;
        };
        double offset = 0d;
        int side = axis == null ? 0 : direction;
        if (last != null && axis != null) {
            double lastAngle = last.axisDegrees(axis);
            double currentAngle = axis == PanoramaAxis.VERTICAL
                    ? -guide.pitchDegrees() : guide.yawDegrees();
            double signed = PanoramaMotion.wrappedDeltaDegrees(lastAngle, currentAngle);
            if (side == 0) side = signed >= 0d ? 1 : -1;
            double covered = Math.max(0d, signed * side) / spec.requiredAngularStepDegrees(axis);
            offset = 1d - Math.min(1.25d, covered);
        }
        boolean aligned = guide.ready() && last != null;
        return new PanoramaGuideState(side, offset, aligned, progress, tilt, height, warning, axis);
    }

    /**
     * Dot position in [-1, 1] from the centre along the sweep axis; positive is right (horizontal)
     * or up (vertical). The dot starts behind the ring and travels in the sweep direction until it
     * sits in the ring.
     */
    public double dotPosition() {
        return Math.max(-1d, Math.min(1d, -direction * targetOffset));
    }
}
