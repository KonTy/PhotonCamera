package com.particlesdevs.photoncamera.processing.supersteady;

import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.CancellationException;

/**
 * Synchronous real-time source transaction. It retains one frame at a time and
 * does not own camera session, scanner, saved-mode or shared recorder state.
 */
public final class SuperSteadyRealtimeSession implements AutoCloseable {
    private enum State {
        NEW,
        OPEN,
        COMMITTED,
        FAILED,
        CANCELLED
    }

    private final SuperSteadyOutputPlan plan;
    private final SuperSteadyEstimator estimator;
    private final SuperSteadyExport.OutputStore outputStore;
    private SuperSteadyExport.Writer writer;
    private State state = State.NEW;
    private long firstSourceTimestampNs = Long.MIN_VALUE;
    private long lastSourceTimestampNs;
    private long lastOutputTimestampNs;
    private long exportedFrames;
    private long stabilizedFrames;
    private double maximumWidthCropFraction;
    private double maximumHeightCropFraction;

    public SuperSteadyRealtimeSession(
            SuperSteadyOutputPlan plan,
            SuperSteadyGuardrails guardrails,
            SuperSteadyMotion.SensorGeometry geometry,
            SuperSteadyExport.OutputStore outputStore) {
        this.plan = Objects.requireNonNull(plan, "plan");
        Objects.requireNonNull(guardrails, "guardrails");
        Objects.requireNonNull(geometry, "geometry");
        this.outputStore = Objects.requireNonNull(outputStore, "outputStore");
        estimator = new SuperSteadyEstimator(plan, guardrails, geometry);
    }

    public synchronized void start(SuperSteadyCancellationToken cancellationToken)
            throws IOException {
        requireState(State.NEW);
        cancellationToken = requireToken(cancellationToken);
        cancellationToken.throwIfCancelled();
        try {
            writer = outputStore.reserveNew(plan);
            if (writer == null) {
                throw new SuperSteadyException(
                        SuperSteadyException.Code.OUTPUT_FAILURE,
                        "output store returned no writer for a reserved destination");
            }
            state = State.OPEN;
        } catch (CancellationException | SuperSteadyException e) {
            state = State.FAILED;
            throw e;
        } catch (IOException e) {
            state = State.FAILED;
            throw e;
        }
    }

    public synchronized void addGyroSample(
            SuperSteadyMotion.GyroSample sample,
            SuperSteadyCancellationToken cancellationToken) {
        if (state != State.NEW && state != State.OPEN) {
            throw new SuperSteadyException(
                    SuperSteadyException.Code.OUTPUT_FAILURE,
                    "cannot add motion evidence while session is " + state);
        }
        estimator.addGyroSample(sample, requireToken(cancellationToken));
    }

    public synchronized SuperSteadyFrameTransform processFrame(
            SuperSteadyMotion.Frame frame,
            SuperSteadyGuardrails.RuntimeState runtimeState,
            SuperSteadyCancellationToken cancellationToken) throws IOException {
        requireState(State.OPEN);
        cancellationToken = requireToken(cancellationToken);
        SuperSteadyFrameTransform transform;
        try {
            transform = estimator.estimate(frame, runtimeState, cancellationToken);
            cancellationToken.throwIfCancelled();
            writer.writeFrame(frame.payload, transform, cancellationToken);
            cancellationToken.throwIfCancelled();
        } catch (CancellationException e) {
            failAndAbort(State.CANCELLED, e);
            throw e;
        } catch (SuperSteadyException e) {
            failAndAbort(State.FAILED, e);
            throw e;
        } catch (IOException e) {
            failAndAbort(State.FAILED, e);
            throw e;
        }
        if (exportedFrames == 0) firstSourceTimestampNs = frame.timestampNs;
        lastSourceTimestampNs = frame.timestampNs;
        lastOutputTimestampNs = transform.outputTimestampNs();
        exportedFrames++;
        if (transform.evidence().kind
                == SuperSteadyFrameTransform.EvidenceKind.GYRO_ROTATION_OPTICAL_FLOW) {
            stabilizedFrames++;
        }
        maximumWidthCropFraction = Math.max(
                maximumWidthCropFraction, transform.crop().widthCropFraction);
        maximumHeightCropFraction = Math.max(
                maximumHeightCropFraction, transform.crop().heightCropFraction);
        return transform;
    }

