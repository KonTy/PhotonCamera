package com.particlesdevs.photoncamera.processing.supersteady;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class SuperSteadyPlannerTest {
    @Test
    public void plausibleCallerProofCannotBecomeGenuine8kTo4k() {
        SuperSteadyPlanner planner =
                new SuperSteadyPlanner(SuperSteadyTestFixtures.guardrails());
        SuperSteadyCapability claimed =
                SuperSteadyTestFixtures.claimed8kTo4k();
        assertEquals(
                SuperSteadyCapability.ProducerPath.UNVERIFIED,
                claimed.producerProof().producerPath());
        assertFalse(claimed.isGenuine8kTo4k());
        assertTrue(planner.verifiedCombinations(
                Collections.singletonList(claimed)).isEmpty());
        assertThrows(
                SuperSteadyException.class,
                () -> new SuperSteadyOutputPlan(
                        "synthetic-session",
                        "synthetic.mp4",
                        claimed,
                        SuperSteadyOutputPlan.Classification
                                .GENUINE_8K_OVERSCAN_4K,
                        75_000_000,
                        75_000_000));
        assertThrows(
                SuperSteadyException.class,
                () -> planner.plan(
                        SuperSteadyTestFixtures.request4k(
                                Collections.emptyList()),
                        Collections.singletonList(claimed)));

        SuperSteadyCapability.Size source =
                SuperSteadyCapability.SOURCE_8K;
        SuperSteadyCapability derived = new SuperSteadyCapability(
                "advertised-8k-derived",
                SuperSteadyCapability.ProducerProof.derived(
                        "device-under-test", "0", source),
                source,
                SuperSteadyCapability.OUTPUT_4K,
                SuperSteadyCapability.Codec.HEVC,
                30,
                40_000_000,
                100_000_000,
                18_000_000L);
        assertFalse(derived.isGenuine8kTo4k());
        SuperSteadyException failure = assertThrows(
                SuperSteadyException.class,
                () -> planner.plan(
                        SuperSteadyTestFixtures.request4k(Collections.emptyList()),
                        Collections.singletonList(derived)));
        assertEquals(
                SuperSteadyException.Code.UNSUPPORTED_CAPABILITY, failure.code());
    }

    @Test
    public void unsupportedCapabilityFailsWithoutInventingCombination() {
        SuperSteadyPlanner planner =
                new SuperSteadyPlanner(SuperSteadyTestFixtures.guardrails());
        SuperSteadyCapability.Size source = SuperSteadyCapability.OUTPUT_4K;
        SuperSteadyCapability equalSize = new SuperSteadyCapability(
                "4k-to-4k-no-overscan",
                SuperSteadyCapability.ProducerProof.physical(
                        "device-under-test",
                        "0",
                        "physical-main-4k",
                        source,
                        "device-verification-record-31",
                        "CAMERA_SENSOR_NS"),
                source,
                SuperSteadyCapability.OUTPUT_4K,
                SuperSteadyCapability.Codec.HEVC,
                30,
                40_000_000,
                100_000_000,
                18_000_000L);

        assertTrue(planner.verifiedCombinations(
                Collections.singletonList(equalSize)).isEmpty());
        assertThrows(
                SuperSteadyException.class,
                () -> planner.plan(
                        SuperSteadyTestFixtures.request4k(Collections.emptyList()),
                        Collections.singletonList(equalSize)));
    }

    @Test
    public void explicitFallbackCannotUpgradeAnUnverifiedProducer() {
        SuperSteadyCapability fallback =
                SuperSteadyTestFixtures.claimed4kTo1080Fallback();
        SuperSteadyPlanner planner =
                new SuperSteadyPlanner(SuperSteadyTestFixtures.guardrails());
        SuperSteadyPlanner.Request request =
                SuperSteadyTestFixtures.request4k(
                        Collections.singletonList(fallback.combinationId()));

        assertTrue(planner.verifiedCombinations(
                Collections.singletonList(fallback)).isEmpty());
        assertThrows(
                SuperSteadyException.class,
                () -> planner.plan(
                        request, Collections.singletonList(fallback)));
    }

    @Test
    public void savedOutputPlanIdentityIsStableAndDetectsTampering() {
        SuperSteadyGuardrails guardrails = SuperSteadyTestFixtures.guardrails();
        SuperSteadyOutputPlan first = SuperSteadyTestFixtures.plan8k30(guardrails);
        SuperSteadyOutputPlan second = SuperSteadyTestFixtures.plan8k30(guardrails);

        assertEquals(first, second);
        assertEquals(first.identity(), second.identity());
        assertEquals(first.saved(), second.saved());
        SuperSteadyOutputPlan.Saved saved = first.saved();
        assertEquals(first.identity(), saved.identity());

        SuperSteadyOutputPlan differentBitrate =
                new SuperSteadyOutputPlan(
                        "super-steady-session-002",
                        "VID_SUPER_STEADY_002.mp4",
                        SuperSteadyTestFixtures.claimed8kTo4k(),
                        SuperSteadyOutputPlan.Classification.UNVERIFIED,
                        90_000_000,
                        90_000_000);
        assertNotEquals(first.identity(), differentBitrate.identity());
        assertThrows(
                SuperSteadyException.class,
                () -> new SuperSteadyOutputPlan.Saved(
                        saved.canonicalForm(), "00000000"));
    }

    @Test
    public void unverifiedBitrateClaimNeverReachesAdmission() {
        SuperSteadyCapability capability =
                SuperSteadyTestFixtures.claimed8kTo4k();
        SuperSteadyPlanner planner =
                new SuperSteadyPlanner(SuperSteadyTestFixtures.guardrails());
        assertThrows(
                SuperSteadyException.class,
                () -> planner.plan(
                        new SuperSteadyPlanner.Request(
                                "low-bitrate",
                                "VID_LOW.mp4",
                                SuperSteadyCapability.OUTPUT_4K,
                                SuperSteadyCapability.Codec.HEVC,
                                30,
                                1_000_000,
                                Arrays.asList("not-selected")),
                        Collections.singletonList(capability)));
        assertThrows(
                SuperSteadyException.class,
                () -> planner.plan(
                        new SuperSteadyPlanner.Request(
                                "high-bitrate",
                                "VID_HIGH.mp4",
                                SuperSteadyCapability.OUTPUT_4K,
                                SuperSteadyCapability.Codec.HEVC,
                                30,
                                500_000_000,
                                Arrays.asList("not-selected")),
                        Collections.singletonList(capability)));
    }
}
