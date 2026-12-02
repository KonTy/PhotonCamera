package com.particlesdevs.photoncamera.processing.supersteady;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Objects;

/**
 * Immutable real-time output plan. The plan fixes capture/output cadence at the
 * same rate and is the identity carried through export and provenance.
 */
public final class SuperSteadyOutputPlan {
    private static final int SCHEMA_VERSION = 1;

    public enum Classification {
        GENUINE_8K_OVERSCAN_4K,
        VERIFIED_EXACT_COMBINATION,
        UNVERIFIED
    }

    public static final class Saved {
        private final String canonicalForm;
        private final String identity;

        public Saved(String canonicalForm, String identity) {
            if (canonicalForm == null || canonicalForm.isEmpty()
                    || identity == null || identity.isEmpty()) {
                throw new IllegalArgumentException("saved plan values must not be empty");
            }
            if (!sha256(canonicalForm).equals(identity)) {
                throw new SuperSteadyException(
                        SuperSteadyException.Code.OUTPUT_FAILURE,
                        "saved output-plan identity does not match its canonical form");
            }
            this.canonicalForm = canonicalForm;
            this.identity = identity;
        }

        public String canonicalForm() {
            return canonicalForm;
        }

        public String identity() {
            return identity;
        }

        @Override
        public boolean equals(Object other) {
            if (this == other) return true;
            if (!(other instanceof Saved)) return false;
            Saved that = (Saved) other;
            return canonicalForm.equals(that.canonicalForm)
                    && identity.equals(that.identity);
        }

        @Override
        public int hashCode() {
            return 31 * canonicalForm.hashCode() + identity.hashCode();
        }
    }

    private final String sessionId;
    private final String destinationKey;
    private final SuperSteadyCapability capability;
    private final Classification classification;
    private final int requestedBitrateBps;
    private final int bitrateBps;
    private final String canonicalForm;
    private final String identity;

    SuperSteadyOutputPlan(
            String sessionId,
            String destinationKey,
            SuperSteadyCapability capability,
            Classification classification,
            int requestedBitrateBps,
            int bitrateBps) {
        requireText(sessionId, "sessionId");
        requireText(destinationKey, "destinationKey");
        this.capability = Objects.requireNonNull(capability, "capability");
        this.classification = Objects.requireNonNull(classification, "classification");
        if (classification != Classification.UNVERIFIED
                && !capability.producerProof().verifiesPhysicalProduction(
                        capability.sourceSize())) {
            throw new SuperSteadyException(
                    SuperSteadyException.Code.UNSUPPORTED_CAPABILITY,
                    "verified output plans require aligned physical producer evidence");
        }
        if (classification
                == Classification.GENUINE_8K_OVERSCAN_4K
                && !capability.isGenuine8kTo4k()) {
            throw new SuperSteadyException(
                    SuperSteadyException.Code.UNSUPPORTED_CAPABILITY,
                    "genuine 8K classification requires aligned physical producer evidence");
        }
        if (requestedBitrateBps <= 0 || bitrateBps <= 0) {
            throw new IllegalArgumentException("bitrates must be positive");
        }
        this.sessionId = sessionId;
        this.destinationKey = destinationKey;
        this.requestedBitrateBps = requestedBitrateBps;
        this.bitrateBps = bitrateBps;
        canonicalForm = buildCanonicalForm();
        identity = sha256(canonicalForm);
    }

    public String sessionId() {
        return sessionId;
    }

    public String destinationKey() {
        return destinationKey;
    }

    public SuperSteadyCapability capability() {
        return capability;
    }

    public Classification classification() {
        return classification;
    }

    public int requestedBitrateBps() {
        return requestedBitrateBps;
    }

    public int bitrateBps() {
        return bitrateBps;
    }

    public int captureFramesPerSecond() {
        return capability.framesPerSecond();
    }

    public int outputFramesPerSecond() {
        return capability.framesPerSecond();
    }

    public double playbackRate() {
        return 1.0;
    }

    public String identity() {
        return identity;
    }

    public Saved saved() {
        return new Saved(canonicalForm, identity);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof SuperSteadyOutputPlan)) return false;
        SuperSteadyOutputPlan that = (SuperSteadyOutputPlan) other;
        return identity.equals(that.identity)
                && canonicalForm.equals(that.canonicalForm);
    }

    @Override
    public int hashCode() {
        return 31 * identity.hashCode() + canonicalForm.hashCode();
    }

    @Override
    public String toString() {
        return "SuperSteadyOutputPlan{"
                + capability.outputSize()
                + ", " + capability.codec()
                + ", " + capability.framesPerSecond() + "fps"
                + ", " + classification
                + ", identity=" + identity
                + '}';
    }

    private String buildCanonicalForm() {
        SuperSteadyCapability.ProducerProof proof = capability.producerProof();
        StringBuilder out = new StringBuilder(512);
        append(out, "schema", Integer.toString(SCHEMA_VERSION));
        append(out, "mode", "SUPER_STEADY_REALTIME_GYRO_OPTICAL_FLOW");
        append(out, "session", sessionId);
        append(out, "destination", destinationKey);
        append(out, "combination", capability.combinationId());
        append(out, "classification", classification.name());
        append(out, "source", capability.sourceSize().toString());
        append(out, "output", capability.outputSize().toString());
        append(out, "codec", capability.codec().name());
        append(out, "captureFps", Integer.toString(capability.framesPerSecond()));
        append(out, "outputFps", Integer.toString(capability.framesPerSecond()));
        append(out, "playbackRate", "1");
        append(out, "requestedBitrate", Integer.toString(requestedBitrateBps));
        append(out, "bitrate", Integer.toString(bitrateBps));
        append(out, "readoutNs", Long.toString(capability.nominalReadoutNs()));
        append(out, "producerPath", proof.producerPath().name());
        append(out, "device", proof.deviceFingerprint());
        append(out, "camera", proof.cameraId());
        append(out, "producer", proof.physicalProducerId());
        append(out, "observedSource", String.valueOf(proof.observedProducedSize()));
        append(out, "proof", proof.verificationRecordId());
        append(out, "clock", proof.timestampDomain());
        return out.toString();
    }

    private static void append(StringBuilder out, String key, String value) {
        out.append(key).append('=');
        if (value != null) {
            out.append(value.replace("\\", "\\\\").replace("\n", "\\n").replace(";", "\\;"));
        }
        out.append(';');
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                hex.append(String.format("%02x", b & 0xff));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError("SHA-256 is required by the Java runtime", e);
        }
    }

    private static void requireText(String value, String name) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(name + " is required");
        }
    }
}
