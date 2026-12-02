package com.particlesdevs.photoncamera.processing.supersteady;

import org.junit.Test;

import java.io.IOException;
import java.util.concurrent.CancellationException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class SuperSteadyExportTest {
    @Test
    public void existingDestinationIsNeverReplaced() throws Exception {
        SuperSteadyOutputPlan plan =
                SuperSteadyTestFixtures.plan8k30(
                        SuperSteadyTestFixtures.guardrails());
        MemoryStore store = new MemoryStore(true);
        SuperSteadyRealtimeSession session = new SuperSteadyRealtimeSession(
                plan,
                SuperSteadyTestFixtures.guardrails(),
                SuperSteadyTestFixtures.geometry(),
                store);
        SuperSteadyException failure = assertThrows(
                SuperSteadyException.class,
                () -> session.start(new SuperSteadyCancellationToken()));

        assertEquals(SuperSteadyException.Code.OUTPUT_EXISTS, failure.code());
        assertTrue(store.destinationExists);
        assertFalse(store.reserved);
        assertEquals(0, store.writer.openedFrames);
    }

    @Test
    public void unverifiedExportCannotCommitSyntheticProvenance()
            throws Exception {
        SuperSteadyGuardrails guardrails = SuperSteadyTestFixtures.guardrails();
        SuperSteadyOutputPlan plan =
                SuperSteadyTestFixtures.plan8k30(guardrails);
        MemoryStore store = new MemoryStore(false);
        SuperSteadyRealtimeSession session = new SuperSteadyRealtimeSession(
                plan, guardrails, SuperSteadyTestFixtures.geometry(), store);
        SuperSteadyCancellationToken cancellation =
                new SuperSteadyCancellationToken();
        long period = SuperSteadyTestFixtures.framePeriodNs(plan);

        session.start(cancellation);
        session.addGyroSample(
                SuperSteadyTestFixtures.gyro(0L, 0.0, 0.0, 0.0),
                cancellation);
        session.processFrame(
                SuperSteadyTestFixtures.frame(0L, null, 0.0),
                SuperSteadyTestFixtures.runtime(),
                cancellation);
        session.addGyroSample(
                SuperSteadyTestFixtures.gyro(period, 0.0, 0.01, 0.0),
                cancellation);
        session.processFrame(
                SuperSteadyTestFixtures.frame(
                        period,
                        SuperSteadyTestFixtures.flow(period, 0.05, 0.0, 0.0),
                        0.0),
                SuperSteadyTestFixtures.runtime(),
                cancellation);
        SuperSteadyException failure = assertThrows(
                SuperSteadyException.class,
                () -> session.finish(cancellation));

        assertEquals(
                SuperSteadyException.Code.OUTPUT_FAILURE, failure.code());
        assertFalse(session.isCommitted());
        assertFalse(store.writer.committed);
        assertTrue(store.writer.aborted);
        assertTrue(store.writer.closed);
        assertFalse(store.destinationExists);
        assertEquals(2, store.writer.openedFrames);
    }

    @Test
    public void cancellationAbortsReservedOutputWithoutCommit()
            throws Exception {
        SuperSteadyGuardrails guardrails = SuperSteadyTestFixtures.guardrails();
        SuperSteadyOutputPlan plan =
                SuperSteadyTestFixtures.plan8k30(guardrails);
        MemoryStore store = new MemoryStore(false);
        SuperSteadyRealtimeSession session = new SuperSteadyRealtimeSession(
                plan, guardrails, SuperSteadyTestFixtures.geometry(), store);
        SuperSteadyCancellationToken cancellation =
                new SuperSteadyCancellationToken();

        session.start(cancellation);
        session.addGyroSample(
                SuperSteadyTestFixtures.gyro(0L, 0.0, 0.0, 0.0),
                cancellation);
        session.processFrame(
                SuperSteadyTestFixtures.frame(0L, null, 0.0),
                SuperSteadyTestFixtures.runtime(),
                cancellation);
        cancellation.cancel();

        assertThrows(
                CancellationException.class,
                () -> session.processFrame(
                        SuperSteadyTestFixtures.frame(
                                SuperSteadyTestFixtures.framePeriodNs(plan),
                                SuperSteadyTestFixtures.flow(
                                        SuperSteadyTestFixtures.framePeriodNs(plan),
                                        0.0,
                                        0.0,
                                        0.0),
                                0.0),
                        SuperSteadyTestFixtures.runtime(),
                        cancellation));
        assertTrue(store.writer.aborted);
        assertTrue(store.writer.closed);
        assertFalse(store.writer.committed);
        assertFalse(store.destinationExists);
    }

    @Test
    public void anchorOnlyTransactionCannotClaimCompletedSuperSteady()
            throws Exception {
        SuperSteadyGuardrails guardrails = SuperSteadyTestFixtures.guardrails();
        SuperSteadyOutputPlan plan =
                SuperSteadyTestFixtures.plan8k30(guardrails);
        MemoryStore store = new MemoryStore(false);
        SuperSteadyRealtimeSession session = new SuperSteadyRealtimeSession(
                plan, guardrails, SuperSteadyTestFixtures.geometry(), store);
        SuperSteadyCancellationToken cancellation =
                new SuperSteadyCancellationToken();
        session.start(cancellation);
        session.addGyroSample(
                SuperSteadyTestFixtures.gyro(0L, 0.0, 0.0, 0.0),
                cancellation);
        session.processFrame(
                SuperSteadyTestFixtures.frame(0L, null, 0.0),
                SuperSteadyTestFixtures.runtime(),
                cancellation);

        assertThrows(
                SuperSteadyException.class,
                () -> session.finish(cancellation));
        assertTrue(store.writer.aborted);
        assertFalse(store.writer.committed);
        assertFalse(store.destinationExists);
    }

    private static final class MemoryStore implements SuperSteadyExport.OutputStore {
        boolean destinationExists;
        boolean reserved;
        final MemoryWriter writer = new MemoryWriter();

        MemoryStore(boolean destinationExists) {
            this.destinationExists = destinationExists;
        }

        @Override
        public SuperSteadyExport.Writer reserveNew(SuperSteadyOutputPlan plan) {
            if (destinationExists) {
                throw new SuperSteadyException(
                        SuperSteadyException.Code.OUTPUT_EXISTS,
                        "destination " + plan.destinationKey() + " already exists");
            }
            reserved = true;
            writer.plan = plan;
            return writer;
        }

        private final class MemoryWriter implements SuperSteadyExport.Writer {
            SuperSteadyOutputPlan plan;
            int openedFrames;
            boolean committed;
            boolean aborted;
            boolean closed;

            @Override
            public void writeFrame(
                    Object sourcePayload,
                    SuperSteadyFrameTransform transform,
                    SuperSteadyCancellationToken cancellationToken) {
                cancellationToken.throwIfCancelled();
                openedFrames++;
            }

            @Override
            public void commit(
                    SuperSteadyExport.Provenance provenance,
                    SuperSteadyCancellationToken cancellationToken) {
                cancellationToken.throwIfCancelled();
                SuperSteadyExport.requireMatchingSavedIdentity(
                        plan, provenance.savedPlan());
                committed = true;
                destinationExists = true;
            }

            @Override
            public void abort() {
                aborted = true;
                destinationExists = false;
            }

            @Override
            public void close() throws IOException {
                closed = true;
            }
        }
    }
}
