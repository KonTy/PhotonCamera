package com.particlesdevs.photoncamera.processing.supersteady;

final class SuperSteadyTestFixtures {
    static final String AXIS_MAP = "oppo-main-camera-axis-v1";
    static final String CLOCK_DOMAIN = "CAMERA_SENSOR_NS";
    static final long FRAME_PERIOD_NS = 33_333_333L;

    private SuperSteadyTestFixtures() {}

    static SuperSteadyGuardrails guardrails() {
        return SuperSteadyGuardrails.runningDefaults();
    }

    static SuperSteadyGuardrails boundedGuardrails() {
        return new SuperSteadyGuardrails(
                0.08,
                0.18,
                Math.toRadians(4.0),
                Math.toRadians(3.0),
                0.20,
                0.55,
                0.45,
                0.55,
                0.75,
                32,
                8,
                50_000_000L,
                12,
                SuperSteadyGuardrails.RuntimeState.THERMAL_SEVERE,
                1);
    }

    static SuperSteadyCapability claimed8kTo4k() {
        SuperSteadyCapability.Size source = SuperSteadyCapability.SOURCE_8K;
        return new SuperSteadyCapability(
                "claimed-8k-to-uhd-hevc-30",
                SuperSteadyCapability.ProducerProof.physical(
                        "device-under-test",
                        "0",
                        "physical-main-8k-sensor",
                        source,
                        "device-verification-record-17",
                        "CAMERA_SENSOR_NS"),
                source,
                SuperSteadyCapability.OUTPUT_4K,
                SuperSteadyCapability.Codec.HEVC,
                30,
                40_000_000,
                100_000_000,
                18_000_000L);
    }

    static SuperSteadyCapability claimed4kTo1080Fallback() {
        SuperSteadyCapability.Size source = new SuperSteadyCapability.Size(4096, 2304);
        return new SuperSteadyCapability(
                "claimed-4k-to-1080-avc-30",
                SuperSteadyCapability.ProducerProof.physical(
                        "device-under-test",
                        "0",
                        "physical-main-4k-producer",
                        source,
                        "device-verification-record-21",
                        "CAMERA_SENSOR_NS"),
                source,
                new SuperSteadyCapability.Size(1920, 1080),
                SuperSteadyCapability.Codec.AVC,
                30,
                12_000_000,
                40_000_000,
                16_000_000L);
    }

    static SuperSteadyOutputPlan plan8k30(SuperSteadyGuardrails guardrails) {
        SuperSteadyCapability capability = claimed8kTo4k();
        return new SuperSteadyOutputPlan(
                "super-steady-session-001",
                "VID_SUPER_STEADY_001.mp4",
                capability,
                SuperSteadyOutputPlan.Classification.UNVERIFIED,
                75_000_000,
                Math.max(
                        capability.minimumBitrateBps(),
                        Math.min(
                                75_000_000,
                                capability.maximumBitrateBps())));
    }

    static SuperSteadyPlanner.Request request4k(java.util.List<String> fallbacks) {
        return new SuperSteadyPlanner.Request(
                "super-steady-session-001",
                "VID_SUPER_STEADY_001.mp4",
                SuperSteadyCapability.OUTPUT_4K,
                SuperSteadyCapability.Codec.HEVC,
                30,
                75_000_000,
                fallbacks);
    }

    static SuperSteadyMotion.SensorGeometry geometry() {
        return new SuperSteadyMotion.SensorGeometry(
                Math.toRadians(74.0),
                Math.toRadians(47.0),
                "intrinsics-device-verification-record-4",
                AXIS_MAP);
    }

    static SuperSteadyGuardrails.RuntimeState runtime() {
        return new SuperSteadyGuardrails.RuntimeState(
                SuperSteadyGuardrails.RuntimeState.THERMAL_MODERATE,
                68,
                false,
                false,
                1);
    }

    static SuperSteadyMotion.RotationSample rotation(
            long timestampNs, double rollRad) {
        return new SuperSteadyMotion.RotationSample(
                timestampNs, CLOCK_DOMAIN, 0.0, 0.0, rollRad, AXIS_MAP);
    }

    static SuperSteadyMotion.OpticalFlow flow(
            long timestampNs, double x, double y, double roll) {
        long sequence = Math.max(1L, Math.round(timestampNs / (double) FRAME_PERIOD_NS));
        return new SuperSteadyMotion.OpticalFlow(
                timestampNs,
                timestampNs - FRAME_PERIOD_NS,
                sequence,
                sequence - 1L,
                CLOCK_DOMAIN,
                x,
                y,
                roll,
                0.95,
                0.90,
                512,
                384,
                "flow-test-fixture");
    }

    static SuperSteadyMotion.OpticalFlow flow(
            long timestampNs,
            long referenceTimestampNs,
            long frameSequence,
            long referenceFrameSequence,
            String timestampDomain,
            double x,
            double y,
            double roll) {
        return new SuperSteadyMotion.OpticalFlow(
                timestampNs,
                referenceTimestampNs,
                frameSequence,
                referenceFrameSequence,
                timestampDomain,
                x,
                y,
                roll,
                0.95,
                0.90,
                512,
                384,
                "flow-test-fixture");
    }

    static SuperSteadyMotion.Frame frame(
            long timestampNs,
            SuperSteadyMotion.OpticalFlow flow,
            double rotationRollRad) {
        return new SuperSteadyMotion.Frame(
                Math.round(timestampNs / (double) FRAME_PERIOD_NS),
                CLOCK_DOMAIN,
                SuperSteadyMotion.TimestampOrigin.FIRST_ROW_START,
                timestampNs,
                18_000_000L,
                rotation(timestampNs, rotationRollRad),
                flow,
                "frame@" + timestampNs);
    }

    static SuperSteadyMotion.Frame frameWithoutRotation(
            long timestampNs, SuperSteadyMotion.OpticalFlow flow) {
        return new SuperSteadyMotion.Frame(
                Math.round(timestampNs / (double) FRAME_PERIOD_NS),
                CLOCK_DOMAIN,
                SuperSteadyMotion.TimestampOrigin.FIRST_ROW_START,
                timestampNs, 18_000_000L, null, flow, "frame@" + timestampNs);
    }

    static SuperSteadyMotion.GyroSample gyro(
            long timestampNs, double x, double y, double z) {
        return new SuperSteadyMotion.GyroSample(
                timestampNs, CLOCK_DOMAIN, AXIS_MAP, x, y, z);
    }

    static long framePeriodNs(SuperSteadyOutputPlan plan) {
        return Math.round(1_000_000_000.0 / plan.captureFramesPerSecond());
    }
}
