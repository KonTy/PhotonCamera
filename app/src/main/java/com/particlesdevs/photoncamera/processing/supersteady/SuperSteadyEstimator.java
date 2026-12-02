package com.particlesdevs.photoncamera.processing.supersteady;

import java.util.Objects;

/**
 * Real-time, one-frame-at-a-time gyro/rotation/optical-flow estimator.
 *
 * <p>The camera gyroscope is mapped as x=pitch, y=yaw and z=roll by the
 * declared sensor axis-map id. A separate rotation-vector sample anchors
 * horizon drift; optical flow corrects the calibrated gyro residual. Persistent
 * motion is passed by exponential low-pass paths, so it remains deliberate pan
 * rather than being cancelled as shake.
 */
public final class SuperSteadyEstimator {
    private static final long NS_PER_SECOND = 1_000_000_000L;

    private final SuperSteadyOutputPlan plan;
    private final SuperSteadyGuardrails guardrails;
    private final SuperSteadyMotion.SensorGeometry geometry;
    private final SuperSteadyTimestampContract timestampContract;
    private final GyroRing gyroRing;
    private long originTimestampNs = Long.MIN_VALUE;
    private long previousFrameTimestampNs = Long.MIN_VALUE;
    private long previousFrameSequence = -1L;
    private long expectedFramePeriodNs;

    private double cameraPitchRad;
    private double cameraYawRad;
    private double cameraRollRad;
    private double intentionalPitchRad;
    private double intentionalYawRad;
    private double intentionalRollRad;
    private double baselineRotationRollRad;
    private double intentionalRotationRollRad;

    private double opticalPathX;
    private double opticalPathY;
    private double opticalPathRollRad;
    private double intentionalOpticalX;
    private double intentionalOpticalY;
    private double intentionalOpticalRollRad;

    private long framesEstimated;

    public SuperSteadyEstimator(
            SuperSteadyOutputPlan plan,
            SuperSteadyGuardrails guardrails,
            SuperSteadyMotion.SensorGeometry geometry) {
        this.plan = Objects.requireNonNull(plan, "plan");
        this.guardrails = Objects.requireNonNull(guardrails, "guardrails");
        this.geometry = Objects.requireNonNull(geometry, "geometry");
        timestampContract = new SuperSteadyTimestampContract(plan, geometry);
        gyroRing = new GyroRing(guardrails.maximumRetainedGyroSamples());
        expectedFramePeriodNs = timestampContract.nominalFramePeriodNs();
    }

    /**
     * Adds one calibrated sensor event. The fixed ring rejects overflow rather
     * than dropping evidence and silently degrading to crop/EIS.
     */
    public synchronized void addGyroSample(
            SuperSteadyMotion.GyroSample sample,
            SuperSteadyCancellationToken cancellationToken) {
        cancellationToken = requireToken(cancellationToken);
        cancellationToken.throwIfCancelled();
        timestampContract.requireGyroSample(sample);
        gyroRing.add(sample);
    }

