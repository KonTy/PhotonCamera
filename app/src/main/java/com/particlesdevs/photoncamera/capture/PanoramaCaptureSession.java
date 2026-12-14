package com.particlesdevs.photoncamera.capture;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public final class PanoramaCaptureSession {
    public enum Status {
        CAPTURING,
        STITCHING,
        COMPLETE,
        CANCELLED
    }

    /** axis and direction are null/0 until the first clear movement latches the sweep. */
    public record Guide(boolean ready, String reason, double stepDegrees,
                        double overlapPercent, double yawDegrees, double pitchDegrees,
                        double rollDegrees, double angularSpeedDps,
                        PanoramaAxis axis, int direction) {
        public Guide(boolean ready, String reason, double stepDegrees, double overlapPercent,
                     double yawDegrees, double pitchDegrees, double rollDegrees,
                     double angularSpeedDps) {
            this(ready, reason, stepDegrees, overlapPercent, yawDegrees, pitchDegrees,
                    rollDegrees, angularSpeedDps, null, 0);
        }
    }

    /** Share of the field of view the camera must move before a sweep axis is latched. */
    static final double LATCH_FIELD_OF_VIEW_FRACTION = 0.07d;
    /** The dominant axis must move at least this many times more than the other one. */
    static final double LATCH_DOMINANCE = 2d;

    public record Frame(Path source, long index, long captureTimestampNs,
                        double yawDegrees, double pitchDegrees, double rollDegrees) {}

    public record State(Status status, int frames, int frameLimit) {}

    private final PanoramaCaptureSpec spec;
    private final List<Frame> frames = new ArrayList<>();
    private PanoramaMotion first;
    private PanoramaMotion last;
    private PanoramaAxis sweepAxis;
    private int sweepDirection;
    private Status status = Status.CAPTURING;

    public PanoramaCaptureSession(PanoramaCaptureSpec spec) {
        this.spec = Objects.requireNonNull(spec);
    }

    /** Latches the sweep axis from the first clear movement; false while it is still ambiguous. */
    private boolean latchSweep(PanoramaMotion motion) {
        if (sweepAxis != null) return true;
        if (first == null) return false;
        double dx = PanoramaMotion.wrappedDeltaDegrees(first.yawDegrees(), motion.yawDegrees());
        double dy = PanoramaMotion.wrappedDeltaDegrees(
                first.elevationDegrees(), motion.elevationDegrees());
        double nx = Math.abs(dx) / spec.fieldOfViewDegrees(PanoramaAxis.HORIZONTAL);
        double ny = Math.abs(dy) / spec.fieldOfViewDegrees(PanoramaAxis.VERTICAL);
        double major = Math.max(nx, ny);
        double minor = Math.min(nx, ny);
        if (major < LATCH_FIELD_OF_VIEW_FRACTION || major < LATCH_DOMINANCE * minor) return false;
        sweepAxis = nx >= ny ? PanoramaAxis.HORIZONTAL : PanoramaAxis.VERTICAL;
        double delta = sweepAxis == PanoramaAxis.HORIZONTAL ? dx : dy;
        sweepDirection = delta > 0d ? 1 : -1;
        return true;
    }

    private static final double BACKWARD_JITTER_DEGREES = 3d;

    public synchronized Guide consider(PanoramaMotion motion) {
        Objects.requireNonNull(motion);
        if (status != Status.CAPTURING)
            return guide(false, "not_capturing", motion, 0d);
        if (motion.angularSpeedDps() > spec.maxAngularSpeedDps())
            return guide(false, "too_fast", motion, 0d);
        double baseRoll = first == null ? motion.rollDegrees() : first.rollDegrees();
        if (Math.abs(PanoramaMotion.wrappedDeltaDegrees(baseRoll, motion.rollDegrees()))
                > spec.maxRollDriftDegrees())
            return guide(false, "roll_drift", motion, 0d);
        if (last == null) return guide(true, "first_frame", motion, 0d);
        if (!latchSweep(motion)) {
            double travelled = Math.max(
                    Math.abs(PanoramaMotion.wrappedDeltaDegrees(first.yawDegrees(), motion.yawDegrees()))
                            / spec.fieldOfViewDegrees(PanoramaAxis.HORIZONTAL),
                    Math.abs(PanoramaMotion.wrappedDeltaDegrees(
                            first.elevationDegrees(), motion.elevationDegrees()))
                            / spec.fieldOfViewDegrees(PanoramaAxis.VERTICAL));
            return guide(false, travelled < LATCH_FIELD_OF_VIEW_FRACTION
                    ? "detecting_direction" : "ambiguous_diagonal", motion, 0d);
        }
        PanoramaAxis other = sweepAxis == PanoramaAxis.HORIZONTAL
                ? PanoramaAxis.VERTICAL : PanoramaAxis.HORIZONTAL;
        double drift = Math.abs(PanoramaMotion.wrappedDeltaDegrees(
                first.axisDegrees(other), motion.axisDegrees(other)));
        if (drift > spec.maxPitchDriftDegrees())
            return guide(false, other == PanoramaAxis.VERTICAL ? "pitch_drift" : "yaw_drift",
                    motion, 0d);
        double signedStep = PanoramaMotion.wrappedDeltaDegrees(
                last.axisDegrees(sweepAxis), motion.axisDegrees(sweepAxis));
        if (signedStep * sweepDirection < -BACKWARD_JITTER_DEGREES)
            return guide(false, "wrong_direction", motion, Math.abs(signedStep));
        double step = Math.max(0d, signedStep * sweepDirection);
        if (step < spec.minimumAngularStepDegrees(sweepAxis))
            return guide(false, "overlap_not_ready", motion, step);
        if (step > spec.maximumAngularStepDegrees(sweepAxis))
            return guide(false, "overlap_exceeded", motion, step);
        return guide(true, "overlap_ready", motion, step);
    }

    /**
     * A heading sample that moved farther than the speed limit allows is a sensor jump, not a
     * sweep. Reset the last frame's angles to the new heading so the next real step can be taken.
     * Returns false when the step is physically possible.
     */
    public synchronized boolean reanchorDiscontinuity(PanoramaMotion motion) {
        if (status != Status.CAPTURING || last == null || frames.isEmpty() || sweepAxis == null)
            return false;
        double dt = (motion.timestampNs() - last.timestampNs()) * 1e-9d;
        if (!(dt > 0d) || dt > 1.5d) return false;
        if (motion.angularSpeedDps() > spec.maxAngularSpeedDps()) return false;
        double step = Math.abs(PanoramaMotion.wrappedDeltaDegrees(
                last.axisDegrees(sweepAxis), motion.axisDegrees(sweepAxis)));
        if (step <= spec.maxAngularSpeedDps() * dt + 12d) return false;
        Frame held = frames.get(frames.size() - 1);
        frames.set(frames.size() - 1, new Frame(held.source(), held.index(), held.captureTimestampNs(),
                motion.yawDegrees(), motion.pitchDegrees(), motion.rollDegrees()));
        last = motion;
        return true;
    }

    public synchronized boolean accept(Path source, PanoramaMotion motion) {
        Objects.requireNonNull(source);
        if (!Files.isRegularFile(source))
            throw new IllegalArgumentException("Panorama frame source is missing");
        Guide guide = consider(motion);
        if (!guide.ready()) return false;
        if (frames.size() >= spec.frameLimit()) return false;
        frames.add(new Frame(source.toAbsolutePath(), frames.size(), motion.timestampNs(),
                motion.yawDegrees(), motion.pitchDegrees(), motion.rollDegrees()));
        if (first == null) first = motion;
        last = motion;
        return true;
    }

    public synchronized PanoramaGuideState guideState(Guide guide) {
        return PanoramaGuideState.from(guide, frames.size(), spec, sweepAxis, sweepDirection,
                first, last);
    }

    /** Latched sweep axis; horizontal until the first clear movement decides. */
    public synchronized PanoramaAxis sweepAxis() {
        return sweepAxis == null ? PanoramaAxis.HORIZONTAL : sweepAxis;
    }

    public synchronized boolean sweepLatched() {
        return sweepAxis != null;
    }

    /** +1 right/up, -1 left/down along the latched axis; 0 before it latches. */
    public synchronized int sweepDirection() {
        return sweepDirection;
    }

    public synchronized boolean beginStitching() {
        if (status != Status.CAPTURING || frames.size() < PanoramaCaptureSpec.MIN_FRAMES)
            return false;
        status = Status.STITCHING;
        return true;
    }

    public synchronized boolean finish() {
        if (status != Status.STITCHING) return false;
        status = Status.COMPLETE;
        return true;
    }

    public synchronized void cancel() {
        if (status != Status.COMPLETE) status = Status.CANCELLED;
    }

    public synchronized State state() {
        return new State(status, frames.size(), spec.frameLimit());
    }

    public synchronized List<Frame> frames() {
        return Collections.unmodifiableList(new ArrayList<>(frames));
    }

    public PanoramaCaptureSpec spec() {
        return spec;
    }

    public synchronized double sweepDegrees() {
        double swept = 0d;
        for (int index = 1; index < frames.size(); index++) {
            swept += Math.abs(PanoramaMotion.wrappedDeltaDegrees(
                    axisDegrees(frames.get(index - 1)), axisDegrees(frames.get(index))));
        }
        return swept;
    }

    private double axisDegrees(Frame frame) {
        return sweepAxis() == PanoramaAxis.VERTICAL ? -frame.pitchDegrees() : frame.yawDegrees();
    }

    /** Per-frame sweep-axis angles in frame order, as handed to the stitcher. */
    public synchronized double[] sweepAngles() {
        double[] angles = new double[frames.size()];
        for (int index = 0; index < angles.length; index++)
            angles[index] = axisDegrees(frames.get(index));
        return angles;
    }

    private Guide guide(boolean ready, String reason, PanoramaMotion motion, double stepDegrees) {
        double fov = spec.fieldOfViewDegrees(sweepAxis());
        double overlap = last == null || fov <= 0d
                ? 100d
                : Math.max(0d, 100d * (1d - stepDegrees / fov));
        return new Guide(ready, reason, stepDegrees, overlap,
                motion.yawDegrees(), motion.pitchDegrees(), motion.rollDegrees(),
                motion.angularSpeedDps(), sweepAxis, sweepDirection);
    }
}
