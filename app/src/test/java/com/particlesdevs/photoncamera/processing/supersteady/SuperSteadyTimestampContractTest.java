package com.particlesdevs.photoncamera.processing.supersteady;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class SuperSteadyTimestampContractTest {
    @Test
    public void exactAnchorAndConsecutiveFlowPairAreAccepted() {
        SuperSteadyTimestampContract contract = contract();
        long period = SuperSteadyTestFixtures.FRAME_PERIOD_NS;
        SuperSteadyMotion.Frame anchor =
                SuperSteadyTestFixtures.frame(0L, null, 0.0);
        SuperSteadyMotion.Frame current =
                SuperSteadyTestFixtures.frame(
                        period,
                        SuperSteadyTestFixtures.flow(
                                period, 0.1, -0.1, 0.0),
                        0.0);

        contract.requireGyroSample(
                SuperSteadyTestFixtures.gyro(0L, 0.0, 0.0, 0.0));
        contract.requireAnchor(anchor);
        contract.requireNext(
                anchor.sequenceNumber, anchor.timestampNs, current);
        assertEquals(
                SuperSteadyTestFixtures.CLOCK_DOMAIN,
                contract.timestampDomain());
    }

    @Test
    public void gyroAndRotationClockOwnershipMustMatchThePhysicalProducer() {
        SuperSteadyTimestampContract contract = contract();
        SuperSteadyMotion.GyroSample wrongDomain =
                new SuperSteadyMotion.GyroSample(
                        0L,
                        "SYSTEM_UPTIME_NS",
                        SuperSteadyTestFixtures.AXIS_MAP,
                        0.0,
                        0.0,
                        0.0);
        SuperSteadyException domainFailure = assertThrows(
                SuperSteadyException.class,
                () -> contract.requireGyroSample(wrongDomain));
        assertEquals(
                SuperSteadyException.Code.INVALID_MOTION_EVIDENCE,
                domainFailure.code());

        SuperSteadyMotion.GyroSample wrongAxis =
                new SuperSteadyMotion.GyroSample(
                        0L,
                        SuperSteadyTestFixtures.CLOCK_DOMAIN,
                        "display-coordinate-axis",
                        0.0,
                        0.0,
                        0.0);
        assertThrows(
                SuperSteadyException.class,
                () -> contract.requireGyroSample(wrongAxis));

        SuperSteadyMotion.RotationSample skewed =
                new SuperSteadyMotion.RotationSample(
                        SuperSteadyTestFixtures.FRAME_PERIOD_NS + 70_000_000L,
                        SuperSteadyTestFixtures.CLOCK_DOMAIN,
                        0.0,
                        0.0,
                        0.0,
                        SuperSteadyTestFixtures.AXIS_MAP);
        SuperSteadyMotion.Frame skewedFrame = frame(
                1L,
                SuperSteadyTestFixtures.FRAME_PERIOD_NS,
                skewed,
                SuperSteadyTestFixtures.flow(
                        SuperSteadyTestFixtures.FRAME_PERIOD_NS,
                        0.0,
                        0.0,
                        0.0));
        SuperSteadyException skewFailure = assertThrows(
                SuperSteadyException.class,
                () -> contract.requireNext(0L, 0L, skewedFrame));
        assertEquals(
                SuperSteadyException.Code.INVALID_TIMING, skewFailure.code());
    }

    @Test
    public void frameSequenceCannotSkipOrReuseAFrame() {
        SuperSteadyTimestampContract contract = contract();
        long period = SuperSteadyTestFixtures.FRAME_PERIOD_NS;
        SuperSteadyMotion.OpticalFlow flow =
                SuperSteadyTestFixtures.flow(
                        period * 2L,
                        period,
                        2L,
                        1L,
                        SuperSteadyTestFixtures.CLOCK_DOMAIN,
                        0.0,
                        0.0,
                        0.0);
        SuperSteadyMotion.Frame skipped = frame(
                2L,
                period * 2L,
                SuperSteadyTestFixtures.rotation(period * 2L, 0.0),
                flow);

        SuperSteadyException failure = assertThrows(
                SuperSteadyException.class,
                () -> contract.requireNext(0L, 0L, skipped));
        assertEquals(SuperSteadyException.Code.INVALID_TIMING, failure.code());
    }

    @Test
    public void opticalFlowMustNameExactCurrentAndReferenceFrames() {
        SuperSteadyTimestampContract contract = contract();
        long period = SuperSteadyTestFixtures.FRAME_PERIOD_NS;
        SuperSteadyMotion.OpticalFlow wrongReference =
                SuperSteadyTestFixtures.flow(
                        period,
                        1L,
                        1L,
                        0L,
                        SuperSteadyTestFixtures.CLOCK_DOMAIN,
                        0.0,
                        0.0,
                        0.0);
        SuperSteadyException timestampFailure = assertThrows(
                SuperSteadyException.class,
                () -> contract.requireNext(
                        0L,
                        0L,
                        frame(
                                1L,
                                period,
                                SuperSteadyTestFixtures.rotation(period, 0.0),
                                wrongReference)));
        assertEquals(
                SuperSteadyException.Code.INVALID_TIMING,
                timestampFailure.code());

        SuperSteadyMotion.OpticalFlow wrongSequence =
                SuperSteadyTestFixtures.flow(
                        period,
                        0L,
                        2L,
                        1L,
                        SuperSteadyTestFixtures.CLOCK_DOMAIN,
                        0.0,
                        0.0,
                        0.0);
        SuperSteadyException sequenceFailure = assertThrows(
                SuperSteadyException.class,
                () -> contract.requireNext(
                        0L,
                        0L,
                        frame(
                                1L,
                                period,
                                SuperSteadyTestFixtures.rotation(period, 0.0),
                                wrongSequence)));
        assertEquals(
                SuperSteadyException.Code.INVALID_MOTION_EVIDENCE,
                sequenceFailure.code());
    }

    @Test
    public void opticalFlowCannotUseAnotherClockOrAnUnownedAnchor() {
        SuperSteadyTimestampContract contract = contract();
        SuperSteadyMotion.OpticalFlow otherClock =
                SuperSteadyTestFixtures.flow(
                        SuperSteadyTestFixtures.FRAME_PERIOD_NS,
                        0L,
                        1L,
                        0L,
                        "ELAPSED_REALTIME_NANOS",
                        0.0,
                        0.0,
                        0.0);
        assertThrows(
                SuperSteadyException.class,
                () -> contract.requireNext(
                        0L,
                        0L,
                        frame(
                                1L,
                                SuperSteadyTestFixtures.FRAME_PERIOD_NS,
                                SuperSteadyTestFixtures.rotation(
                                        SuperSteadyTestFixtures.FRAME_PERIOD_NS, 0.0),
                                otherClock)));

        SuperSteadyMotion.OpticalFlow anchorFlow =
                SuperSteadyTestFixtures.flow(
                        SuperSteadyTestFixtures.FRAME_PERIOD_NS,
                        0L,
                        1L,
                        0L,
                        SuperSteadyTestFixtures.CLOCK_DOMAIN,
                        0.0,
                        0.0,
                        0.0);
        assertThrows(
                SuperSteadyException.class,
                () -> contract.requireAnchor(
                        SuperSteadyTestFixtures.frame(0L, anchorFlow, 0.0)));
    }

    private static SuperSteadyTimestampContract contract() {
        return new SuperSteadyTimestampContract(
                SuperSteadyTestFixtures.plan8k30(
                        SuperSteadyTestFixtures.guardrails()),
                SuperSteadyTestFixtures.geometry());
    }

    private static SuperSteadyMotion.Frame frame(
            long sequence,
            long timestampNs,
            SuperSteadyMotion.RotationSample rotation,
            SuperSteadyMotion.OpticalFlow flow) {
        return new SuperSteadyMotion.Frame(
                sequence,
                SuperSteadyTestFixtures.CLOCK_DOMAIN,
                SuperSteadyMotion.TimestampOrigin.FIRST_ROW_START,
                timestampNs,
                18_000_000L,
                rotation,
                flow,
                "frame@" + timestampNs);
    }
}