    public synchronized SuperSteadyFrameTransform estimate(
            SuperSteadyMotion.Frame frame,
            SuperSteadyGuardrails.RuntimeState runtimeState,
            SuperSteadyCancellationToken cancellationToken) {
        Objects.requireNonNull(frame, "frame");
        Objects.requireNonNull(runtimeState, "runtimeState");
        cancellationToken = requireToken(cancellationToken);
        cancellationToken.throwIfCancelled();

        SuperSteadyGuardrails.Decision decision = guardrails.evaluate(runtimeState);
        if (!decision.mayContinue()) {
            throw new SuperSteadyException(
                    SuperSteadyException.Code.GUARDRAIL,
                    "Super Steady stopped: " + decision);
        }
        validateReadout(frame);

        if (previousFrameTimestampNs == Long.MIN_VALUE) {
            timestampContract.requireAnchor(frame);
            return estimateAnchor(frame, cancellationToken);
        }
        timestampContract.requireNext(
                previousFrameSequence, previousFrameTimestampNs, frame);
        long deltaNs;
        try {
            deltaNs = Math.subtractExact(frame.timestampNs, previousFrameTimestampNs);
        } catch (ArithmeticException e) {
            throw new SuperSteadyException(
                    SuperSteadyException.Code.INVALID_TIMING,
                    "camera frame timestamp subtraction overflowed",
                    e);
        }
        if (deltaNs <= 0) {
            throw new SuperSteadyException(
                    SuperSteadyException.Code.INVALID_TIMING,
                    "camera frame timestamps must be strictly increasing");
        }
        double jitterFraction =
                Math.abs((double) deltaNs - expectedFramePeriodNs) / expectedFramePeriodNs;
        if (jitterFraction > guardrails.maximumTimingJitterFraction()) {
            throw new SuperSteadyException(
                    SuperSteadyException.Code.INVALID_TIMING,
                    "frame interval " + deltaNs + "ns exceeds "
                            + guardrails.maximumTimingJitterFraction()
                            + " jitter around nominal " + expectedFramePeriodNs + "ns");
        }

        SuperSteadyMotion.OpticalFlow flow = validateFlow(frame);
        double[] integrated = gyroRing.integrate(
                previousFrameTimestampNs, frame.timestampNs);
        double[] rates = gyroRing.rateAt(frame.timestampNs);
        cancellationToken.throwIfCancelled();

        double deltaSeconds = (double) deltaNs / NS_PER_SECOND;
        double alpha = deltaSeconds
                / (guardrails.intentionalMotionSeconds() + deltaSeconds);
        cameraPitchRad += integrated[0];
        cameraYawRad += integrated[1];
        cameraRollRad += integrated[2];
        intentionalPitchRad += alpha * (cameraPitchRad - intentionalPitchRad);
        intentionalYawRad += alpha * (cameraYawRad - intentionalYawRad);
        intentionalRollRad += alpha * (cameraRollRad - intentionalRollRad);

        double residualPitch = cameraPitchRad - intentionalPitchRad;
        double residualYaw = cameraYawRad - intentionalYawRad;
        double residualRoll = cameraRollRad - intentionalRollRad;

        double rotationRoll = normalizeAngle(
                frame.rotation.rollRad - baselineRotationRollRad);
        intentionalRotationRollRad += alpha
                * (rotationRoll - intentionalRotationRollRad);
        double rotationRollResidual = normalizeAngle(
                rotationRoll - intentionalRotationRollRad);

        SuperSteadyCapability.Size sourceSize = plan.capability().sourceSize();
        double gyroX = -residualYaw * sourceSize.width / geometry.horizontalFieldOfViewRad;
        double gyroY = -residualPitch * sourceSize.height / geometry.verticalFieldOfViewRad;
        double gyroRoll = -residualRoll;
        double horizonCorrection = clamp(
                -rotationRollResidual,
                -guardrails.maximumHorizonCorrectionRad(),
                guardrails.maximumHorizonCorrectionRad());

        double flowX = flow.translationToReferencePixelsX
                * sourceSize.width / flow.fieldWidth;
        double flowY = flow.translationToReferencePixelsY
                * sourceSize.height / flow.fieldHeight;
        opticalPathX += flowX;
        opticalPathY += flowY;
        opticalPathRollRad += flow.rotationToReferenceRad;
        intentionalOpticalX += alpha * (opticalPathX - intentionalOpticalX);
        intentionalOpticalY += alpha * (opticalPathY - intentionalOpticalY);
        intentionalOpticalRollRad += alpha
                * (opticalPathRollRad - intentionalOpticalRollRad);
        double flowResidualX = opticalPathX - intentionalOpticalX;
        double flowResidualY = opticalPathY - intentionalOpticalY;
        double flowResidualRoll = opticalPathRollRad - intentionalOpticalRollRad;

        double quality = Math.min(1.0, Math.sqrt(
                flow.confidence * flow.inlierRatio
                        / (guardrails.minimumFlowConfidence()
                        * guardrails.minimumFlowInlierRatio())));
        double flowWeight = guardrails.maximumFlowWeight() * quality;
        double fusedX = (1.0 - flowWeight) * gyroX + flowWeight * flowResidualX;
        double fusedY = (1.0 - flowWeight) * gyroY + flowWeight * flowResidualY;
        double fusedRoll = (1.0 - flowWeight) * gyroRoll
                + flowWeight * flowResidualRoll;

        double readoutSeconds = (double) frame.readoutDurationNs / NS_PER_SECOND;
        double rollingX = -rates[1] * sourceSize.width
                / geometry.horizontalFieldOfViewRad * readoutSeconds * 0.5;
        double rollingY = -rates[0] * sourceSize.height
                / geometry.verticalFieldOfViewRad * readoutSeconds * 0.5;

        long outputTimestampNs;
        try {
            outputTimestampNs = Math.subtractExact(frame.timestampNs, originTimestampNs);
        } catch (ArithmeticException e) {
            throw new SuperSteadyException(
                    SuperSteadyException.Code.INVALID_TIMING,
                    "relative output timestamp overflowed",
                    e);
        }
        SuperSteadyFrameTransform.Evidence evidence =
                new SuperSteadyFrameTransform.Evidence(
                        SuperSteadyFrameTransform.EvidenceKind
                                .GYRO_ROTATION_OPTICAL_FLOW,
                        1.0 - flowWeight,
                        flowWeight,
                        flow.confidence,
                        flow.inlierRatio);
        SuperSteadyFrameTransform transform = SuperSteadyFrameTransform.create(
                frame.sequenceNumber,
                frame.timestampDomain,
                frame.timestampOrigin,
                frame.timestampNs,
                frame.readoutDurationNs,
                outputTimestampNs,
                expectedFramePeriodNs,
                sourceSize,
                plan.capability().outputSize(),
                fusedX,
                fusedY,
                horizonCorrection,
                fusedRoll,
                -rollingX,
                -rollingY,
                rollingX,
                rollingY,
                evidence,
                guardrails);

        previousFrameTimestampNs = frame.timestampNs;
        previousFrameSequence = frame.sequenceNumber;
        framesEstimated++;
        gyroRing.pruneBefore(
                Math.max(Long.MIN_VALUE, frame.timestampNs - expectedFramePeriodNs * 2L));
        return transform;
    }

