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

    public record Guide(boolean ready, String reason, double stepDegrees,
                        double overlapPercent, double yawDegrees, double pitchDegrees,
                        double rollDegrees, double angularSpeedDps) {}

    public record Frame(Path source, long index, long captureTimestampNs,
                        double yawDegrees, double pitchDegrees, double rollDegrees) {}

    public record State(Status status, int frames, int frameLimit) {}

    private final PanoramaCaptureSpec spec;
    private final List<Frame> frames = new ArrayList<>();
    private PanoramaMotion first;
    private PanoramaMotion last;
    private int sweepDirection;
    private Status status = Status.CAPTURING;

    public PanoramaCaptureSession(PanoramaCaptureSpec spec) {
        this.spec = Objects.requireNonNull(spec);
    }

    public synchronized Guide consider(PanoramaMotion motion) {
        Objects.requireNonNull(motion);
        if (status != Status.CAPTURING)
            return guide(false, "not_capturing", motion, 0d);
        if (motion.angularSpeedDps() > spec.maxAngularSpeedDps())
            return guide(false, "too_fast", motion, 0d);
        double basePitch = first == null ? motion.pitchDegrees() : first.pitchDegrees();
        double baseRoll = first == null ? motion.rollDegrees() : first.rollDegrees();
        if (Math.abs(PanoramaMotion.wrappedDeltaDegrees(basePitch, motion.pitchDegrees()))
                > spec.maxPitchDriftDegrees())
            return guide(false, "pitch_drift", motion, 0d);
        if (Math.abs(PanoramaMotion.wrappedDeltaDegrees(baseRoll, motion.rollDegrees()))
                > spec.maxRollDriftDegrees())
            return guide(false, "roll_drift", motion, 0d);
        if (last == null) return guide(true, "first_frame", motion, 0d);
        double signedStep = PanoramaMotion.wrappedDeltaDegrees(
                last.yawDegrees(), motion.yawDegrees());
        if (sweepDirection != 0 && signedStep * sweepDirection < 0d)
            return guide(false, "wrong_direction", motion, Math.abs(signedStep));
        double step = Math.abs(signedStep);
        if (step < spec.minimumAngularStepDegrees())
            return guide(false, "overlap_not_ready", motion, step);
        if (step > spec.maximumAngularStepDegrees())
            return guide(false, "overlap_exceeded", motion, step);
        return guide(true, "overlap_ready", motion, step);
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
        else if (sweepDirection == 0) {
            double delta = PanoramaMotion.wrappedDeltaDegrees(
                    last.yawDegrees(), motion.yawDegrees());
            if (delta != 0d) sweepDirection = delta > 0d ? 1 : -1;
        }
        last = motion;
        return true;
    }

    public synchronized PanoramaGuideState guideState(Guide guide) {
        return PanoramaGuideState.from(guide, frames.size(), spec, sweepDirection, first, last);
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
                    frames.get(index - 1).yawDegrees(), frames.get(index).yawDegrees()));
        }
        return swept;
    }

    private Guide guide(boolean ready, String reason, PanoramaMotion motion, double stepDegrees) {
        double overlap = last == null || spec.fieldOfViewDegrees() <= 0d
                ? 100d
                : Math.max(0d, 100d * (1d - stepDegrees / spec.fieldOfViewDegrees()));
        return new Guide(ready, reason, stepDegrees, overlap,
                motion.yawDegrees(), motion.pitchDegrees(), motion.rollDegrees(),
                motion.angularSpeedDps());
    }
}
