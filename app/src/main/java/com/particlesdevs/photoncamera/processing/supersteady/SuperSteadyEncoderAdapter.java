package com.particlesdevs.photoncamera.processing.supersteady;

import com.particlesdevs.photoncamera.processing.encoder.VideoCodecSupport;

import java.io.IOException;
import java.util.Objects;

/**
 * Adapter to the maintained encoder capability/bitrate primitive. Resolution,
 * frame rate and physical source producer remain separate exact capabilities.
 * The same class binds an encoder owner to an exclusive output reservation for
 * source-lane tests and future shared-recorder integration.
 */
public final class SuperSteadyEncoderAdapter {
    private SuperSteadyEncoderAdapter() {}

    public static boolean hasEncoder(SuperSteadyCapability.Codec codec) {
        return codec == SuperSteadyCapability.Codec.HEVC
                ? VideoCodecSupport.hasHevcEncoder()
                : VideoCodecSupport.hasAvcEncoder();
    }

    public static int clampBitrate(
            SuperSteadyCapability.Codec codec, int requestedBitrateBps) {
        return VideoCodecSupport.clampVideoBitrate(
                codec.mimeType(), requestedBitrateBps);
    }

    /**
     * Canonical reservation primitive. {@code commit} must publish the target
     * without replacement; {@code abort} must discard an unpublished target.
     */
    public interface Reservation<T> extends AutoCloseable {
        String destinationKey();

        T encoderTarget();

        void commit(
                SuperSteadyExport.Provenance provenance,
                SuperSteadyCancellationToken cancellationToken)
                throws IOException, SuperSteadyException;

        void abort() throws IOException;

        @Override
        void close() throws IOException;
    }

    public interface ReservationStore<T> {
        Reservation<T> reserveNew(SuperSteadyOutputPlan plan)
                throws IOException, SuperSteadyException;
    }

    /** One encoder instance; it never owns the camera or output reservation. */
    public interface Encoder extends AutoCloseable {
        void writeFrame(
                Object sourcePayload,
                SuperSteadyFrameTransform transform,
                SuperSteadyCancellationToken cancellationToken)
                throws IOException, SuperSteadyException;

        void finish(
                SuperSteadyExport.Provenance provenance,
                SuperSteadyCancellationToken cancellationToken)
                throws IOException, SuperSteadyException;

        void abort() throws IOException;

        @Override
        void close() throws IOException;
    }

    public interface Factory<T> {
        Encoder open(
                SuperSteadyOutputPlan plan,
                T encoderTarget)
                throws IOException, SuperSteadyException;
    }

    /**
     * Combines reservation and encoder ownership behind the existing
     * {@link SuperSteadyExport.OutputStore}. The returned writer is the sole
     * owner of both resources and aborts the reservation if open fails.
     */
    public static <T> SuperSteadyExport.OutputStore ownedOutputStore(
            ReservationStore<T> reservationStore,
            Factory<T> encoderFactory) {
        Objects.requireNonNull(reservationStore, "reservationStore");
        Objects.requireNonNull(encoderFactory, "encoderFactory");
        return plan -> {
            Reservation<T> reservation = reservationStore.reserveNew(plan);
            if (reservation == null) {
                throw new SuperSteadyException(
                        SuperSteadyException.Code.OUTPUT_FAILURE,
                        "reservation store returned no exclusive destination");
            }
            if (!plan.destinationKey().equals(reservation.destinationKey())) {
                SuperSteadyException failure = new SuperSteadyException(
                        SuperSteadyException.Code.OUTPUT_FAILURE,
                        "reserved destination " + reservation.destinationKey()
                                + " does not match plan " + plan.destinationKey());
                closeReservationAfterOpenFailure(reservation, failure);
                throw failure;
            }
            final Encoder encoder;
            try {
                encoder = encoderFactory.open(plan, reservation.encoderTarget());
            } catch (IOException | SuperSteadyException e) {
                closeReservationAfterOpenFailure(reservation, e);
                throw e;
            }
            if (encoder == null) {
                SuperSteadyException failure = new SuperSteadyException(
                        SuperSteadyException.Code.OUTPUT_FAILURE,
                        "encoder factory returned no encoder owner");
                closeReservationAfterOpenFailure(reservation, failure);
                throw failure;
            }
            return new OwnedWriter<>(plan, reservation, encoder);
        };
    }

    private static void closeReservationAfterOpenFailure(
            Reservation<?> reservation, Exception reason) {
        try {
            reservation.abort();
        } catch (IOException e) {
            reason.addSuppressed(e);
        } finally {
            try {
                reservation.close();
            } catch (IOException e) {
                reason.addSuppressed(e);
            }
        }
    }

    private enum WriterState {
        OPEN,
        COMMITTED,
        ABORTED,
        CLOSED
    }

    private static final class OwnedWriter<T> implements SuperSteadyExport.Writer {
        private final SuperSteadyOutputPlan plan;
        private final Reservation<T> reservation;
        private final Encoder encoder;
        private final String timestampDomain;
        private final long expectedPresentationDurationNs;
        private WriterState state = WriterState.OPEN;
        private boolean encoderClosed;
        private boolean reservationClosed;
        private long writtenFrames;
        private long firstSourceTimestampNs = Long.MIN_VALUE;
        private long lastOutputTimestampNs = Long.MIN_VALUE;