    public synchronized int retainedGyroSamples() {
        return gyroRing.size();
    }

    public synchronized long framesEstimated() {
        return framesEstimated;
    }

    private SuperSteadyFrameTransform estimateAnchor(
            SuperSteadyMotion.Frame frame,
            SuperSteadyCancellationToken cancellationToken) {
        cancellationToken.throwIfCancelled();
        originTimestampNs = frame.timestampNs;
        previousFrameTimestampNs = frame.timestampNs;
        previousFrameSequence = frame.sequenceNumber;
        baselineRotationRollRad = frame.rotation.rollRad;
        framesEstimated = 1;
        SuperSteadyFrameTransform transform = SuperSteadyFrameTransform.create(
                frame.sequenceNumber,
                frame.timestampDomain,
                frame.timestampOrigin,
                frame.timestampNs,
                frame.readoutDurationNs,
                0L,
                expectedFramePeriodNs,
                plan.capability().sourceSize(),
                plan.capability().outputSize(),
                0.0,
                0.0,
                0.0,
                0.0,
                0.0,
                0.0,
                0.0,
                0.0,
                SuperSteadyFrameTransform.Evidence.anchor(),
                guardrails);
        gyroRing.pruneBefore(
                Math.max(Long.MIN_VALUE, frame.timestampNs - expectedFramePeriodNs * 2L));
        return transform;
    }

    private void validateReadout(SuperSteadyMotion.Frame frame) {
        if (frame.readoutDurationNs > guardrails.maximumReadoutNs()) {
            throw new SuperSteadyException(
                    SuperSteadyException.Code.GUARDRAIL,
                    "readout " + frame.readoutDurationNs
                            + "ns exceeds configured rolling-shutter limit "
                            + guardrails.maximumReadoutNs() + "ns");
        }
        long nominal = plan.capability().nominalReadoutNs();
        if (nominal > 0 && frame.readoutDurationNs <= 0) {
            throw new SuperSteadyException(
                    SuperSteadyException.Code.INVALID_MOTION_EVIDENCE,
                    "verified rolling-shutter readout input is missing");
        }
        if (nominal > 0 && frame.readoutDurationNs > nominal * 2L) {
            throw new SuperSteadyException(
                    SuperSteadyException.Code.INVALID_MOTION_EVIDENCE,
                    "frame readout " + frame.readoutDurationNs
                            + "ns does not match verified producer evidence "
                            + nominal + "ns");
        }
    }

    private SuperSteadyMotion.OpticalFlow validateFlow(SuperSteadyMotion.Frame frame) {
        SuperSteadyMotion.OpticalFlow flow = frame.opticalFlow;
        if (flow == null) {
            throw new SuperSteadyException(
                    SuperSteadyException.Code.INVALID_MOTION_EVIDENCE,
                    "optical flow is required after the session anchor; ordinary EIS is not "
                            + "exported as Super Steady");
        }
        if (flow.confidence < guardrails.minimumFlowConfidence()
                || flow.inlierRatio < guardrails.minimumFlowInlierRatio()) {
            throw new SuperSteadyException(
                    SuperSteadyException.Code.INVALID_MOTION_EVIDENCE,
                    "optical-flow evidence is below confidence/inlier guardrails");
        }
        return flow;
    }

