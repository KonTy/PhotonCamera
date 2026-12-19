package com.particlesdevs.photoncamera.capture;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/** One finite app-owned lease; retained callback scopes remain read-only after retirement. */
public final class DiagnosticWriteScope {
    private static final AtomicReference<DiagnosticWriteScope> ACTIVE = new AtomicReference<>();
    private static final ThreadLocal<DiagnosticWriteScope> CALLBACK = new ThreadLocal<>();
    private static final AtomicInteger CONTINUATIONS = new AtomicInteger();
    private final Object owner;
    private final Consumer<String> receipt;
    private final Set<String> reported = new HashSet<>();
    private boolean released;
    private DiagnosticDrainOwner ledger;

    private DiagnosticWriteScope(Object owner, Consumer<String> receipt) {
        this.owner = Objects.requireNonNull(owner, "owner");
        this.receipt = Objects.requireNonNull(receipt, "receipt");
    }

    static DiagnosticWriteScope create(Object owner, Consumer<String> receipt) {
        return new DiagnosticWriteScope(owner, receipt);
    }

    void activate() {
        synchronized (DiagnosticWriteScope.class) {
            if (CONTINUATIONS.get() != 0 || !ACTIVE.compareAndSet(null, this)) {
                throw new IllegalStateException("UNKNOWN: app continuations or diagnostic owner have not drained");
            }
        }
    }

    public static void submit(Executor delegate, Runnable task) {
        submit(delegate, task, false);
    }

    public static void submitRetiring(Executor delegate, Runnable task) {
        submit(delegate, task, true);
    }

    private static void submit(Executor delegate, Runnable task, boolean retiring) {
        Objects.requireNonNull(delegate, "delegate");
        Objects.requireNonNull(task, "task");
        Runnable scoped;
        synchronized (DiagnosticWriteScope.class) {
            DiagnosticWriteScope scope = CALLBACK.get();
            if (scope == null) scope = ACTIVE.get();
            scoped = scope == null ? task : retiring && scope.ledger.active()
                    ? scope.ledger.prepareRetiringTask(task) : scope.ledger.retainedContinuation(task);
            CONTINUATIONS.incrementAndGet();
        }
        // A submission exception leaves the count held: acceptance/execution is UNKNOWN.
        delegate.execute(() -> {
            try { scoped.run(); }
            finally { CONTINUATIONS.decrementAndGet(); }
        });
    }

    public static boolean blocksSetup() { return ACTIVE.get() != null; }

    public static boolean isOrdinaryIdle() {
        synchronized (DiagnosticWriteScope.class) {
            return ACTIVE.get() == null && CALLBACK.get() == null && CONTINUATIONS.get() == 0;
        }
    }

    public static boolean ownedBy(Object owner) {
        DiagnosticWriteScope active = ACTIVE.get();
        return active != null && active.owner == owner;
    }

    synchronized void bindLedger(DiagnosticDrainOwner ledger) {
        if (this.ledger != null) throw new IllegalStateException("UNKNOWN: scope ledger already bound");
        this.ledger = Objects.requireNonNull(ledger, "ledger");
    }

    public static DiagnosticDrainOwner ledgerFor(Object owner) {
        DiagnosticWriteScope scope = CALLBACK.get();
        if (scope == null || scope.owner != owner) scope = ACTIVE.get();
        if (scope == null || scope.owner != owner) return null;
        synchronized (scope) {
            if (scope.ledger == null) throw new IllegalStateException("UNKNOWN: diagnostic ledger not bound");
            return scope.ledger;
        }
    }

    public static boolean readOnly() { return CALLBACK.get() != null || ACTIVE.get() != null; }

    public static boolean allowStatusWrite(String operation) {
        DiagnosticWriteScope scope = CALLBACK.get();
        if (scope == null) scope = ACTIVE.get();
        if (scope == null) return true;
        scope.reportOnce("STATUS_WRITE_REJECTED operation=" + operation + " reason=DIAGNOSTIC_SCOPE");
        return false;
    }

    public static IllegalStateException unsupportedRead(String operation, Throwable cause) {
        DiagnosticWriteScope scope = CALLBACK.get();
        if (scope == null) scope = ACTIVE.get();
        if (scope != null) scope.reportOnce("UNKNOWN operation=" + operation + " reason=UNSUPPORTED_INPUT_TYPE");
        return new IllegalStateException("UNKNOWN: unsupported diagnostic read " + operation, cause);
    }

    public void runCallback(Runnable callback) {
        DiagnosticWriteScope previous = CALLBACK.get();
        CALLBACK.set(this);
        try {
            callback.run();
        } finally {
            if (previous == null) CALLBACK.remove();
            else CALLBACK.set(previous);
        }
    }

    public synchronized void reportOnce(String message) {
        if (reported.size() < 32 && reported.add(message)) receipt.accept(message);
    }

    /** Caller must first prove registered native resources and submitted tasks actually drained. */
    synchronized void releaseAfterDrain() {
        if (released || !ACTIVE.compareAndSet(this, null)) {
            throw new IllegalStateException("UNKNOWN: diagnostic scope release identity mismatch");
        }
        released = true;
        receipt.accept("WRITE_SCOPE_RELEASED reason=ACTUAL_REGISTERED_DRAIN");
    }
}
