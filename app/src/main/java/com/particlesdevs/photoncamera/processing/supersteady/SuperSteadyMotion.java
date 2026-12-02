package com.particlesdevs.photoncamera.processing.supersteady;

import java.util.Objects;

/**
 * Time-coherent motion inputs consumed by {@link SuperSteadyEstimator}. The
 * camera, sensor and optical-flow timestamps must share one monotonic clock.
 */
public final class SuperSteadyMotion {
    private SuperSteadyMotion() {}

    public enum TimestampOrigin {
        /** Sensor timestamp at the start of the first source row. */
        FIRST_ROW_START
    }

    public static final class GyroSample {
        public final long timestampNs;
        public final String timestampDomain;
        public final String sensorAxisMapId;
        /** Angular velocity around calibrated camera x/y/z axes, radians/s. */
        public final double x;
        public final double y;
        public final double z;

        public GyroSample(
                long timestampNs,
                String timestampDomain,
                String sensorAxisMapId,
                double x,
                double y,
                double z) {
            requireTimestamp(timestampNs, "gyro timestamp");
            requireText(timestampDomain, "timestampDomain");
            requireText(sensorAxisMapId, "sensorAxisMapId");
            requireFinite(x, "gyro x");
            requireFinite(y, "gyro y");
            requireFinite(z, "gyro z");
            this.timestampNs = timestampNs;
            this.timestampDomain = timestampDomain;
            this.sensorAxisMapId = sensorAxisMapId;
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }

    public static final class RotationSample {
        public final long timestampNs;
        public final String timestampDomain;
        public final double yawRad;
        public final double pitchRad;
        public final double rollRad;
        public final String sensorAxisMapId;

        public RotationSample(
                long timestampNs,
                String timestampDomain,
                double yawRad,
                double pitchRad,
                double rollRad,
                String sensorAxisMapId) {
            requireTimestamp(timestampNs, "rotation timestamp");
            requireText(timestampDomain, "timestampDomain");
            requireFinite(yawRad, "rotation yaw");
            requireFinite(pitchRad, "rotation pitch");
            requireFinite(rollRad, "rotation roll");
            requireText(sensorAxisMapId, "sensorAxisMapId");
            this.timestampNs = timestampNs;
            this.timestampDomain = timestampDomain;
            this.yawRad = yawRad;
            this.pitchRad = pitchRad;
            this.rollRad = rollRad;
            this.sensorAxisMapId = sensorAxisMapId;
        }

        public static RotationSample fromQuaternion(
                long timestampNs,
                double w,
                double x,
                double y,
                double z,
                String timestampDomain,
                String sensorAxisMapId) {
            double norm = Math.sqrt(w * w + x * x + y * y + z * z);
            if (!Double.isFinite(norm) || norm == 0.0) {
                throw new IllegalArgumentException("rotation quaternion must be non-zero");
            }
            w /= norm;
            x /= norm;
            y /= norm;
            z /= norm;
            double roll = Math.atan2(
                    2.0 * (w * z + x * y),
                    1.0 - 2.0 * (y * y + z * z));
            double pitch = Math.asin(clamp(2.0 * (w * y - z * x), -1.0, 1.0));
            double yaw = Math.atan2(
                    2.0 * (w * x + y * z),
                    1.0 - 2.0 * (x * x + y * y));
            return new RotationSample(
                    timestampNs, timestampDomain, yaw, pitch, roll, sensorAxisMapId);
        }
    }

    /**
     * Translation that aligns the current frame to the reference. Flow dimensions
     * allow the estimator to scale a maintained model's 512x384 field into the
     * exact physical producer geometry.
     */
    public static final class OpticalFlow {
        public final long timestampNs;
        public final long referenceTimestampNs;
        public final long frameSequence;
        public final long referenceFrameSequence;
        public final String timestampDomain;
        public final double translationToReferencePixelsX;
        public final double translationToReferencePixelsY;
        public final double rotationToReferenceRad;
        public final double confidence;
        public final double inlierRatio;
        public final int fieldWidth;
        public final int fieldHeight;
        public final String estimatorId;