    private static double clamp(double value, double low, double high) {
        return Math.max(low, Math.min(high, value));
    }

    private static double normalizeAngle(double value) {
        double result = value % (Math.PI * 2.0);
        if (result > Math.PI) return result - Math.PI * 2.0;
        if (result < -Math.PI) return result + Math.PI * 2.0;
        return result;
    }

    private static SuperSteadyCancellationToken requireToken(
            SuperSteadyCancellationToken token) {
        return Objects.requireNonNull(token, "cancellationToken");
    }

    private static final class GyroRing {
        private final SuperSteadyMotion.GyroSample[] samples;
        private long lastTimestampNs = Long.MIN_VALUE;
        private int size;

        GyroRing(int capacity) {
            samples = new SuperSteadyMotion.GyroSample[capacity];
        }

        void add(SuperSteadyMotion.GyroSample sample) {
            if (sample.timestampNs <= lastTimestampNs) {
                throw new SuperSteadyException(
                        SuperSteadyException.Code.INVALID_MOTION_EVIDENCE,
                        "gyro timestamps must be strictly increasing");
            }
            if (size == samples.length) {
                throw new SuperSteadyException(
                        SuperSteadyException.Code.GUARDRAIL,
                        "gyro evidence exceeded bounded capacity " + samples.length);
            }
            samples[size++] = sample;
            lastTimestampNs = sample.timestampNs;
        }

        double[] integrate(long startNs, long endNs) {
            if (size == 0
                    || samples[0].timestampNs > startNs
                    || samples[size - 1].timestampNs < endNs) {
                throw new SuperSteadyException(
                        SuperSteadyException.Code.INVALID_MOTION_EVIDENCE,
                        "gyro samples do not span frame interval "
                                + startNs + ".." + endNs);
            }
            double[] total = new double[3];
            double[] cursor = rateAt(startNs);
            long cursorNs = startNs;
            for (int i = 0; i < size; i++) {
                long sampleNs = samples[i].timestampNs;
                if (sampleNs <= cursorNs || sampleNs >= endNs) continue;
                double[] next = rateAt(sampleNs);
                addTrapezoid(total, cursor, next, sampleNs - cursorNs);
                cursor = next;
                cursorNs = sampleNs;
            }
            addTrapezoid(total, cursor, rateAt(endNs), endNs - cursorNs);
            return total;
        }

        double[] rateAt(long timestampNs) {
            if (size == 0
                    || samples[0].timestampNs > timestampNs
                    || samples[size - 1].timestampNs < timestampNs) {
                throw new SuperSteadyException(
                        SuperSteadyException.Code.INVALID_MOTION_EVIDENCE,
                        "gyro sample is unavailable at " + timestampNs);
            }
            int low = 0;
            int high = size - 1;
            while (low <= high) {
                int middle = (low + high) >>> 1;
                long middleTimestamp = samples[middle].timestampNs;
                if (middleTimestamp < timestampNs) low = middle + 1;
                else if (middleTimestamp > timestampNs) high = middle - 1;
                else return values(samples[middle]);
            }
            int next = low;
            SuperSteadyMotion.GyroSample a = samples[next - 1];
            SuperSteadyMotion.GyroSample b = samples[next];
            double fraction = (double) (timestampNs - a.timestampNs)
                    / (b.timestampNs - a.timestampNs);
            return new double[]{
                    a.x + fraction * (b.x - a.x),
                    a.y + fraction * (b.y - a.y),
                    a.z + fraction * (b.z - a.z)
            };
        }

        void pruneBefore(long timestampNs) {
            if (size <= 2 || samples[size - 2].timestampNs < timestampNs) return;
            int keepFrom = 0;
            while (keepFrom + 1 < size
                    && samples[keepFrom + 1].timestampNs <= timestampNs) {
                keepFrom++;
            }
            int keep = size - keepFrom;
            if (keepFrom == 0 || keep >= size) return;
            System.arraycopy(samples, keepFrom, samples, 0, keep);
            for (int i = keep; i < size; i++) samples[i] = null;
            size = keep;
        }

        int size() {
            return size;
        }

        private static double[] values(SuperSteadyMotion.GyroSample sample) {
            return new double[]{sample.x, sample.y, sample.z};
        }

        private static void addTrapezoid(
                double[] total, double[] a, double[] b, long durationNs) {
            double seconds = (double) durationNs / NS_PER_SECOND;
            for (int i = 0; i < total.length; i++) {
                total[i] += (a[i] + b[i]) * 0.5 * seconds;
            }
        }
    }
}
