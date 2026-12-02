package com.particlesdevs.photoncamera.processing.supersteady;

import java.util.Objects;

/**
 * One device-tested producer/encoder combination. A capability is deliberately
 * exact: resolution, frame rate and codec are never inferred from neighboring
 * combinations.
 */
public final class SuperSteadyCapability {
    public static final Size OUTPUT_4K = new Size(3840, 2160);
    public static final Size SOURCE_8K = new Size(7680, 4320);

    public enum Codec {
        AVC("video/avc"),
        HEVC("video/hevc");

        private final String mimeType;

        Codec(String mimeType) {
            this.mimeType = mimeType;
        }

        public String mimeType() {
            return mimeType;
        }
    }

    public enum ProducerPath {
        /** A Camera2/recorder-aligned physical image stream. */
        PHYSICAL_STREAM,
        /** A derived/upscaled/renderer stream. It cannot establish an 8K claim. */
        DERIVED_STREAM,
        /** No physical producer evidence was supplied. */
        UNVERIFIED
    }

    public static final class Size {
        public final int width;
        public final int height;

        public Size(int width, int height) {
            if (width <= 0 || height <= 0) {
                throw new IllegalArgumentException("size dimensions must be positive");
            }
            this.width = width;
            this.height = height;
        }

        public long pixels() {
            return (long) width * height;
        }

        public double aspectRatio() {
            return (double) width / height;
        }

