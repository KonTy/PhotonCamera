package com.particlesdevs.photoncamera.processing.supersteady;

import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CancellationException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

/**
 * Synthetic integration coverage for the package contracts. This is not device
 * acceptance and never establishes that a physical camera can produce 8K.
 */
public class SuperSteadyPipelineIntegrationTest {
    @Test
    public void syntheticPlausibleProducerCannotPublishAnUnverifiedStream()
            throws Exception {
        SuperSteadyGuardrails guardrails = SuperSteadyTestFixtures.guardrails();
        SuperSteadyOutputPlan plan = syntheticMechanicsPlan(guardrails);
        SyntheticOwnership ownership = new SyntheticOwnership();
        SuperSteadyRealtimeSession session = session(
                plan, guardrails, ownership);
        SuperSteadyCancellationToken cancellation =
                new SuperSteadyCancellationToken();

        session.start(cancellation);
        int frames = 36;
        feedFrames(session, plan, cancellation, frames, ownership, -1);
        SuperSteadyException finishFailure = assertThrows(
                SuperSteadyException.class,
                () -> session.finish(cancellation));

        assertEquals(frames, ownership.encoder.transforms.size());
        assertEquals(frames, ownership.encoder.payloads.size());
        assertEquals(
                SuperSteadyException.Code.OUTPUT_FAILURE,
                finishFailure.code());
        assertEquals(0, ownership.publishCalls);
        assertEquals(0, ownership.encoder.finishCalls);
        assertEquals(1, ownership.encoder.abortCalls);
        assertEquals(1, ownership.reservationAbortCalls);
        assertFalse(ownership.destinationExists);
        assertEquals(1, ownership.encoder.closeCalls);
        assertEquals(1, ownership.reservationCloseCalls);
        assertTrue(eventBefore(
                ownership.events, "encoder.abort", "encoder.close"));

        long period = SuperSteadyTestFixtures.framePeriodNs(plan);
        for (int i = 0; i < frames; i++) {
            SuperSteadyFrameTransform transform =
                    ownership.encoder.transforms.get(i);
            assertEquals(i, transform.sourceSequenceNumber());
            assertEquals(i * period, transform.sourceTimestampNs());
            assertEquals(i * period, transform.outputTimestampNs());
            assertEquals(period, transform.presentationDurationNs());
            assertEquals("frame@" + i, ownership.encoder.payloads.get(i));
            assertEquals(
                    SuperSteadyTestFixtures.CLOCK_DOMAIN,
                    transform.sourceTimestampDomain());
            assertEquals(
                    SuperSteadyMotion.TimestampOrigin.FIRST_ROW_START,
                    transform.sourceTimestampOrigin());
            assertEquals(18_000_000L, transform.sourceReadoutDurationNs());
            assertTrue(transform.isAdmissible());
            assertTrue(transform.minimumCornerMarginPixels() >= 0.0);
            assertTrue(transform.crop().left >= 0);
            assertTrue(transform.crop().top >= 0);
            assertTrue(transform.crop().right()
                    <= SuperSteadyCapability.SOURCE_8K.width);
            assertTrue(transform.crop().bottom()
                    <= SuperSteadyCapability.SOURCE_8K.height);
            assertTrue(transform.crop().width
                    >= SuperSteadyCapability.OUTPUT_4K.width);
            assertTrue(transform.crop().height
                    >= SuperSteadyCapability.OUTPUT_4K.height);
            assertTrue(transform.crop().widthCropFraction
                    <= guardrails.maximumCropFraction());
            assertTrue(transform.crop().heightCropFraction
                    <= guardrails.maximumCropFraction());
            assertTrue(Math.abs(transform.horizonCorrectionRad())
                    <= guardrails.maximumHorizonCorrectionRad());
            assertTrue(Math.abs(transform.rollCorrectionRad())
                    <= guardrails.maximumCorrectionAngleRad());
            if (i == 0) {
                assertEquals(
                        SuperSteadyFrameTransform.EvidenceKind.SESSION_ANCHOR,
                        transform.evidence().kind);
            } else {
                assertEquals(
                        SuperSteadyFrameTransform.EvidenceKind
                                .GYRO_ROTATION_OPTICAL_FLOW,
                        transform.evidence().kind);
                assertTrue(transform.outputTimestampNs()
                        > ownership.encoder.transforms
                        .get(i - 1).outputTimestampNs());
            }
        }
        SuperSteadyException repeatedFinish = assertThrows(
                SuperSteadyException.class,
                () -> session.finish(cancellation));
        assertEquals(
                SuperSteadyException.Code.OUTPUT_FAILURE,
                repeatedFinish.code());
        assertEquals(0, ownership.publishCalls);
        session.close();
        assertEquals(0, ownership.publishCalls);
        assertEquals(1, ownership.encoder.closeCalls);
        assertEquals(1, ownership.reservationCloseCalls);
    }