    public synchronized SuperSteadyExport.Provenance finish(
            SuperSteadyCancellationToken cancellationToken) throws IOException {
        requireState(State.OPEN);
        cancellationToken = requireToken(cancellationToken);
        if (exportedFrames < 2 || stabilizedFrames == 0) {
            SuperSteadyException failure = new SuperSteadyException(
                    SuperSteadyException.Code.OUTPUT_FAILURE,
                    "cannot commit Super Steady without a fused gyro/rotation/flow frame");
            failAndAbort(State.FAILED, failure);
            throw failure;
        }
        SuperSteadyExport.Provenance provenance;
        try {
            provenance = new SuperSteadyExport.Provenance(
                    plan.saved(),
                    plan.capability().producerProof(),
                    plan.capability().outputSize(),
                    exportedFrames,
                    stabilizedFrames,
                    firstSourceTimestampNs,
                    lastSourceTimestampNs,
                    lastOutputTimestampNs,
                    maximumWidthCropFraction,
                    maximumHeightCropFraction);
            cancellationToken.throwIfCancelled();
            SuperSteadyExport.requireMatchingSavedIdentity(plan, provenance.savedPlan());
            writer.commit(provenance, cancellationToken);
        } catch (CancellationException e) {
            failAndAbort(State.CANCELLED, e);
            throw e;
        } catch (SuperSteadyException | IllegalArgumentException e) {
            failAndAbort(State.FAILED, e);
            throw e;
        } catch (IOException e) {
            failAndAbort(State.FAILED, e);
            throw e;
        }
        state = State.COMMITTED;
        SuperSteadyExport.Writer committedWriter = writer;
        writer = null;
        try {
            committedWriter.close();
        } catch (IOException e) {
            throw new IOException(
                    "Super Steady output committed, but closing the encoder failed", e);
        }
        return provenance;
    }

    public synchronized void cancel() throws IOException {
        if (state == State.OPEN || state == State.NEW) {
            state = State.CANCELLED;
            if (writer != null) {
                SuperSteadyExport.Writer current = writer;
                writer = null;
                IOException failure = null;
                try {
                    current.abort();
                } catch (IOException e) {
                    failure = e;
                }
                try {
                    current.close();
                } catch (IOException e) {
                    if (failure == null) failure = e;
                    else failure.addSuppressed(e);
                }
                if (failure != null) throw failure;
            }
        }
    }

    public synchronized int retainedGyroSamples() {
        return estimator.retainedGyroSamples();
    }

    public synchronized long exportedFrames() {
        return exportedFrames;
    }

    public synchronized boolean isCommitted() {
        return state == State.COMMITTED;
    }

    @Override
    public synchronized void close() throws IOException {
        if (state == State.NEW || state == State.OPEN) cancel();
        if (writer != null && state != State.COMMITTED) {
            writer.close();
            writer = null;
        }
    }

    private void failAndAbort(State nextState, Exception reason) throws IOException {
        state = nextState;
        SuperSteadyExport.Writer current = writer;
        writer = null;
        if (current != null) {
            IOException closeFailure = null;
            try {
                current.abort();
            } catch (IOException abortFailure) {
                reason.addSuppressed(abortFailure);
            } finally {
                try {
                    current.close();
                } catch (IOException e) {
                    closeFailure = e;
                }
            }
            if (closeFailure != null) reason.addSuppressed(closeFailure);
        }
    }

    private void requireState(State expected) {
        if (state != expected) {
            throw new SuperSteadyException(
                    SuperSteadyException.Code.OUTPUT_FAILURE,
                    "Super Steady session is " + state + ", expected " + expected);
        }
    }

    private static SuperSteadyCancellationToken requireToken(
            SuperSteadyCancellationToken token) {
        return Objects.requireNonNull(token, "cancellationToken");
    }
}
