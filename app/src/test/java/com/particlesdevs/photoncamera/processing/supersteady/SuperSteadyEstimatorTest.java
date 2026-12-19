package com.particlesdevs.photoncamera.processing.supersteady;

import org.junit.Test;

import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class SuperSteadyEstimatorTest {
    @Test
    public void externalCancellationIsObservedAtEveryTokenBoundary() {
        AtomicBoolean external = new AtomicBoolean();
        SuperSteadyCancellationToken cancellation =
                new SuperSteadyCancellationToken(external::get);

        assertFalse(cancellation.isCancelled());
        external.set(true);
        assertThrows(CancellationException.class, cancellation::throwIfCancelled);
    }

    @Test
    public void frameTimingPreservesNormalPlaybackSpeed() {
        SuperSteadyEstimator estimator = estimator();
        SuperSteadyCancellationToken cancellation =
                new SuperSteadyCancellationToken();
        long period = period();

        estimator.addGyroSample(SuperSteadyTestFixtures.gyro(
                0L, 0.0, 0.0, 0.0), cancellation);
        SuperSteadyFrameTransform anchor = estimator.estimate(
                SuperSteadyTestFixtures.frame(0L, null, 0.0),
                SuperSteadyTestFixtures.runtime(),
                cancellation);
        estimator.addGyroSample(SuperSteadyTestFixtures.gyro(
                period, 0.0, 0.01, 0.0), cancellation);
        SuperSteadyFrameTransform frame = estimator.estimate(
                SuperSteadyTestFixtures.frame(
                        period,
                        SuperSteadyTestFixtures.flow(period, 0.1, 0.0, 0.0),
                        0.0),
                SuperSteadyTestFixtures.runtime(),
                cancellation);

        assertEquals(0L, anchor.outputTimestampNs());
        assertEquals(period, frame.outputTimestampNs());
        assertEquals(period, frame.presentationDurationNs());
        assertEquals(SuperSteadyFrameTransform.EvidenceKind.GYRO_ROTATION_OPTICAL_FLOW,
                frame.evidence().kind);
    }

    @Test
    public void deliberatePanSettlesToPersistentMotionWithoutFeedbackRunaway() {
        SuperSteadyEstimator estimator = estimator();
        SuperSteadyCancellationToken cancellation =
                new SuperSteadyCancellationToken();
        long period = period();
        double deliberateYawRate = Math.toRadians(2.3);
        double flowPerFrame = -deliberateYawRate * (period / 1_000_000_000.0)
                * 512.0 / SuperSteadyTestFixtures.geometry().horizontalFieldOfViewRad;

        estimator.addGyroSample(SuperSteadyTestFixtures.gyro(
                0L, 0.0, deliberateYawRate, 0.0), cancellation);
        estimator.estimate(
                SuperSteadyTestFixtures.frame(0L, null, 0.0),
                SuperSteadyTestFixtures.runtime(),
                cancellation);
        double correctionAtOneHundred = 0.0;
        double correctionAtLast = 0.0;
        for (int frameIndex = 1; frameIndex <= 120; frameIndex++) {
            long timestamp = frameIndex * period;
            estimator.addGyroSample(SuperSteadyTestFixtures.gyro(
                    timestamp, 0.0, deliberateYawRate, 0.0), cancellation);
            SuperSteadyFrameTransform transform = estimator.estimate(
                    SuperSteadyTestFixtures.frame(
                            timestamp,
                            SuperSteadyTestFixtures.flow(
                                    timestamp, flowPerFrame, 0.0, 0.0),
                            0.0),
                    SuperSteadyTestFixtures.runtime(),
                    cancellation);
            if (frameIndex == 100) correctionAtOneHundred =
                    transform.centerTranslationX();
            if (frameIndex == 120) correctionAtLast =
                    transform.centerTranslationX();
        }

        assertTrue(Math.abs(correctionAtLast) > 50.0);
        assertTrue(Math.abs(correctionAtLast) < 500.0);
        assertTrue(Math.abs(correctionAtLast - correctionAtOneHundred) < 10.0);
        assertTrue(estimator.retainedGyroSamples()
                <= SuperSteadyTestFixtures.guardrails().maximumRetainedGyroSamples());
    }

    @Test
    public void missingOpticalFlowAfterAnchorIsRejected() {
        SuperSteadyEstimator estimator = estimator();
        SuperSteadyCancellationToken cancellation =
                new SuperSteadyCancellationToken();
        long period = period();
        estimator.addGyroSample(
                SuperSteadyTestFixtures.gyro(0L, 0.0, 0.0, 0.0),
                cancellation);
        estimator.estimate(
                SuperSteadyTestFixtures.frame(0L, null, 0.0),
                SuperSteadyTestFixtures.runtime(),
                cancellation);
        estimator.addGyroSample(
                SuperSteadyTestFixtures.gyro(period, 0.0, 0.0, 0.0),
                cancellation);

        SuperSteadyException failure = assertThrows(
                SuperSteadyException.class,
                () -> estimator.estimate(
                        SuperSteadyTestFixtures.frame(period, null, 0.0),
                        SuperSteadyTestFixtures.runtime(),
                        cancellation));
        assertEquals(
                SuperSteadyException.Code.INVALID_MOTION_EVIDENCE,
                failure.code());
    }

    @Test
    public void invalidCadenceAndRotationEvidenceAreRejected() {
        SuperSteadyEstimator estimator = estimator();
        SuperSteadyCancellationToken cancellation =
                new SuperSteadyCancellationToken();
        long period = period();
        estimator.addGyroSample(
                SuperSteadyTestFixtures.gyro(0L, 0.0, 0.0, 0.0),
                cancellation);
        estimator.estimate(
                SuperSteadyTestFixtures.frame(0L, null, 0.0),
                SuperSteadyTestFixtures.runtime(),
                cancellation);
        long lateTimestamp = period * 2L;
        estimator.addGyroSample(
                SuperSteadyTestFixtures.gyro(
                        lateTimestamp, 0.0, 0.0, 0.0),
                cancellation);

        assertThrows(
                SuperSteadyException.class,
                () -> estimator.estimate(
                        SuperSteadyTestFixtures.frame(
                                lateTimestamp,
                                SuperSteadyTestFixtures.flow(
                                        lateTimestamp, 0.0, 0.0, 0.0),
                                0.0),
                        SuperSteadyTestFixtures.runtime(),
                        cancellation));

        SuperSteadyEstimator rotationEstimator = estimator();
        rotationEstimator.addGyroSample(
                SuperSteadyTestFixtures.gyro(0L, 0.0, 0.0, 0.0),
                cancellation);
        assertThrows(
                SuperSteadyException.class,
                () -> rotationEstimator.estimate(
                        SuperSteadyTestFixtures.frameWithoutRotation(0L, null),
                        SuperSteadyTestFixtures.runtime(),
                        cancellation));
    }

    @Test
    public void cancellationAndBoundedMotionStorageAreFailClosed() {
        SuperSteadyEstimator bounded = new SuperSteadyEstimator(
                SuperSteadyTestFixtures.plan8k30(
                        SuperSteadyTestFixtures.boundedGuardrails()),
                SuperSteadyTestFixtures.boundedGuardrails(),
                SuperSteadyTestFixtures.geometry());
        SuperSteadyCancellationToken cancellation =
                new SuperSteadyCancellationToken();
        for (int i = 0; i < 32; i++) {
            bounded.addGyroSample(
                    SuperSteadyTestFixtures.gyro(i, 0.0, 0.0, 0.0),
                    cancellation);
        }
        assertThrows(
                SuperSteadyException.class,
                () -> bounded.addGyroSample(
                        SuperSteadyTestFixtures.gyro(32, 0.0, 0.0, 0.0),
                        cancellation));

        SuperSteadyCancellationToken cancelled =
                new SuperSteadyCancellationToken();
        cancelled.cancel();
        assertThrows(
                CancellationException.class,
                () -> estimator().addGyroSample(
                        SuperSteadyTestFixtures.gyro(0L, 0.0, 0.0, 0.0),
                        cancelled));
    }

    @Test
    public void thermalGuardrailStopsBeforeProducingAFrame() {
        SuperSteadyEstimator estimator = estimator();
        SuperSteadyGuardrails.RuntimeState severe =
                new SuperSteadyGuardrails.RuntimeState(
                        SuperSteadyGuardrails.RuntimeState.THERMAL_SEVERE,
                        90,
                        true,
                        false,
                        1);
        SuperSteadyCancellationToken cancellation =
                new SuperSteadyCancellationToken();
        SuperSteadyException failure = assertThrows(
                SuperSteadyException.class,
                () -> estimator.estimate(
                        SuperSteadyTestFixtures.frame(0L, null, 0.0),
                        severe,
                        cancellation));
        assertEquals(SuperSteadyException.Code.GUARDRAIL, failure.code());
    }

    @Test
    public void batteryAndReadoutGuardrailsStopRatherThanDegrade() {
        SuperSteadyEstimator estimator = estimator();
        SuperSteadyCancellationToken cancellation =
                new SuperSteadyCancellationToken();
        SuperSteadyGuardrails.RuntimeState lowBattery =
                new SuperSteadyGuardrails.RuntimeState(
                        SuperSteadyGuardrails.RuntimeState.THERMAL_NONE,
                        5,
                        false,
                        false,
                        1);
        assertThrows(
                SuperSteadyException.class,
                () -> estimator.estimate(
                        SuperSteadyTestFixtures.frame(0L, null, 0.0),
                        lowBattery,
                        cancellation));

        SuperSteadyMotion.Frame missingReadout = new SuperSteadyMotion.Frame(
                0L,
                SuperSteadyTestFixtures.CLOCK_DOMAIN,
                SuperSteadyMotion.TimestampOrigin.FIRST_ROW_START,
                0L,
                0L,
                SuperSteadyTestFixtures.rotation(0L, 0.0),
                null,
                "missing-readout");
        assertThrows(
                SuperSteadyException.class,
                () -> estimator.estimate(
                        missingReadout,
                        SuperSteadyTestFixtures.runtime(),
                        cancellation));
    }

    private static SuperSteadyEstimator estimator() {
        SuperSteadyGuardrails guardrails = SuperSteadyTestFixtures.guardrails();
        return new SuperSteadyEstimator(
                SuperSteadyTestFixtures.plan8k30(guardrails),
                guardrails,
                SuperSteadyTestFixtures.geometry());
    }

    private static long period() {
        SuperSteadyGuardrails guardrails = SuperSteadyTestFixtures.guardrails();
        return SuperSteadyTestFixtures.framePeriodNs(
                SuperSteadyTestFixtures.plan8k30(guardrails));
    }
}