    @Test
    public void cancellationAbortsOwnedStreamAndCannotPublishLater()
            throws Exception {
        SuperSteadyGuardrails guardrails = SuperSteadyTestFixtures.guardrails();
        SuperSteadyOutputPlan plan = syntheticMechanicsPlan(guardrails);
        SyntheticOwnership ownership = new SyntheticOwnership();
        SuperSteadyRealtimeSession session = session(
                plan, guardrails, ownership);
        SuperSteadyCancellationToken cancellation =
                new SuperSteadyCancellationToken();

        session.start(cancellation);
        assertThrows(
                CancellationException.class,
                () -> feedFrames(session, plan, cancellation, 12, ownership, 5));

        assertEquals(6, ownership.encoder.transforms.size());
        assertEquals(5L, session.exportedFrames());
        assertEquals(1, ownership.encoder.abortCalls);
        assertEquals(1, ownership.encoder.closeCalls);
        assertEquals(1, ownership.reservationAbortCalls);
        assertEquals(1, ownership.reservationCloseCalls);
        assertEquals(0, ownership.encoder.finishCalls);
        assertEquals(0, ownership.publishCalls);
        assertFalse(ownership.destinationExists);
        assertTrue(eventBefore(ownership.events, "encoder.abort",
                "encoder.close"));
        assertTrue(eventBefore(ownership.events, "reservation.abort",
                "reservation.close"));
        assertThrows(
                SuperSteadyException.class,
                () -> session.finish(cancellation));
        assertEquals(0, ownership.publishCalls);
        session.close();
        assertEquals(1, ownership.encoder.abortCalls);
        assertEquals(1, ownership.reservationAbortCalls);
    }

    @Test
    public void plausiblePhysical8kClaimNeverReachesReservationOrEncoder()
            throws Exception {
        SuperSteadyGuardrails guardrails = SuperSteadyTestFixtures.guardrails();
        SuperSteadyCapability.Size eightK = SuperSteadyCapability.SOURCE_8K;
        SuperSteadyCapability plausible = new SuperSteadyCapability(
                "plausible-caller-advertised-8k",
                SuperSteadyCapability.ProducerProof.physical(
                        "real-looking-device",
                        "5",
                        "physical-main-8k",
                        eightK,
                        "locally-computed-proof-id",
                        "CAMERA_SENSOR_NS"),
                eightK,
                SuperSteadyCapability.OUTPUT_4K,
                SuperSteadyCapability.Codec.HEVC,
                30,
                40_000_000,
                100_000_000,
                18_000_000L);
        SyntheticOwnership ownership = new SyntheticOwnership();

        SuperSteadyException failure = assertThrows(
                SuperSteadyException.class,
                () -> new SuperSteadyPlanner(guardrails).plan(
                        SuperSteadyTestFixtures.request4k(
                                Collections.emptyList()),
                        Collections.singletonList(plausible)));

        assertEquals(
                SuperSteadyException.Code.UNSUPPORTED_CAPABILITY,
                failure.code());
        assertEquals(
                SuperSteadyCapability.ProducerPath.UNVERIFIED,
                plausible.producerProof().producerPath());
        assertFalse(plausible.isGenuine8kTo4k());
        assertEquals(0, ownership.reserveCalls);
        assertEquals(0, ownership.openCalls);
        assertEquals(0, ownership.publishCalls);
    }

    private static SuperSteadyOutputPlan syntheticMechanicsPlan(
            SuperSteadyGuardrails guardrails) {
        SuperSteadyOutputPlan plan =
                SuperSteadyTestFixtures.plan8k30(guardrails);
        assertEquals(
                SuperSteadyCapability.ProducerPath.UNVERIFIED,
                plan.capability().producerProof().producerPath());
        assertEquals(
                SuperSteadyOutputPlan.Classification.UNVERIFIED,
                plan.classification());
        assertFalse(plan.capability().isGenuine8kTo4k());
        return plan;
    }

    private static SuperSteadyRealtimeSession session(
            SuperSteadyOutputPlan plan,
            SuperSteadyGuardrails guardrails,
            SyntheticOwnership ownership) {
        return new SuperSteadyRealtimeSession(
                plan,
                guardrails,
                SuperSteadyTestFixtures.geometry(),
                SuperSteadyEncoderAdapter.ownedOutputStore(
                        ownership, ownership));
    }

    private static void feedFrames(
            SuperSteadyRealtimeSession session,
            SuperSteadyOutputPlan plan,
            SuperSteadyCancellationToken cancellation,
            int frameCount,
            SyntheticOwnership ownership,
            int cancelAtWrite)
            throws IOException {
        long period = SuperSteadyTestFixtures.framePeriodNs(plan);
        ownership.cancelAtWrite = cancelAtWrite;
        for (int sequence = 0; sequence < frameCount; sequence++) {
            long timestampNs = sequence * period;
            double phase = sequence * 0.61;
            double yawRate = 0.018 + 0.009 * Math.sin(phase);
            double pitchRate = 0.006 * Math.cos(phase);
            double rollRate = 0.004 * Math.sin(phase * 0.7);
            double horizon = 0.0025 * Math.sin(phase * 0.35);
            session.addGyroSample(
                    SuperSteadyTestFixtures.gyro(
                            timestampNs, pitchRate, yawRate, rollRate),
                    cancellation);

            SuperSteadyMotion.OpticalFlow flow = null;
            if (sequence != 0) {
                flow = SuperSteadyTestFixtures.flow(
                        timestampNs,
                        0.18 * Math.sin(phase),
                        -0.11 * Math.cos(phase),
                        0.00008 * Math.sin(phase));
            }
            session.processFrame(
                    syntheticFrame(sequence, timestampNs, horizon, flow),
                    SuperSteadyTestFixtures.runtime(),
                    cancellation);
        }
    }

