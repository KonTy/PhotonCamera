package com.particlesdevs.photoncamera.capture;

/**
 * Pure, view-independent description of what the panorama overlay should show for one
 * guidance tick: sweep direction, how far the next-frame target dot still is from the
 * centre ring, level-line tilt and the active warning.
 */
public record PanoramaGuideState(int direction, double targetOffset, boolean aligned,
                                 double progress, double tiltDegrees, double heightDegrees,
                                 Warning warning) {
    public enum Warning { NONE, TOO_FAST, TILT, HEIGHT, WRONG_WAY, TOO_FAR }

    public static PanoramaGuideState from(PanoramaCaptureSession.Guide guide, int frames,
                                          PanoramaCaptureSpec spec, int direction,
                                          PanoramaMotion first, PanoramaMotion last) {
        double baseRoll = first == null ? guide.rollDegrees() : first.rollDegrees();
        double basePitch = first == null ? guide.pitchDegrees() : first.pitchDegrees();
        double tilt = PanoramaMotion.wrappedDeltaDegrees(baseRoll, guide.rollDegrees());
        double height = PanoramaMotion.wrappedDeltaDegrees(basePitch, guide.pitchDegrees());
        double progress = Math.min(1d, (double) frames / spec.frameLimit());
        Warning warning = switch (guide.reason()) {
            case "too_fast" -> Warning.TOO_FAST;
            case "roll_drift" -> Warning.TILT;
            case "pitch_drift" -> Warning.HEIGHT;
            case "wrong_direction" -> Warning.WRONG_WAY;
            case "overlap_exceeded" -> Warning.TOO_FAR;
            default -> Warning.NONE;
        };
        double offset = 0d;
        int side = direction;
        if (last != null) {
            double signed = PanoramaMotion.wrappedDeltaDegrees(
                    last.yawDegrees(), guide.yawDegrees());
            if (side == 0) side = signed >= 0d ? 1 : -1;
            double covered = Math.max(0d, signed * side) / spec.requiredAngularStepDegrees();
            offset = 1d - Math.min(1.25d, covered);
        }
        boolean aligned = guide.ready() && last != null;
        return new PanoramaGuideState(side, offset, aligned, progress, tilt, height, warning);
    }

    /**
     * Horizontal dot position in [-1, 1] from the centre; positive is right. The dot starts
     * behind the ring and travels in the sweep direction until it sits in the ring.
     */
    public double dotPosition() {
        return Math.max(-1d, Math.min(1d, -direction * targetOffset));
    }
}