        public OpticalFlow(
                long timestampNs,
                long referenceTimestampNs,
                long frameSequence,
                long referenceFrameSequence,
                String timestampDomain,
                double translationToReferencePixelsX,
                double translationToReferencePixelsY,
                double rotationToReferenceRad,
                double confidence,
                double inlierRatio,
                int fieldWidth,
                int fieldHeight,
                String estimatorId) {
            requireTimestamp(timestampNs, "flow timestamp");
            requireTimestamp(referenceTimestampNs, "flow reference timestamp");
            if (frameSequence <= 0 || referenceFrameSequence < 0
                    || referenceFrameSequence != frameSequence - 1) {
                throw new IllegalArgumentException(
                        "flow frame sequence must name the current frame and its predecessor");
            }
            requireText(timestampDomain, "timestampDomain");
            requireFinite(translationToReferencePixelsX, "flow x");
            requireFinite(translationToReferencePixelsY, "flow y");
            requireFinite(rotationToReferenceRad, "flow roll");
            if (!Double.isFinite(confidence) || confidence < 0.0 || confidence > 1.0
                    || !Double.isFinite(inlierRatio)
                    || inlierRatio < 0.0 || inlierRatio > 1.0
                    || fieldWidth <= 0 || fieldHeight <= 0) {
                throw new IllegalArgumentException("invalid optical-flow evidence");
            }
            requireText(estimatorId, "estimatorId");
            this.timestampNs = timestampNs;
            this.referenceTimestampNs = referenceTimestampNs;
            this.frameSequence = frameSequence;
            this.referenceFrameSequence = referenceFrameSequence;
            this.timestampDomain = timestampDomain;
            this.translationToReferencePixelsX = translationToReferencePixelsX;
            this.translationToReferencePixelsY = translationToReferencePixelsY;
            this.rotationToReferenceRad = rotationToReferenceRad;
            this.confidence = confidence;
            this.inlierRatio = inlierRatio;
            this.fieldWidth = fieldWidth;
            this.fieldHeight = fieldHeight;
            this.estimatorId = estimatorId;
        }
    }

    public static final class SensorGeometry {
        public final double horizontalFieldOfViewRad;
        public final double verticalFieldOfViewRad;
        public final String calibrationId;
        public final String sensorAxisMapId;

        public SensorGeometry(
                double horizontalFieldOfViewRad,
                double verticalFieldOfViewRad,
                String calibrationId,
                String sensorAxisMapId) {
            if (!Double.isFinite(horizontalFieldOfViewRad)
                    || horizontalFieldOfViewRad <= 0.0
                    || horizontalFieldOfViewRad >= Math.PI
                    || !Double.isFinite(verticalFieldOfViewRad)
                    || verticalFieldOfViewRad <= 0.0
                    || verticalFieldOfViewRad >= Math.PI) {
                throw new IllegalArgumentException("camera field of view must be in (0, pi)");
            }
            requireText(calibrationId, "calibrationId");
            requireText(sensorAxisMapId, "sensorAxisMapId");
            this.horizontalFieldOfViewRad = horizontalFieldOfViewRad;
            this.verticalFieldOfViewRad = verticalFieldOfViewRad;
            this.calibrationId = calibrationId;
            this.sensorAxisMapId = sensorAxisMapId;
        }
    }

    /**
     * One camera frame and the bounded scalar evidence needed to stabilize it.
     * {@code readoutDurationNs} is the elapsed camera-clock time from first to
     * last output row. {@code payload} is opaque to the source lane and can be
     * a Surface frame token, Image, or encoded producer handle in integration.
     */
    public static final class Frame {
        public final long sequenceNumber;
        public final String timestampDomain;
        public final TimestampOrigin timestampOrigin;
        public final long timestampNs;
        public final long readoutDurationNs;
        public final RotationSample rotation;
        public final OpticalFlow opticalFlow;
        public final Object payload;

        public Frame(
                long sequenceNumber,
                String timestampDomain,
                TimestampOrigin timestampOrigin,
                long timestampNs,
                long readoutDurationNs,
                RotationSample rotation,
                OpticalFlow opticalFlow,
                Object payload) {
            if (sequenceNumber < 0) {
                throw new IllegalArgumentException("sequenceNumber must be non-negative");
            }
            requireText(timestampDomain, "timestampDomain");
            this.timestampOrigin = Objects.requireNonNull(
                    timestampOrigin, "timestampOrigin");
            requireTimestamp(timestampNs, "frame timestamp");
            if (readoutDurationNs < 0) {
                throw new IllegalArgumentException("readoutDurationNs must be non-negative");
            }
            this.sequenceNumber = sequenceNumber;
            this.timestampDomain = timestampDomain;
            this.timestampNs = timestampNs;
            this.readoutDurationNs = readoutDurationNs;
            this.rotation = rotation;
            this.opticalFlow = opticalFlow;
            this.payload = Objects.requireNonNull(payload, "payload");
        }
    }

    private static double clamp(double value, double low, double high) {
        return Math.max(low, Math.min(high, value));
    }

    private static void requireFinite(double value, String name) {
        if (!Double.isFinite(value)) throw new IllegalArgumentException(name + " must be finite");
    }

    private static void requireText(String value, String name) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(name + " is required");
        }
    }

    private static void requireTimestamp(long timestampNs, String name) {
        if (timestampNs < 0) {
            throw new IllegalArgumentException(name + " must be a non-negative sensor time");
        }
    }
}
