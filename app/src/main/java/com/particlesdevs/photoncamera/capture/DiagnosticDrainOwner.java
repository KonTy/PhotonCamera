package com.particlesdevs.photoncamera.capture;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** Identity-bound submission/resource ledger, independent of the current controller reference. */
public final class DiagnosticDrainOwner {
    public enum Kind { OPEN_CALLBACK, CONFIGURATION, SESSION_CLOSE, DEVICE_CLOSE, SEQUENCE,
        RECORDER_RELEASE, SURFACE_RELEASE, ORDINARY_SURFACE_HANDOFF, POSTED_TASK, RESTORATION }

    public static final class Obligation {
        public final Kind kind;
        private final DiagnosticDrainOwner owner;
        private Object identity;
        private final Object device;
        private final VideoQualificationContext.Completion completion;
        private boolean complete;
        private boolean bound;
        private boolean failedSession;
        private boolean closedByDevice;

        private Obligation(DiagnosticDrainOwner owner, Kind kind, Object identity, Object device) {
            this(owner, kind, identity, device, false);
        }

        private Obligation(DiagnosticDrainOwner owner, Kind kind, Object identity, Object device, boolean retiring) {
            this.owner = owner;
            this.kind = kind;
            this.identity = identity;
            this.device = device;
            completion = retiring ? null : owner.context.expect(coreKind(kind));
        }
    }

    private final DiagnosticWriteScope writes;
    private final VideoQualificationContext context;
    private final Consumer<String> receipt;
    private final Map<Object, Obligation> pending = new IdentityHashMap<>();
    private final Map<Object, Boolean> closedDevices = new IdentityHashMap<>();
    private final ArrayList<Consumer<Runnable>> deferredTeardown = new ArrayList<>();
    private final ArrayList<VideoQualificationContext.Completion> teardownTickets = new ArrayList<>();
    private boolean restoring;
    private boolean restored;
    private boolean sealed;
    private boolean released;
    private boolean retired;
    private boolean teardownStarted;
    private int teardownPending;
    private final long deadlineNanos = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(30);

    public DiagnosticDrainOwner(Object owner, VideoQualificationContext.OriginalState staged,
                                Consumer<String> receipt) {
        this.receipt = Objects.requireNonNull(receipt, "receipt");
        context = new VideoQualificationContext(owner, staged);
        writes = DiagnosticWriteScope.create(owner, receipt);
        writes.bindLedger(this);
        writes.activate();
    }

    private static VideoQualificationContext.Kind coreKind(Kind kind) {
        switch (kind) {
            case OPEN_CALLBACK: return VideoQualificationContext.Kind.OPEN_CALLBACK;
            case SEQUENCE: return VideoQualificationContext.Kind.SESSION_CALLBACK;
            case CONFIGURATION: return VideoQualificationContext.Kind.SESSION_CALLBACK;
            case SESSION_CLOSE: return VideoQualificationContext.Kind.SESSION_CLOSE;
            case DEVICE_CLOSE: return VideoQualificationContext.Kind.DEVICE_CLOSE;
            case RECORDER_RELEASE: return VideoQualificationContext.Kind.RECORDER_RELEASE;
            case SURFACE_RELEASE: return VideoQualificationContext.Kind.SURFACE_RELEASE;
            case ORDINARY_SURFACE_HANDOFF: return VideoQualificationContext.Kind.PREVIEW_RESTORATION;
            case POSTED_TASK: return VideoQualificationContext.Kind.POSTED_TASK;
            case RESTORATION: return VideoQualificationContext.Kind.PREVIEW_RESTORATION;
            default: throw new IllegalStateException("UNKNOWN: unsupported obligation kind");
        }
    }

    public VideoQualificationContext context() { return context; }

    public synchronized boolean active() { return !released; }
    public synchronized boolean retired() { return retired; }
    public synchronized int pendingCount() { return pending.size(); }
    public long remainingNanos() { return Math.max(0L, deadlineNanos - System.nanoTime()); }

