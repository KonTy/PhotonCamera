package com.particlesdevs.photoncamera.processing.supersteady;

import java.util.Objects;

/**
 * Exact clock/sequence agreement required by Super Steady. Camera frames use
 * first-row sensor time; gyro and rotation may be sampled between frames, but
 * optical flow must name the exact consecutive source-frame pair.
 */
public final class SuperSteadyTimestampContract {
    private static final long MAX_ROTATION_SKEW_NS = 75_000_000L;

    private final String timestampDomain;
    private final String sensorAxisMapId;
    private final long nominalFramePeriodNs;
    private final long maximumRotationSkewNs;

    public SuperSteadyTimestampContract(
            SuperSteadyOutputPlan plan,
            SuperSteadyMotion.SensorGeometry geometry) {
        Objects.requireNonNull(plan, "plan");
        Objects.requireNonNull(geometry, "geometry");
        timestampDomain = plan.capability().producerProof().timestampDomain();
        sensorAxisMapId = geometry.sensorAxisMapId;
        if (timestampDomain == null || timestampDomain.trim().isEmpty()) {
            throw new SuperSteadyException(
                    SuperSteadyException.Code.INVALID_MOTION_EVIDENCE,
                    "physical producer proof does not identify a sensor timestamp domain");
        }
        nominalFramePeriodNs = Math.max(
                1L,
                Math.round(1_000_000_000.0 / plan.captureFramesPerSecond()));
        maximumRotationSkewNs = Math.min(
                MAX_ROTATION_SKEW_NS, nominalFramePeriodNs * 2L);
    }

    public String timestampDomain() {
        return timestampDomain;
    }

    public String sensorAxisMapId() {
        return sensorAxisMapId;
    }

    public long nominalFramePeriodNs() {
        return nominalFramePeriodNs;
    }

    public void requireGyroSample(SuperSteadyMotion.GyroSample sample) {
        Objects.requireNonNull(sample, "sample");
        requireDomain("gyro", sample.timestampDomain);
        requireAxis("gyro", sample.sensorAxisMapId);
    }

    /** Validates the first source frame in a new, session-local sequence. */
    public void requireAnchor(SuperSteadyMotion.Frame frame) {
        Objects.requireNonNull(frame, "frame");
        requireFrameIdentity(frame);
        if (frame.sequenceNumber != 0) {
            throw timing(
                    "anchor frame sequence must be 0, not " + frame.sequenceNumber);
        }
        if (frame.opticalFlow != null) {
            throw motion(
                    "anchor frame 0 must not carry optical flow from an unowned predecessor");
        }
        requireRotation(frame);
    }

    /** Validates exact consecutive frame identity and the flow reference pair. */
    public void requireNext(
            long previousSequence,
            long previousTimestampNs,
            SuperSteadyMotion.Frame current) {
        Objects.requireNonNull(current, "current");
        requireFrameIdentity(current);
        long expectedSequence;
        try {
            expectedSequence = Math.addExact(previousSequence, 1L);
        } catch (ArithmeticException e) {
            throw timing("frame sequence overflowed", e);
        }
        if (current.sequenceNumber != expectedSequence) {
            throw timing(
                    "frame sequence must advance from " + previousSequence
                            + " to " + expectedSequence
                            + ", not " + current.sequenceNumber);
        }
        requireRotation(current);

        SuperSteadyMotion.OpticalFlow flow = current.opticalFlow;
        if (flow == null) {
            throw motion(
                    "frame " + current.sequenceNumber
                            + " requires optical flow; ordinary EIS is not Super Steady");
        }
        requireDomain("optical-flow", flow.timestampDomain);
        if (flow.frameSequence != current.sequenceNumber
                || flow.referenceFrameSequence != previousSequence) {
            throw motion(
                    "optical-flow sequences " + flow.referenceFrameSequence
                            + "->" + flow.frameSequence
                            + " do not name source frames "
                            + previousSequence + "->" + current.sequenceNumber);
        }
        if (flow.timestampNs != current.timestampNs
                || flow.referenceTimestampNs != previousTimestampNs) {
            throw timing(
                    "optical-flow reference/current timestamps must exactly match "
                            + previousTimestampNs + "->" + current.timestampNs
                            + ", not " + flow.referenceTimestampNs + "->"
                            + flow.timestampNs);
        }
    }

    private void requireFrameIdentity(SuperSteadyMotion.Frame frame) {
        requireDomain("camera frame", frame.timestampDomain);
        if (frame.timestampOrigin != SuperSteadyMotion.TimestampOrigin.FIRST_ROW_START) {
            throw motion(
                    "camera frame timestamp origin must be FIRST_ROW_START, not "
                            + frame.timestampOrigin);
        }
    }

    private void requireRotation(SuperSteadyMotion.Frame frame) {
        SuperSteadyMotion.RotationSample rotation = frame.rotation;
        if (rotation == null) {
            throw motion("rotation-vector evidence is required for every source frame");
        }
        requireDomain("rotation", rotation.timestampDomain);
        requireAxis("rotation", rotation.sensorAxisMapId);
        long skew = positiveDifference(frame.timestampNs, rotation.timestampNs);
        if (skew > maximumRotationSkewNs) {
            throw timing(
                    "rotation timestamp skew " + skew + "ns exceeds "
                            + maximumRotationSkewNs + "ns");
        }
    }

    private void requireDomain(String source, String actual) {
        if (!timestampDomain.equals(actual)) {
            throw motion(
                    source + " timestamp domain " + actual
                            + " does not match physical producer domain "
                            + timestampDomain);
        }
    }

    private void requireAxis(String source, String actual) {
        if (!sensorAxisMapId.equals(actual)) {
            throw motion(
                    source + " axis map " + actual
                            + " does not match calibrated axis map "
                            + sensorAxisMapId);
        }
    }

    private static long positiveDifference(long first, long second) {
        try {
            long difference = Math.subtractExact(first, second);
            if (difference == Long.MIN_VALUE) {
                throw timing("timestamp difference overflowed");
            }
            return Math.abs(difference);
        } catch (ArithmeticException e) {
            throw timing("timestamp difference overflowed", e);
        }
    }

    private static SuperSteadyException motion(String detail) {
        return new SuperSteadyException(
                SuperSteadyException.Code.INVALID_MOTION_EVIDENCE,
                "Super Steady timestamp contract rejected: " + detail);
    }

    private static SuperSteadyException timing(String detail) {
        return new SuperSteadyException(
                SuperSteadyException.Code.INVALID_TIMING,
                "Super Steady timestamp contract rejected: " + detail);
    }

    private static SuperSteadyException timing(String detail, Throwable cause) {
        return new SuperSteadyException(
                SuperSteadyException.Code.INVALID_TIMING,
                "Super Steady timestamp contract rejected: " + detail,
                cause);
    }
}
