package com.particlesdevs.photoncamera.processing.supersteady;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class SuperSteadyCapabilityTest {
    @Test
    public void callerLabelsCannotTurnPlausibleEightKIntoPhysicalProof() {
        SuperSteadyCapability.Size source = SuperSteadyCapability.SOURCE_8K;
        SuperSteadyCapability.ProducerProof proof =
                SuperSteadyCapability.ProducerProof.physical(
                        "OPPO/realistic-host-fingerprint",
                        "5",
                        "physical-main-8k",
                        source,
                        "locally-derived-sha256-looking-record",
                        "CAMERA_SENSOR_NS");
        SuperSteadyCapability capability = new SuperSteadyCapability(
                "synthetic-plausible-8k",
                proof,
                source,
                SuperSteadyCapability.OUTPUT_4K,
                SuperSteadyCapability.Codec.HEVC,
                30,
                40_000_000,
                100_000_000,
                18_000_000L);

        assertEquals(
                SuperSteadyCapability.ProducerPath.UNVERIFIED,
                proof.producerPath());
        assertFalse(proof.verifiesPhysicalProduction(source));
        assertFalse(capability.isGenuine8kTo4k());
    }

    @Test
    public void ptsOnlyAlignmentRemainsUnverified() {
        List<Long> videoTimes = List.of(1_000L, 34_333L);
        List<SuperSteadyFrameTiming> timings = new ArrayList<>();
        timings.add(timing(0, 100_000_000L));
        timings.add(timing(1, 133_333_000L));
        SuperSteadyMediaAlignment alignment = SuperSteadyMediaAlignment.find(
                videoTimes,
                timings,
                SuperSteadyTestFixtures.FRAME_PERIOD_NS,
                SuperSteadyTestFixtures.FRAME_PERIOD_NS / 1000L / 5L);
        SuperSteadyCapability.ProducerProof ptsOnly =
                SuperSteadyCapability.ProducerProof.physical(
                        "synthetic-device",
                        "0",
                        "synthetic-producer",
                        SuperSteadyCapability.SOURCE_8K,
                        "alignment-" + alignment.frameCount(),
                        SuperSteadyTestFixtures.CLOCK_DOMAIN);

        assertFalse(ptsOnly.verifiesPhysicalProduction(
                SuperSteadyCapability.SOURCE_8K));
    }

    private static SuperSteadyFrameTiming timing(
            long sequence, long timestampNs) {
        return new SuperSteadyFrameTiming(
                sequence,
                100L + sequence,
                timestampNs,
                18_000_000L,
                SuperSteadyTestFixtures.runtime());
    }
}