    public synchronized Obligation expect(Kind kind, Object identity, Object device) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(identity, "identity");
        if (sealed || released || pending.containsKey(identity)) {
            throw new IllegalStateException("UNKNOWN: duplicate or closed diagnostic submission");
        }
        Obligation obligation = new Obligation(this, kind, identity, device);
        pending.put(identity, obligation);
        return obligation;
    }

    public synchronized Obligation pending(Object identity) { return pending.get(identity); }

    public synchronized Obligation expectRetiringClose(Kind kind, Object identity, Object device) {
        if (kind != Kind.DEVICE_CLOSE && kind != Kind.SESSION_CLOSE && kind != Kind.SURFACE_RELEASE
                && kind != Kind.POSTED_TASK) {
            throw new IllegalStateException("UNKNOWN: retiring admission cannot issue new native work");
        }
        if (!sealed) return expect(kind, identity, device);
        if (released || identity == null || pending.containsKey(identity)) {
            throw new IllegalStateException("UNKNOWN: retiring identity duplicate or released");
        }
        Obligation ticket = new Obligation(this, kind, identity, device, true);
        pending.put(identity, ticket);
        return ticket;
    }
    public synchronized boolean deviceWasClosed(Object identity) { return closedDevices.containsKey(identity); }
    public synchronized boolean submissionsSealed() { return sealed; }

    public synchronized void failedConfigurationSession(Object actualSession) {
        Obligation ticket = pending.get(actualSession);
        if (ticket == null || ticket.kind != Kind.SESSION_CLOSE || ticket.complete) {
            throw new IllegalStateException("UNKNOWN: failed configuration session identity absent");
        }
        ticket.failedSession = true;
    }

    public synchronized void bindResource(Obligation ticket, Object actualIdentity) {
        Objects.requireNonNull(actualIdentity, "actualIdentity");
        if (ticket == null || ticket.owner != this || ticket.complete || ticket.bound || sealed
                || pending.get(ticket.identity) != ticket || pending.containsKey(actualIdentity)) {
            throw new IllegalStateException("UNKNOWN: resource binding identity mismatch");
        }
        pending.remove(ticket.identity);
        ticket.identity = actualIdentity;
        ticket.bound = true;
        pending.put(actualIdentity, ticket);
    }

    public synchronized void completedCallback(Obligation ticket, Kind kind, Object identity) {
        if (ticket != null && ticket.owner == this && ticket.kind == kind && ticket.identity == identity
                && ticket.complete && ticket.device != null
                && ticket.closedByDevice
                && closedDevices.containsKey(ticket.device)
                && (kind == Kind.CONFIGURATION || kind == Kind.SESSION_CLOSE || kind == Kind.SEQUENCE)) {
            receipt.accept("LATE_CALLBACK_AFTER_ACTUAL_DEVICE_CLOSE kind=" + kind);
            return;
        }
        completed(ticket, kind, identity);
    }

    public void completed(Obligation obligation, Kind actualKind, Object actualIdentity) {
        synchronized (this) {
            if (obligation == null || obligation.owner != this || obligation.complete
                    || obligation.kind != actualKind || obligation.identity != actualIdentity
                    || pending.get(actualIdentity) != obligation) {
                throw new IllegalStateException("UNKNOWN: foreign, duplicate or mismatched completion");
            }
            obligation.complete = true;
            if (obligation.completion != null) context.acknowledge(obligation.completion);
            pending.remove(actualIdentity);
            receipt.accept("ACTUAL_COMPLETION kind=" + actualKind);
        }
        tryDrain();
    }

    /** A real owning-device onClosed can terminate its subordinate failed sessions/configurations. */
    public void deviceClosed(Object device) {
        ArrayList<Obligation> closed = new ArrayList<>();
        synchronized (this) {
            Obligation own = pending.get(device);
            if (own == null || own.kind != Kind.DEVICE_CLOSE || own.device != device) {
                throw new IllegalStateException("UNKNOWN: unregistered device-close acknowledgement");
            }
            for (Obligation obligation : pending.values()) {
                if (obligation.device == device && ((obligation.kind == Kind.SESSION_CLOSE
                        && obligation.failedSession)
                        || obligation.kind == Kind.CONFIGURATION || obligation.kind == Kind.SEQUENCE
                        || obligation.kind == Kind.DEVICE_CLOSE)) {
                    closed.add(obligation);
                }
            }
            for (Obligation obligation : closed) {
                obligation.complete = true;
                obligation.closedByDevice = true;
                if (obligation.completion != null) context.acknowledge(obligation.completion);
                pending.remove(obligation.identity);
            }
            closedDevices.put(device, Boolean.TRUE);
            receipt.accept("ACTUAL_DEVICE_CLOSED subordinate_camera_obligations=" + closed.size());
        }
        tryDrain();
    }

    public synchronized void beginRestoration(VideoQualificationContext.Reason reason) {
        if (released) throw new IllegalStateException("UNKNOWN: diagnostic already released");
        restoring = true;
        context.beginRestoration(reason);
        receipt.accept("RESTORING reason=" + reason + " effect=UNKNOWN");
    }

    public synchronized void restorationComplete(VideoQualificationContext.OriginalState observed) {
        if (!restoring || released) throw new IllegalStateException("UNKNOWN: invalid restoration completion");
        context.originalMemoryRestored(observed);
        restored = true;
    }

    public void sealProducers() {
        synchronized (this) {
            if (!restoring || !restored) throw new IllegalStateException("UNKNOWN: restoration not complete");
            sealed = true;
            context.closeSubmissions();
        }
        tryDrain();
    }

    public void retire(Consumer<Runnable> teardown) {
        Objects.requireNonNull(teardown, "teardown");
        VideoQualificationContext.Completion ticket;
        boolean start;
        synchronized (this) {
            if (released) throw new IllegalStateException("UNKNOWN: owner already released");
            retired = true;
            // Only owner teardown may join the retiring ledger after native producers are sealed.
            ticket = sealed ? null : context.expect(VideoQualificationContext.Kind.POSTED_TASK);
            start = teardownStarted;
            if (start) teardownPending++;
            else {
                deferredTeardown.add(teardown);
                teardownTickets.add(ticket);
            }
        }
        if (start) startTeardown(teardown, ticket);
    }

    public Executor executor(Executor delegate) {
        Objects.requireNonNull(delegate, "delegate");
        return task -> {
            Runnable tracked = prepareTask(task);
            try {
                delegate.execute(tracked);
            } catch (RuntimeException error) {
                synchronized (this) {
                    // No executor acceptance was returned; do not infer whether execution occurred.
                    receipt.accept("UNKNOWN kind=POSTED_TASK reason=SUBMISSION_ERROR");
                }
                throw error;
            }
        };
    }

    public Runnable prepareTask(Runnable task) {
        Objects.requireNonNull(task, "task");
        Object identity = new Object();
        Obligation ticket = expect(Kind.POSTED_TASK, identity, null);
        return () -> {
            try { writes.runCallback(task); }
            finally { completed(ticket, Kind.POSTED_TASK, identity); }
        };
    }

    public Runnable prepareRetiringTask(Runnable task) {
        Objects.requireNonNull(task, "task");
        Object identity = new Object();
        Obligation ticket = expectRetiringClose(Kind.POSTED_TASK, identity, null);
        return () -> {
            try { writes.runCallback(task); }
            finally { completed(ticket, Kind.POSTED_TASK, identity); }
        };
    }

    public Runnable retainedContinuation(Runnable task) {
        synchronized (this) {
            if (!sealed && !released) return prepareTask(task);
        }
        return () -> writes.runCallback(task);
    }

    public void callback(Runnable callback) { writes.runCallback(callback); }

    private void tryDrain() {
        ArrayList<Consumer<Runnable>> teardown;
        ArrayList<VideoQualificationContext.Completion> tickets;
        synchronized (this) {
            if (released || !sealed || !restored || !pending.isEmpty()) return;
            if (!teardownStarted) {
                teardownStarted = true;
                teardown = new ArrayList<>(deferredTeardown);
                tickets = new ArrayList<>(teardownTickets);
                teardownPending = teardown.size();
                deferredTeardown.clear();
                teardownTickets.clear();
            } else {
                teardown = new ArrayList<>();
                tickets = new ArrayList<>();
            }
            if (teardownPending == 0) {
                if (context.tryRelease() != VideoQualificationContext.Release.RELEASED) {
                    throw new IllegalStateException("UNKNOWN: lifetime core did not acknowledge drain");
                }
                released = true;
                writes.releaseAfterDrain();
                receipt.accept("RELEASE reason=ACTUAL_REGISTERED_DRAIN effect=UNKNOWN");
            }
        }
        for (int index = 0; index < teardown.size(); index++)
            startTeardown(teardown.get(index), tickets.get(index));
    }

    private void startTeardown(Consumer<Runnable> action, VideoQualificationContext.Completion ticket) {
        action.accept(new Runnable() {
            private boolean completed;
            @Override public void run() {
                synchronized (DiagnosticDrainOwner.this) {
                    if (completed) throw new IllegalStateException("UNKNOWN: duplicate teardown acknowledgement");
                    completed = true;
                    if (ticket != null) context.acknowledge(ticket);
                    teardownPending--;
                }
                tryDrain();
            }
        });
    }
}
