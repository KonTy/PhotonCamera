package com.particlesdevs.photoncamera.capture;

import com.particlesdevs.photoncamera.processing.supersteady.SuperSteadyCapability;
import com.particlesdevs.photoncamera.processing.supersteady.SuperSteadyOutputPlan;
import com.particlesdevs.photoncamera.processing.supersteady.SuperSteadyPlanner;

import java.util.List;
import java.util.Objects;

/** Exact capture/output recipe for the verified hike/run Super Steady mode. */
public final class SuperSteadyCaptureSpec {
    public static final String HIKE_RUN_PRESET = "hike-run-4k-1080-30";
    public static final String TIMESTAMP_DOMAIN =
            "ANDROID_ELAPSED_REALTIME_NANOS";
    public static final SuperSteadyCapability.Size SOURCE_SIZE =
            new SuperSteadyCapability.Size(3840, 2160);
    public static final SuperSteadyCapability.Size OUTPUT_SIZE =
            new SuperSteadyCapability.Size(1920, 1080);
    public static final int FRAMES_PER_SECOND = 30;
    public static final int ANALYSIS_WIDTH = 512;
    public static final int ANALYSIS_HEIGHT = 384;
    public static final int DEFAULT_BITRATE_BPS = 50_000_000;
    public static final int MAX_SOURCE_DURATION_MS = 15 * 60 * 1000;
    public static final int MAX_SOURCE_FRAMES =
            FRAMES_PER_SECOND * MAX_SOURCE_DURATION_MS / 1000;
    public static final SuperSteadyCapability.Codec CODEC = SuperSteadyCapability.Codec.HEVC;

    private static final String COMBINATION_PREFIX = "super-steady-hike-run-";

    private final String preset;
    private final int bitrateBps;

    public SuperSteadyCaptureSpec(String preset, int bitrateBps) {
        if (!supportsPreset(preset))
            throw new IllegalArgumentException("Unsupported Super Steady preset: " + preset);
        if (bitrateBps <= 0)
            throw new IllegalArgumentException("Super Steady bitrate must be positive");
        this.preset = preset;
        this.bitrateBps = bitrateBps;
    }

    public static boolean supportsPreset(String preset) {
        return HIKE_RUN_PRESET.equals(preset);
    }

    public String preset() {
        return preset;
    }

    public String sourceResolution() {
        return SOURCE_SIZE.toString();
    }

    public SuperSteadyCapability.Size sourceSize() {
        return SOURCE_SIZE;
    }

    public SuperSteadyCapability.Size outputSize() {
        return OUTPUT_SIZE;
    }

    public int framesPerSecond() {
        return FRAMES_PER_SECOND;
    }

    public int bitrateBps() {
        return bitrateBps;
    }

    public SuperSteadyCapability capability(
            SuperSteadyCapability.ProducerProof proof, String verificationRecordId) {
        Objects.requireNonNull(proof, "proof");
        if (!proof.verifiesPhysicalProduction(SOURCE_SIZE))
            throw new IllegalArgumentException("Super Steady requires a physical camera stream");
        if (verificationRecordId == null || verificationRecordId.trim().isEmpty())
            throw new IllegalArgumentException("Super Steady verification record is required");
        return new SuperSteadyCapability(
                COMBINATION_PREFIX + verificationRecordId,
                proof,
                SOURCE_SIZE,
                OUTPUT_SIZE,
                CODEC,
                FRAMES_PER_SECOND,
                20_000_000,
                100_000_000,
                0L);
    }

    public SuperSteadyOutputPlan plan(
            String sessionId,
            String destinationKey,
            SuperSteadyCapability capability) {
        return new SuperSteadyPlanner(
                com.particlesdevs.photoncamera.processing.supersteady
                        .SuperSteadyGuardrails.runningDefaults())
                .plan(new SuperSteadyPlanner.Request(
                        sessionId,
                        destinationKey,
                        capability.outputSize(),
                        capability.codec(),
                        capability.framesPerSecond(),
                        bitrateBps,
                        List.of()),
                        List.of(capability));
    }
}
