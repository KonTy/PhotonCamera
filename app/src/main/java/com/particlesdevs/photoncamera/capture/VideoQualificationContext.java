package com.particlesdevs.photoncamera.capture;

import com.particlesdevs.photoncamera.api.CameraMode;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Objects;
import java.util.Set;

/**
 * Lifetime core for a parent-staged ordinary VIDEO2 attempt. Callers must bind
 * every actual resource/task; this class does not dispatch or close cameras.
 */
public final class VideoQualificationContext {
    public enum Phase { SETUP, RECORDING, RESTORING, RELEASED }
    public enum Reason { STOP, ABORT, PAUSE, DESTROY, TIMEOUT }
    public enum Kind { OPEN_CALLBACK, DEVICE_CLOSE, SESSION_CALLBACK, SESSION_CLOSE,
        RECORDER_RELEASE, SURFACE_RELEASE, POSTED_TASK, PREVIEW_RESTORATION }
    public enum Release {
        HELD_NOT_RESTORING, HELD_MEMORY_NOT_RESTORED, HELD_PRODUCERS_OPEN,
        HELD_ASYNC_PENDING, RELEASED, ALREADY_RELEASED
    }

    public static final class OriginalState {
        public final CameraMode mode;
        public final String cameraId;
        public final String logicalId;
        public final String physicalId;
        public final int sessionType;

        public OriginalState(CameraMode mode, String cameraId, String logicalId,
                             String physicalId, int sessionType) {
            this.mode = Objects.requireNonNull(mode, "mode");
            this.cameraId = Objects.requireNonNull(cameraId, "cameraId");
            this.logicalId = Objects.requireNonNull(logicalId, "logicalId");
            this.physicalId = Objects.requireNonNull(physicalId, "physicalId");
            this.sessionType = sessionType;
        }

        private boolean matches(OriginalState other) {
            return other != null && mode == other.mode && cameraId.equals(other.cameraId)
                    && logicalId.equals(other.logicalId) && physicalId.equals(other.physicalId)
                    && sessionType == other.sessionType;
        }
    }

    public static final class Completion {
        public final Kind kind;
        private final VideoQualificationContext context;

        private Completion(VideoQualificationContext context, Kind kind) {
            this.context = context;
            this.kind = kind;
        }
    }

    private final Object owner;
    private final OriginalState original;
    private final Set<Completion> pending =
            Collections.newSetFromMap(new IdentityHashMap<>());
    private Phase phase = Phase.SETUP;
    private Reason reason;
    private Object attempt;
    private Object device;
    private int generation;
    private int openToken;
    private boolean memoryRestored;
    private boolean submissionsClosed;

    public VideoQualificationContext(Object owner, OriginalState original) {
        this.owner = Objects.requireNonNull(owner, "owner");
        this.original = Objects.requireNonNull(original, "original");
        if (original.mode != CameraMode.VIDEO || !"2".equals(original.cameraId)
                || !"2".equals(original.logicalId) || !"2".equals(original.physicalId)
                || original.sessionType != 0) {
            throw new IllegalStateException("Parent-staged ordinary regular VIDEO2 is required");
        }
    }

    public synchronized Phase phase() { return phase; }
    public synchronized Reason reason() { return reason; }
    public OriginalState originalState() { return original; }
    public synchronized int pendingCompletions() { return pending.size(); }
    public synchronized boolean blocksCompetingSetupOrUi() { return phase != Phase.RELEASED; }
    public synchronized boolean suppressesPersistence() { return phase != Phase.RELEASED; }

    public static boolean mayPersist(VideoQualificationContext context) {
        return context == null || !context.suppressesPersistence();
    }

    public synchronized void bindAttempt(Object owner, Object attempt, Object device,
                                         int generation, int openToken, CameraMode actualMode,
                                         String actualDeviceId) {
        if (owner != this.owner || phase != Phase.SETUP || submissionsClosed
                || actualMode != CameraMode.VIDEO || !"2".equals(actualDeviceId)) {
            throw new IllegalStateException("Diagnostic attempt binding rejected");
        }
        this.attempt = Objects.requireNonNull(attempt, "attempt");
        this.device = Objects.requireNonNull(device, "device");
        this.generation = generation;
        this.openToken = openToken;
        phase = Phase.RECORDING;
    }

    public synchronized boolean ownsAttempt(Object owner, Object attempt, Object device,
                                            int generation, int openToken) {
        return phase == Phase.RECORDING && this.owner == owner
                && this.attempt == attempt && this.device == device
                && this.generation == generation && this.openToken == openToken;
    }

    /** Register before submission; acknowledge only the matching real completion. */
    public synchronized Completion expect(Kind kind) {
        if (submissionsClosed || phase == Phase.RELEASED) {
            throw new IllegalStateException("Diagnostic submissions are closed");
        }
        Completion completion = new Completion(this, Objects.requireNonNull(kind, "kind"));
        pending.add(completion);
        return completion;
    }

    public synchronized void acknowledge(Completion completion) {
        if (completion == null || completion.context != this || !pending.remove(completion)) {
            throw new IllegalStateException("Unknown, foreign or duplicate diagnostic completion");
        }
    }

    public synchronized void beginRestoration(Reason reason) {
        Objects.requireNonNull(reason, "reason");
        if (phase == Phase.RELEASED) throw new IllegalStateException("Diagnostic context released");
        if (phase != Phase.RESTORING) {
            this.reason = reason;
            phase = Phase.RESTORING;
            attempt = null;
            device = null;
        }
    }

    public synchronized void originalMemoryRestored(OriginalState observed) {
        if (phase != Phase.RESTORING || !original.matches(observed)) {
            throw new IllegalStateException("Original diagnostic mode/route/session not restored");
        }
        memoryRestored = true;
    }

    /** The caller must seal every producer, including delayed restoration work. */
    public synchronized void closeSubmissions() {
        if (phase != Phase.RESTORING) {
            throw new IllegalStateException("Cannot close producers before restoration");
        }
        submissionsClosed = true;
    }

    public synchronized Release tryRelease() {
        if (phase == Phase.RELEASED) return Release.ALREADY_RELEASED;
        if (phase != Phase.RESTORING) return Release.HELD_NOT_RESTORING;
        if (!memoryRestored) return Release.HELD_MEMORY_NOT_RESTORED;
        if (!submissionsClosed) return Release.HELD_PRODUCERS_OPEN;
        if (!pending.isEmpty()) return Release.HELD_ASYNC_PENDING;
        phase = Phase.RELEASED;
        return Release.RELEASED;
    }
}