        OwnedWriter(
                SuperSteadyOutputPlan plan,
                Reservation<T> reservation,
                Encoder encoder) {
            this.plan = plan;
            this.reservation = reservation;
            this.encoder = encoder;
            timestampDomain = plan.capability().producerProof().timestampDomain();
            expectedPresentationDurationNs = Math.max(
                    1L,
                    Math.round(1_000_000_000.0 / plan.outputFramesPerSecond()));
        }

        @Override
        public void writeFrame(
                Object sourcePayload,
                SuperSteadyFrameTransform transform,
                SuperSteadyCancellationToken cancellationToken)
                throws IOException, SuperSteadyException {
            requireOpen();
            cancellationToken.throwIfCancelled();
            validateTransform(transform);
            encoder.writeFrame(sourcePayload, transform, cancellationToken);
            cancellationToken.throwIfCancelled();
            writtenFrames++;
            lastOutputTimestampNs = transform.outputTimestampNs();
        }

        @Override
        public void commit(
                SuperSteadyExport.Provenance provenance,
                SuperSteadyCancellationToken cancellationToken)
                throws IOException, SuperSteadyException {
            requireOpen();
            Objects.requireNonNull(provenance, "provenance");
            cancellationToken.throwIfCancelled();
            SuperSteadyExport.requireMatchingSavedIdentity(
                    plan, provenance.savedPlan());
            if (writtenFrames != provenance.frameCount()
                    || provenance.lastOutputTimestampNs() != lastOutputTimestampNs
                    || !plan.capability().outputSize().equals(provenance.outputSize())) {
                throw new SuperSteadyException(
                        SuperSteadyException.Code.OUTPUT_FAILURE,
                        "encoder ownership path received provenance for a different stream");
            }
            encoder.finish(provenance, cancellationToken);
            cancellationToken.throwIfCancelled();
            reservation.commit(provenance, cancellationToken);
            state = WriterState.COMMITTED;
        }

        @Override
        public void abort() throws IOException {
            if (state != WriterState.OPEN) return;
            state = WriterState.ABORTED;
            IOException failure = null;
            try {
                encoder.abort();
            } catch (IOException e) {
                failure = e;
            }
            try {
                reservation.abort();
            } catch (IOException e) {
                if (failure == null) failure = e;
                else failure.addSuppressed(e);
            }
            if (failure != null) throw failure;
        }

        @Override
        public void close() throws IOException {
            if (state == WriterState.CLOSED) return;
            IOException failure = null;
            if (state == WriterState.OPEN) {
                try {
                    abort();
                } catch (IOException e) {
                    failure = e;
                }
            }
            if (!encoderClosed) {
                encoderClosed = true;
                try {
                    encoder.close();
                } catch (IOException e) {
                    if (failure == null) failure = e;
                    else failure.addSuppressed(e);
                }
            }
            if (!reservationClosed) {
                reservationClosed = true;
                try {
                    reservation.close();
                } catch (IOException e) {
                    if (failure == null) failure = e;
                    else failure.addSuppressed(e);
                }
            }
            state = WriterState.CLOSED;
            if (failure != null) throw failure;
        }

        private void validateTransform(SuperSteadyFrameTransform transform) {
            Objects.requireNonNull(transform, "transform");
            if (!timestampDomain.equals(transform.sourceTimestampDomain())
                    || transform.sourceTimestampOrigin()
                    != SuperSteadyMotion.TimestampOrigin.FIRST_ROW_START
                    || transform.sourceSequenceNumber() != writtenFrames
                    || !plan.capability().sourceSize().equals(transform.sourceSize())
                    || !plan.capability().outputSize().equals(transform.outputSize())
                    || transform.presentationDurationNs()
                    != expectedPresentationDurationNs) {
                throw new SuperSteadyException(
                        SuperSteadyException.Code.OUTPUT_FAILURE,
                        "encoder received a transform outside the exact plan/frame contract");
            }
            long expectedOutputTimestampNs;
            if (writtenFrames == 0) {
                firstSourceTimestampNs = transform.sourceTimestampNs();
                expectedOutputTimestampNs = 0L;
            } else {
                try {
                    expectedOutputTimestampNs = Math.subtractExact(
                            transform.sourceTimestampNs(),
                            firstSourceTimestampNs);
                } catch (ArithmeticException e) {
                    throw new SuperSteadyException(
                            SuperSteadyException.Code.INVALID_TIMING,
                            "encoder source timestamp subtraction overflowed",
                            e);
                }
            }
            if (transform.outputTimestampNs() != expectedOutputTimestampNs) {
                throw new SuperSteadyException(
                        SuperSteadyException.Code.INVALID_TIMING,
                        "encoder output PTS " + transform.outputTimestampNs()
                                + " does not preserve source time "
                                + expectedOutputTimestampNs);
            }
            if (!transform.isAdmissible()) {
                throw new SuperSteadyException(
                        SuperSteadyException.Code.GUARDRAIL,
                        "encoder received an inadmissible crop/transform");
            }
        }

        private void requireOpen() {
            if (state != WriterState.OPEN) {
                throw new SuperSteadyException(
                        SuperSteadyException.Code.OUTPUT_FAILURE,
                        "encoder writer is " + state + ", expected OPEN");
            }
        }
    }
}
