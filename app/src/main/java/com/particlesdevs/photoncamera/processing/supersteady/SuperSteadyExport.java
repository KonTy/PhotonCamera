package com.particlesdevs.photoncamera.processing.supersteady;

import java.io.IOException;
import java.util.Objects;

/** Streaming export contracts; no caller supplies an unbounded frame collection. */
public final class SuperSteadyExport {
    private SuperSteadyExport() {}

    public static final class Provenance {
        private final SuperSteadyOutputPlan.Saved savedPlan;
        private final String sourceDeviceFingerprint;
        private final String sourceCameraId;
        private final String physicalProducerId;
        private final String producerVerificationRecordId;
        private final SuperSteadyCapability.Size physicalSourceSize;
        private final SuperSteadyCapability.Size outputSize;
        private final long frameCount;
        private final long stabilizedFrameCount;
        private final long firstSourceTimestampNs;
        private final long lastSourceTimestampNs;
        private final long lastOutputTimestampNs;
        private final double maximumWidthCropFraction;
        private final double maximumHeightCropFraction;
        private final double playbackRate;

        Provenance(
                SuperSteadyOutputPlan.Saved savedPlan,
                SuperSteadyCapability.ProducerProof producerProof,
                SuperSteadyCapability.Size outputSize,
                long frameCount,
                long stabilizedFrameCount,
                long firstSourceTimestampNs,
                long lastSourceTimestampNs,
                long lastOutputTimestampNs,
                double maximumWidthCropFraction,
                double maximumHeightCropFraction) {
            this.savedPlan = Objects.requireNonNull(savedPlan, "savedPlan");
            Objects.requireNonNull(producerProof, "producerProof");
            if (!producerProof.verifiesPhysicalProduction(
                    producerProof.observedProducedSize())) {
                throw new SuperSteadyException(
                        SuperSteadyException.Code.OUTPUT_FAILURE,
                        "output provenance has no physical producer proof");
            }
            this.outputSize = Objects.requireNonNull(outputSize, "outputSize");
            if (frameCount < 2
                    || stabilizedFrameCount <= 0
                    || stabilizedFrameCount > frameCount
                    || lastSourceTimestampNs < firstSourceTimestampNs
                    || lastOutputTimestampNs < 0) {
                throw new IllegalArgumentException("invalid exported frame provenance");
            }
            sourceDeviceFingerprint = producerProof.deviceFingerprint();
            sourceCameraId = producerProof.cameraId();
            physicalProducerId = producerProof.physicalProducerId();
            producerVerificationRecordId = producerProof.verificationRecordId();
            physicalSourceSize = producerProof.observedProducedSize();
            this.frameCount = frameCount;
            this.stabilizedFrameCount = stabilizedFrameCount;
            this.firstSourceTimestampNs = firstSourceTimestampNs;
            this.lastSourceTimestampNs = lastSourceTimestampNs;
            this.lastOutputTimestampNs = lastOutputTimestampNs;
            this.maximumWidthCropFraction = maximumWidthCropFraction;
            this.maximumHeightCropFraction = maximumHeightCropFraction;
            playbackRate = 1.0;
        }

        public SuperSteadyOutputPlan.Saved savedPlan() {
            return savedPlan;
        }

        public String sourceDeviceFingerprint() {
            return sourceDeviceFingerprint;
        }

        public String sourceCameraId() {
            return sourceCameraId;
        }

        public String physicalProducerId() {
            return physicalProducerId;
        }

        public String producerVerificationRecordId() {
            return producerVerificationRecordId;
        }

        public SuperSteadyCapability.Size physicalSourceSize() {
            return physicalSourceSize;
        }

        public SuperSteadyCapability.Size outputSize() {
            return outputSize;
        }

        public long frameCount() {
            return frameCount;
        }

        public long stabilizedFrameCount() {
            return stabilizedFrameCount;
        }

        public long firstSourceTimestampNs() {
            return firstSourceTimestampNs;
        }

        public long lastSourceTimestampNs() {
            return lastSourceTimestampNs;
        }

        public long lastOutputTimestampNs() {
            return lastOutputTimestampNs;
        }

        public double maximumWidthCropFraction() {
            return maximumWidthCropFraction;
        }

        public double maximumHeightCropFraction() {
            return maximumHeightCropFraction;
        }

        public double playbackRate() {
            return playbackRate;
        }
    }

    /**
     * Atomically reserves a fresh destination without replacing any prior
     * output. Implementations may use a provider/SAF exclusive create or a
     * temporary target followed by no-replace atomic commit.
     */
    public interface OutputStore {
        Writer reserveNew(SuperSteadyOutputPlan plan)
                throws IOException, SuperSteadyException;
    }

    /**
     * One writer owns exactly one reserved output. It must test cancellation at
     * every long-running encode/mux boundary and before committing.
     */
    public interface Writer extends AutoCloseable {
        void writeFrame(
                Object sourcePayload,
                SuperSteadyFrameTransform transform,
                SuperSteadyCancellationToken cancellationToken)
                throws IOException, SuperSteadyException;

        void commit(
                Provenance provenance,
                SuperSteadyCancellationToken cancellationToken)
                throws IOException, SuperSteadyException;

        void abort() throws IOException;

        @Override
        void close() throws IOException;
    }

    public static void requireMatchingSavedIdentity(
            SuperSteadyOutputPlan plan, SuperSteadyOutputPlan.Saved saved) {
        Objects.requireNonNull(plan, "plan");
        Objects.requireNonNull(saved, "saved");
        if (!plan.saved().equals(saved)) {
            throw new SuperSteadyException(
                    SuperSteadyException.Code.OUTPUT_FAILURE,
                    "output saved-plan identity changed before export");
        }
    }
}