        public boolean contains(Size other) {
            return width >= other.width && height >= other.height;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof Size)) return false;
            Size that = (Size) other;
            return width == that.width && height == that.height;
        }

        @Override
        public int hashCode() {
            return 31 * width + height;
        }

        @Override
        public String toString() {
            return width + "x" + height;
        }
    }

    /**
     * Explicit evidence for the actual camera-side producer. Merely advertising
     * an 8K size is intentionally insufficient.
     */
    public static final class ProducerProof {
        private final ProducerPath producerPath;
        private final String deviceFingerprint;
        private final String cameraId;
        private final String physicalProducerId;
        private final Size observedProducedSize;
        private final String verificationRecordId;
        private final String timestampDomain;
        private final SuperSteadyMoviePipeline.ProducerEvidence producerEvidence;

        private ProducerProof(
                ProducerPath producerPath,
                String deviceFingerprint,
                String cameraId,
                String physicalProducerId,
                Size observedProducedSize,
                String verificationRecordId,
                String timestampDomain,
                SuperSteadyMoviePipeline.ProducerEvidence producerEvidence) {
            this.producerPath = Objects.requireNonNull(producerPath, "producerPath");
            this.deviceFingerprint = deviceFingerprint;
            this.cameraId = cameraId;
            this.physicalProducerId = physicalProducerId;
            this.observedProducedSize = observedProducedSize;
            this.verificationRecordId = verificationRecordId;
            this.timestampDomain = timestampDomain;
            this.producerEvidence = producerEvidence;
        }

        /**
         * Retains a caller assertion as unverified metadata. Identity strings,
         * dimensions and a timestamp label cannot establish physical production.
         */
        public static ProducerProof physical(
                String deviceFingerprint,
                String cameraId,
                String physicalProducerId,
                Size observedProducedSize,
                String verificationRecordId,
                String timestampDomain) {
            requireText(deviceFingerprint, "deviceFingerprint");
            requireText(cameraId, "cameraId");
            requireText(physicalProducerId, "physicalProducerId");
            Objects.requireNonNull(observedProducedSize, "observedProducedSize");
            requireText(verificationRecordId, "verificationRecordId");
            requireText(timestampDomain, "timestampDomain");
            return new ProducerProof(
                    ProducerPath.UNVERIFIED,
                    deviceFingerprint,
                    cameraId,
                    physicalProducerId,
                    observedProducedSize,
                    verificationRecordId,
                    timestampDomain,
                    null);
        }

        static ProducerProof physical(
                SuperSteadyMoviePipeline.ProducerEvidence producerEvidence) {
            Objects.requireNonNull(producerEvidence, "producerEvidence");
            return new ProducerProof(
                    ProducerPath.PHYSICAL_STREAM,
                    producerEvidence.deviceFingerprint(),
                    producerEvidence.cameraId(),
                    producerEvidence.physicalProducerId(),
                    producerEvidence.observedProducedSize(),
                    producerEvidence.verificationRecordId(),
                    producerEvidence.timestampDomain(),
                    producerEvidence);
        }

        public static ProducerProof derived(
                String deviceFingerprint, String cameraId, Size observedProducedSize) {
            requireText(deviceFingerprint, "deviceFingerprint");
            requireText(cameraId, "cameraId");
            Objects.requireNonNull(observedProducedSize, "observedProducedSize");
            return new ProducerProof(
                    ProducerPath.DERIVED_STREAM,
                    deviceFingerprint,
                    cameraId,
                    null,
                    observedProducedSize,
                    null,
                    null,
                    null);
        }

        public static ProducerProof unverified() {
            return new ProducerProof(
                    ProducerPath.UNVERIFIED,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null,
                    null);
        }

        public boolean verifiesPhysicalProduction(Size advertisedSourceSize) {
            return producerEvidence != null
                    && producerPath == ProducerPath.PHYSICAL_STREAM
                    && observedProducedSize != null
                    && producerEvidence.matches(advertisedSourceSize)
                    && observedProducedSize.equals(advertisedSourceSize);
        }

        public ProducerPath producerPath() {
            return producerPath;
        }

        public String deviceFingerprint() {
            return deviceFingerprint;
        }

        public String cameraId() {
            return cameraId;
        }

        public String physicalProducerId() {
            return physicalProducerId;
        }

        public Size observedProducedSize() {
            return observedProducedSize;
        }

        public String verificationRecordId() {
            return verificationRecordId;
        }

        public String timestampDomain() {
            return timestampDomain;
        }
    }

    private final String combinationId;
    private final ProducerProof producerProof;
    private final Size sourceSize;
    private final Size outputSize;
    private final Codec codec;
    private final int framesPerSecond;
    private final int minimumBitrateBps;
    private final int maximumBitrateBps;
    private final long nominalReadoutNs;

    public SuperSteadyCapability(
            String combinationId,
            ProducerProof producerProof,
            Size sourceSize,
            Size outputSize,
            Codec codec,
            int framesPerSecond,
            int minimumBitrateBps,
            int maximumBitrateBps,
            long nominalReadoutNs) {
        requireText(combinationId, "combinationId");
        this.producerProof = Objects.requireNonNull(producerProof, "producerProof");
        this.sourceSize = Objects.requireNonNull(sourceSize, "sourceSize");
        this.outputSize = Objects.requireNonNull(outputSize, "outputSize");
        this.codec = Objects.requireNonNull(codec, "codec");
        if ((outputSize.width & 1) != 0 || (outputSize.height & 1) != 0) {
            throw new IllegalArgumentException("encoded output dimensions must be even");
        }
        if (!sourceSize.contains(outputSize)) {
            throw new IllegalArgumentException("source must not be smaller than encoded output");
        }
        if (framesPerSecond <= 0) {
            throw new IllegalArgumentException("framesPerSecond must be positive");
        }
        if (minimumBitrateBps <= 0
                || maximumBitrateBps < minimumBitrateBps
                || nominalReadoutNs < 0) {
            throw new IllegalArgumentException("invalid bitrate/readout bounds");
        }
        this.combinationId = combinationId;
        this.framesPerSecond = framesPerSecond;
        this.minimumBitrateBps = minimumBitrateBps;
        this.maximumBitrateBps = maximumBitrateBps;
        this.nominalReadoutNs = nominalReadoutNs;
    }

    public boolean isGenuine8kTo4k() {
        return producerProof.verifiesPhysicalProduction(sourceSize)
                && sourceSize.width >= SOURCE_8K.width
                && sourceSize.height >= SOURCE_8K.height
                && outputSize.equals(OUTPUT_4K);
    }

    public boolean supportsExact(
            Size requestedOutput, Codec requestedCodec, int requestedFramesPerSecond) {
        return outputSize.equals(requestedOutput)
                && codec == requestedCodec
                && framesPerSecond == requestedFramesPerSecond;
    }

    public String combinationId() {
        return combinationId;
    }

    public ProducerProof producerProof() {
        return producerProof;
    }

    public Size sourceSize() {
        return sourceSize;
    }

    public Size outputSize() {
        return outputSize;
    }

    public Codec codec() {
        return codec;
    }

    public int framesPerSecond() {
        return framesPerSecond;
    }

    public int minimumBitrateBps() {
        return minimumBitrateBps;
    }

    public int maximumBitrateBps() {
        return maximumBitrateBps;
    }

    public long nominalReadoutNs() {
        return nominalReadoutNs;
    }

    private static boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }

    private static void requireText(String value, String name) {
        if (!hasText(value)) throw new IllegalArgumentException(name + " is required");
    }
}