    private static SuperSteadyMotion.Frame syntheticFrame(
            int sequence,
            long timestampNs,
            double horizon,
            SuperSteadyMotion.OpticalFlow flow) {
        return new SuperSteadyMotion.Frame(
                sequence,
                SuperSteadyTestFixtures.CLOCK_DOMAIN,
                SuperSteadyMotion.TimestampOrigin.FIRST_ROW_START,
                timestampNs,
                18_000_000L,
                SuperSteadyTestFixtures.rotation(timestampNs, horizon),
                flow,
                "frame@" + sequence);
    }

    private static boolean eventBefore(
            List<String> events, String first, String second) {
        int firstIndex = events.indexOf(first);
        int secondIndex = events.indexOf(second);
        return firstIndex >= 0 && firstIndex < secondIndex;
    }

    private static final class SyntheticOwnership
            implements SuperSteadyEncoderAdapter.ReservationStore<String>,
            SuperSteadyEncoderAdapter.Factory<String> {
        final List<String> events = new ArrayList<>();
        final RecordingEncoder encoder = new RecordingEncoder(events, this);
        String reservedDestination;
        boolean destinationExists;
        int reserveCalls;
        int openCalls;
        int publishCalls;
        int reservationAbortCalls;
        int reservationCloseCalls;
        int cancelAtWrite = -1;

        @Override
        public SuperSteadyEncoderAdapter.Reservation<String> reserveNew(
                SuperSteadyOutputPlan plan) {
            if (destinationExists || reservedDestination != null) {
                throw new SuperSteadyException(
                        SuperSteadyException.Code.OUTPUT_EXISTS,
                        "synthetic destination is already reserved");
            }
            reserveCalls++;
            reservedDestination = plan.destinationKey();
            events.add("reserve");
            return new SuperSteadyEncoderAdapter.Reservation<>() {
                @Override
                public String destinationKey() {
                    return reservedDestination;
                }

                @Override
                public String encoderTarget() {
                    return "exclusive:" + reservedDestination;
                }

                @Override
                public void commit(
                        SuperSteadyExport.Provenance provenance,
                        SuperSteadyCancellationToken cancellationToken) {
                    cancellationToken.throwIfCancelled();
                    if (destinationExists) {
                        throw new SuperSteadyException(
                                SuperSteadyException.Code.OUTPUT_EXISTS,
                                "synthetic publish is single-flight");
                    }
                    publishCalls++;
                    destinationExists = true;
                    events.add("publish");
                }

                @Override
                public void abort() {
                    reservationAbortCalls++;
                    destinationExists = false;
                    reservedDestination = null;
                    events.add("reservation.abort");
                }

                @Override
                public void close() {
                    reservationCloseCalls++;
                    events.add("reservation.close");
                }
            };
        }

        @Override
        public SuperSteadyEncoderAdapter.Encoder open(
                SuperSteadyOutputPlan plan, String encoderTarget) {
            openCalls++;
            events.add("open");
            if (!("exclusive:" + plan.destinationKey()).equals(encoderTarget)) {
                throw new SuperSteadyException(
                        SuperSteadyException.Code.OUTPUT_FAILURE,
                        "encoder target does not match the reserved plan");
            }
            return encoder;
        }
    }

    private static final class RecordingEncoder
            implements SuperSteadyEncoderAdapter.Encoder {
        final List<String> events;
        final SyntheticOwnership owner;
        final List<Object> payloads = new ArrayList<>();
        final List<SuperSteadyFrameTransform> transforms = new ArrayList<>();
        int finishCalls;
        int abortCalls;
        int closeCalls;

        RecordingEncoder(
                List<String> events, SyntheticOwnership owner) {
            this.events = events;
            this.owner = owner;
        }

        @Override
        public void writeFrame(
                Object sourcePayload,
                SuperSteadyFrameTransform transform,
                SuperSteadyCancellationToken cancellationToken) {
            cancellationToken.throwIfCancelled();
            payloads.add(sourcePayload);
            transforms.add(transform);
            events.add("write:" + transform.sourceSequenceNumber());
            if (owner.cancelAtWrite
                    == transform.sourceSequenceNumber()) {
                cancellationToken.cancel();
            }
        }

        @Override
        public void finish(
                SuperSteadyExport.Provenance provenance,
                SuperSteadyCancellationToken cancellationToken) {
            cancellationToken.throwIfCancelled();
            finishCalls++;
            events.add("finish");
        }

        @Override
        public void abort() {
            abortCalls++;
            events.add("encoder.abort");
        }

        @Override
        public void close() {
            closeCalls++;
            events.add("encoder.close");
        }
    }
}
