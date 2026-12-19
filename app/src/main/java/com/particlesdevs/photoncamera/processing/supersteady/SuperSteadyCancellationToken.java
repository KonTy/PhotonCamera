package com.particlesdevs.photoncamera.processing.supersteady;

import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.Objects;

/** Thread-safe cancellation signal shared by estimator and export transaction. */
public final class SuperSteadyCancellationToken {
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private final BooleanSupplier externalCancellation;

    public SuperSteadyCancellationToken() {
        this(() -> false);
    }

    public SuperSteadyCancellationToken(BooleanSupplier externalCancellation) {
        this.externalCancellation = Objects.requireNonNull(
                externalCancellation, "externalCancellation");
    }

    public boolean isCancelled() {
        return cancelled.get() || externalCancellation.getAsBoolean();
    }

    public void cancel() {
        cancelled.set(true);
    }

    public void throwIfCancelled() {
        if (isCancelled()) {
            throw new CancellationException("Super Steady processing was cancelled");
        }
    }
}
