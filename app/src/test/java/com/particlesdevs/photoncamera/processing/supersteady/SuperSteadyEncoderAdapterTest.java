package com.particlesdevs.photoncamera.processing.supersteady;

import org.junit.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class SuperSteadyEncoderAdapterTest {
    @Test
    public void ownedWriterRejectsAnUnverifiedStreamBeforeCommit()
            throws Exception {
        MockReservationStore reservations = new MockReservationStore(false);
        MockEncoderFactory encoders =
                new MockEncoderFactory(reservations.events);
        SuperSteadyOutputPlan plan =
                SuperSteadyTestFixtures.plan8k30(
                        SuperSteadyTestFixtures.guardrails());
        SuperSteadyRealtimeSession session = new SuperSteadyRealtimeSession(
                plan,
                SuperSteadyTestFixtures.guardrails(),
                SuperSteadyTestFixtures.geometry(),
                SuperSteadyEncoderAdapter.ownedOutputStore(
                        reservations, encoders));
        SuperSteadyCancellationToken cancellation =
                new SuperSteadyCancellationToken();

        session.start(cancellation);
        processTwoFrames(session, plan, cancellation);
        SuperSteadyException failure = assertThrows(
                SuperSteadyException.class,
                () -> session.finish(cancellation));
        session.close();

        assertEquals(SuperSteadyException.Code.OUTPUT_FAILURE, failure.code());
        assertEquals(1, reservations.reserveCalls);
        assertEquals(0, reservations.reservation.commitCalls);
        assertEquals(1, reservations.reservation.closeCalls);
        assertEquals(1, reservations.reservation.abortCalls);
        assertEquals(1, encoders.openCalls);
        assertEquals(plan, encoders.openedPlan);
        assertEquals(reservations.reservation.encoderTarget, encoders.openedTarget);
        assertEquals(2, encoders.encoder.writeCalls);
        assertEquals(0, encoders.encoder.finishCalls);
        assertEquals(1, encoders.encoder.abortCalls);
        assertEquals(1, encoders.encoder.closeCalls);
        assertFalse(reservations.destinationExists);
        assertTrue(eventBefore(
                reservations.events, "encoder.abort", "encoder.close"));
        assertTrue(eventBefore(
                reservations.events, "reservation.abort", "reservation.close"));
        assertTrue(eventBefore(
                reservations.events, "encoder.close", "reservation.close"));
    }

    @Test
    public void encoderOpenFailureAbortsAndClosesReservedOutput()
            throws Exception {
        MockReservationStore reservations = new MockReservationStore(false);
        MockEncoderFactory encoders =
                new MockEncoderFactory(reservations.events);
        encoders.failOpen = true;
        SuperSteadyOutputPlan plan =
                SuperSteadyTestFixtures.plan8k30(
                        SuperSteadyTestFixtures.guardrails());
        SuperSteadyRealtimeSession session = new SuperSteadyRealtimeSession(
                plan,
                SuperSteadyTestFixtures.guardrails(),
                SuperSteadyTestFixtures.geometry(),
                SuperSteadyEncoderAdapter.ownedOutputStore(
                        reservations, encoders));

        assertThrows(
                IOException.class,
                () -> session.start(new SuperSteadyCancellationToken()));
        assertEquals(1, reservations.reservation.abortCalls);
        assertEquals(1, reservations.reservation.closeCalls);
        assertEquals(0, reservations.reservation.commitCalls);
        assertEquals(1, encoders.openCalls);
        assertFalse(reservations.destinationExists);
    }

    @Test
    public void frameWriteFailureAbortsEncoderAndReservationOnce()
            throws Exception {
        MockReservationStore reservations = new MockReservationStore(false);
        MockEncoderFactory encoders =
                new MockEncoderFactory(reservations.events);
        encoders.failWrite = true;
        SuperSteadyOutputPlan plan =
                SuperSteadyTestFixtures.plan8k30(
                        SuperSteadyTestFixtures.guardrails());
        SuperSteadyRealtimeSession session = new SuperSteadyRealtimeSession(
                plan,
                SuperSteadyTestFixtures.guardrails(),
                SuperSteadyTestFixtures.geometry(),
                SuperSteadyEncoderAdapter.ownedOutputStore(
                        reservations, encoders));
        SuperSteadyCancellationToken cancellation =
                new SuperSteadyCancellationToken();
        session.start(cancellation);
        session.addGyroSample(
                SuperSteadyTestFixtures.gyro(0L, 0.0, 0.0, 0.0),
                cancellation);

        assertThrows(
                IOException.class,
                () -> session.processFrame(
                        SuperSteadyTestFixtures.frame(0L, null, 0.0),
                        SuperSteadyTestFixtures.runtime(),
                        cancellation));
        assertEquals(1, encoders.encoder.abortCalls);
        assertEquals(1, encoders.encoder.closeCalls);
        assertEquals(1, reservations.reservation.abortCalls);
        assertEquals(1, reservations.reservation.closeCalls);
        assertEquals(0, reservations.reservation.commitCalls);
        assertFalse(reservations.destinationExists);
    }

    @Test
    public void cancellationAfterOwnedEncodeStillAbortsUnpublishedOutput()
            throws Exception {
        MockReservationStore reservations = new MockReservationStore(false);
        MockEncoderFactory encoders =
                new MockEncoderFactory(reservations.events);
        encoders.cancelAfterWrite = true;
        SuperSteadyOutputPlan plan =
                SuperSteadyTestFixtures.plan8k30(
                        SuperSteadyTestFixtures.guardrails());
        SuperSteadyRealtimeSession session = new SuperSteadyRealtimeSession(
                plan,
                SuperSteadyTestFixtures.guardrails(),
                SuperSteadyTestFixtures.geometry(),
                SuperSteadyEncoderAdapter.ownedOutputStore(
                        reservations, encoders));
        SuperSteadyCancellationToken cancellation =
                new SuperSteadyCancellationToken();
        session.start(cancellation);
        session.addGyroSample(
                SuperSteadyTestFixtures.gyro(0L, 0.0, 0.0, 0.0),
                cancellation);

        assertThrows(
                CancellationException.class,
                () -> session.processFrame(
                        SuperSteadyTestFixtures.frame(0L, null, 0.0),
                        SuperSteadyTestFixtures.runtime(),
                        cancellation));
        assertEquals(1, encoders.encoder.abortCalls);
        assertEquals(1, encoders.encoder.closeCalls);
        assertEquals(1, reservations.reservation.abortCalls);
        assertEquals(0, reservations.reservation.commitCalls);
        assertFalse(reservations.destinationExists);
    }

    @Test
    public void unverifiedPublishFailureCannotReachEncoderOrReservationCommit()
            throws Exception {
        MockReservationStore reservations = new MockReservationStore(false);
        reservations.failCommit = true;
        MockEncoderFactory encoders =
                new MockEncoderFactory(reservations.events);
        SuperSteadyOutputPlan plan =
                SuperSteadyTestFixtures.plan8k30(
                        SuperSteadyTestFixtures.guardrails());
        SuperSteadyRealtimeSession session = new SuperSteadyRealtimeSession(
                plan,
                SuperSteadyTestFixtures.guardrails(),
                SuperSteadyTestFixtures.geometry(),
                SuperSteadyEncoderAdapter.ownedOutputStore(
                        reservations, encoders));
        SuperSteadyCancellationToken cancellation =
                new SuperSteadyCancellationToken();
        session.start(cancellation);
        processTwoFrames(session, plan, cancellation);

        SuperSteadyException failure = assertThrows(
                SuperSteadyException.class,
                () -> session.finish(cancellation));
        assertEquals(SuperSteadyException.Code.OUTPUT_FAILURE, failure.code());
        assertEquals(0, encoders.encoder.finishCalls);
        assertEquals(1, encoders.encoder.abortCalls);
        assertEquals(1, encoders.encoder.closeCalls);
        assertEquals(0, reservations.reservation.commitCalls);
        assertEquals(1, reservations.reservation.abortCalls);
        assertEquals(1, reservations.reservation.closeCalls);
        assertFalse(reservations.destinationExists);
    }

    @Test
    public void writerRejectsTransformOutsideTheOwnedPlanBeforeEncoding()
            throws Exception {
        MockReservationStore reservations = new MockReservationStore(false);
        MockEncoderFactory encoders =
                new MockEncoderFactory(reservations.events);
        SuperSteadyOutputPlan plan =
                SuperSteadyTestFixtures.plan8k30(
                        SuperSteadyTestFixtures.guardrails());
        SuperSteadyExport.OutputStore output =
                SuperSteadyEncoderAdapter.ownedOutputStore(
                        reservations, encoders);
        SuperSteadyExport.Writer writer = output.reserveNew(plan);
        SuperSteadyFrameTransform wrongClock = SuperSteadyFrameTransform.create(
                0L,
                "OTHER_SENSOR_NS",
                SuperSteadyMotion.TimestampOrigin.FIRST_ROW_START,
                0L,
                18_000_000L,
                0L,
                SuperSteadyTestFixtures.FRAME_PERIOD_NS,
                SuperSteadyCapability.SOURCE_8K,
                SuperSteadyCapability.OUTPUT_4K,
                0.0,
                0.0,
                0.0,
                0.0,
                0.0,
                0.0,
                0.0,
                0.0,
                SuperSteadyFrameTransform.Evidence.anchor(),
                SuperSteadyTestFixtures.guardrails());

        SuperSteadyException failure = assertThrows(
                SuperSteadyException.class,
                () -> writer.writeFrame(
                        "source-frame",
                        wrongClock,
                        new SuperSteadyCancellationToken()));
        assertEquals(
                SuperSteadyException.Code.OUTPUT_FAILURE, failure.code());
        assertEquals(0, encoders.encoder.writeCalls);
        writer.abort();
        writer.close();
    }

    private static void processTwoFrames(
            SuperSteadyRealtimeSession session,
            SuperSteadyOutputPlan plan,
            SuperSteadyCancellationToken cancellation) throws IOException {
        session.addGyroSample(
                SuperSteadyTestFixtures.gyro(0L, 0.0, 0.0, 0.0),
                cancellation);
        session.processFrame(
                SuperSteadyTestFixtures.frame(0L, null, 0.0),
                SuperSteadyTestFixtures.runtime(),
                cancellation);
        long period = SuperSteadyTestFixtures.framePeriodNs(plan);
        session.addGyroSample(
                SuperSteadyTestFixtures.gyro(period, 0.0, 0.01, 0.0),
                cancellation);
        session.processFrame(
                SuperSteadyTestFixtures.frame(
                        period,
                        SuperSteadyTestFixtures.flow(
                                period, 0.05, 0.0, 0.0),
                        0.0),
                SuperSteadyTestFixtures.runtime(),
                cancellation);
    }

    private static boolean eventBefore(
            List<String> events, String first, String second) {
        return events.indexOf(first) >= 0
                && events.indexOf(first) < events.indexOf(second);
    }

    private static final class MockEncoderFactory
            implements SuperSteadyEncoderAdapter.Factory<String> {
        final List<String> events;
        final MockEncoder encoder;
        boolean failOpen;
        boolean failWrite;
        boolean cancelAfterWrite;
        int openCalls;
        SuperSteadyOutputPlan openedPlan;
        String openedTarget;

        MockEncoderFactory(List<String> events) {
            this.events = events;
            encoder = new MockEncoder(events);
        }

        @Override
        public SuperSteadyEncoderAdapter.Encoder open(
                SuperSteadyOutputPlan plan, String encoderTarget)
                throws IOException {
            openCalls++;
            openedPlan = plan;
            openedTarget = encoderTarget;
            events.add("encoder.open");
            if (failOpen) throw new IOException("mock encoder open failed");
            encoder.failWrite = failWrite;
            encoder.cancelAfterWrite = cancelAfterWrite;
            return encoder;
        }
    }

    private static final class MockReservationStore
            implements SuperSteadyEncoderAdapter.ReservationStore<String> {
        final List<String> events;
        boolean destinationExists;
        boolean failCommit;
        int reserveCalls;
        MockReservation reservation;

        MockReservationStore(boolean destinationExists) {
            this.destinationExists = destinationExists;
            events = new ArrayList<>();
        }

        @Override
        public SuperSteadyEncoderAdapter.Reservation<String> reserveNew(
                SuperSteadyOutputPlan plan) {
            if (destinationExists) {
                throw new SuperSteadyException(
                        SuperSteadyException.Code.OUTPUT_EXISTS,
                        "destination exists");
            }
            reserveCalls++;
            events.add("reservation.reserve");
            reservation = new MockReservation(plan, events, this);
            return reservation;
        }
    }

    private static final class MockReservation
            implements SuperSteadyEncoderAdapter.Reservation<String> {
        final String destinationKey;
        final String encoderTarget;
        final List<String> events;
        final MockReservationStore owner;
        int commitCalls;
        int abortCalls;
        int closeCalls;

        MockReservation(
                SuperSteadyOutputPlan plan,
                List<String> events,
                MockReservationStore owner) {
            destinationKey = plan.destinationKey();
            encoderTarget = "exclusive:" + destinationKey;
            this.events = events;
            this.owner = owner;
        }

        @Override
        public String destinationKey() {
            return destinationKey;
        }

        @Override
        public String encoderTarget() {
            return encoderTarget;
        }

        @Override
        public void commit(
                SuperSteadyExport.Provenance provenance,
                SuperSteadyCancellationToken cancellationToken) throws IOException {
            cancellationToken.throwIfCancelled();
            commitCalls++;
            events.add("reservation.commit");
            if (owner.failCommit) throw new IOException("mock publish failed");
            owner.destinationExists = true;
        }

        @Override
        public void abort() {
            abortCalls++;
            events.add("reservation.abort");
            owner.destinationExists = false;
        }

        @Override
        public void close() {
            closeCalls++;
            events.add("reservation.close");
        }
    }

    private static final class MockEncoder
            implements SuperSteadyEncoderAdapter.Encoder {
        final List<String> events;
        boolean failWrite;
        boolean cancelAfterWrite;
        int writeCalls;
        int finishCalls;
        int abortCalls;
        int closeCalls;

        MockEncoder(List<String> events) {
            this.events = events;
        }

        @Override
        public void writeFrame(
                Object sourcePayload,
                SuperSteadyFrameTransform transform,
                SuperSteadyCancellationToken cancellationToken) throws IOException {
            cancellationToken.throwIfCancelled();
            writeCalls++;
            events.add("encoder.write");
            if (failWrite) throw new IOException("mock encode failed");
            if (cancelAfterWrite) cancellationToken.cancel();
        }

        @Override
        public void finish(
                SuperSteadyExport.Provenance provenance,
                SuperSteadyCancellationToken cancellationToken) {
            cancellationToken.throwIfCancelled();
            finishCalls++;
            events.add("encoder.finish");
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
