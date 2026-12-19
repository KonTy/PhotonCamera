package com.particlesdevs.photoncamera.util;

import android.hardware.camera2.CaptureRequest;

import com.particlesdevs.photoncamera.BuildConfig;

import java.lang.ref.WeakReference;

/** Diagnostic-only provenance; never owns a camera/session or strongly retains a request. */
public final class CameraRequestTiming {
    public static final int UNKNOWN = 0;
    public static final int OUTPUT_SETUP = 1;
    public static final int CHARACTERISTICS_UI = 2;
    public static final int INITIAL_MANUAL_UI = 3;
    public static final int NON_INITIAL_MANUAL_RESET = 4;
    public static final int CONFIGURED_PREVIEW = 5;
    public static final int SUBJECT_RESULT = 6;

    public static final int UI_BEGIN = 1;
    public static final int UI_END = 2;
    public static final int MANUAL_BEGIN = 3;
    public static final int MANUAL_END = 4;
    public static final int MODEL_RESET = 5;
    public static final int UNLOCK_ENTER = 6;
    public static final int UNLOCK_APPLIED = 7;
    public static final int BUILT = 8;
    public static final int PUBLISHED = 9;
    public static final int SUBMITTED = 10;
    public static final int RESULT_BEFORE_SUBJECT = 11;
    public static final int RESULT_AFTER_SUBJECT = 12;
    public static final int ONE_SHOT = 13;
    public static final int RESULT_ENTER = 14;

    public static final class Origin {
        public final int reason, open;
        public final long run;

        private Origin(int reason, long run, int open) {
            this.reason = reason;
            this.run = run;
            this.open = open;
        }
    }

    public static final class Scope implements AutoCloseable {
        public static final Scope NONE = new Scope(null, null);
        private final ThreadLocal<Origin> owner;
        private final Origin previous;
        private boolean closed;

        private Scope(ThreadLocal<Origin> owner, Origin previous) {
            this.owner = owner;
            this.previous = previous;
        }

        @Override public void close() {
            if (owner == null || closed) return;
            closed = true;
            if (previous == null) owner.remove();
            else owner.set(previous);
        }
    }

    private static final class Entry {
        final WeakReference<CaptureRequest> request;
        final int revision;
        final Origin origin;
        Entry(CaptureRequest request, int revision, Origin origin) {
            this.request = new WeakReference<>(request);
            this.revision = revision;
            this.origin = origin;
        }
    }

    private final ThreadLocal<Origin> origin = new ThreadLocal<>();
    private final Entry[] recent = new Entry[8];
    private int nextRevision;

    public Origin origin() {
        return BuildConfig.CAMERA_STARTUP_TIMING ? origin.get() : null;
    }

    public Scope scope(int reason, long run, int open) {
        if (!BuildConfig.CAMERA_STARTUP_TIMING) return Scope.NONE;
        Origin previous = origin.get();
        origin.set(new Origin(reason, run, open));
        return new Scope(origin, previous);
    }

    public synchronized int register(CaptureRequest request) {
        if (!BuildConfig.CAMERA_STARTUP_TIMING || request == null) return 0;
        int existing = revision(request);
        if (existing != 0) return existing;
        int revision = ++nextRevision;
        recent[(revision - 1) % recent.length] = new Entry(request, revision, origin());
        return revision;
    }

    public synchronized int revision(CaptureRequest request) {
        if (!BuildConfig.CAMERA_STARTUP_TIMING || request == null) return 0;
        for (Entry entry : recent) {
            if (entry != null && entry.request.get() == request) return entry.revision;
        }
        return 0;
    }

    public synchronized Origin originFor(CaptureRequest request) {
        if (!BuildConfig.CAMERA_STARTUP_TIMING || request == null) return null;
        for (Entry entry : recent) {
            if (entry != null && entry.request.get() == request) return entry.origin;
        }
        return null;
    }
}
