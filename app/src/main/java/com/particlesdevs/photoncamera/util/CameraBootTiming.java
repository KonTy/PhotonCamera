package com.particlesdevs.photoncamera.util;

import android.os.SystemClock;
import android.os.Looper;
import android.os.Process;
import android.os.Trace;

import com.particlesdevs.photoncamera.BuildConfig;

/** Optional process-local boot landmarks; owns no application or native resources. */
public final class CameraBootTiming {
    public static final int APPLICATION_BEGIN = 1;
    public static final int STORAGE_READY = 2;
    public static final int MODELS_STARTED = 3;
    public static final int SENSORS_READY = 4;
    public static final int SETTINGS_READY = 5;
    public static final int GALLERY_VISIBILITY_BEGIN = 6;
    public static final int GALLERY_VISIBILITY_END = 7;
    public static final int APPLICATION_READY = 8;
    public static final int FLOW_LIBRARY_BEGIN = 9;
    public static final int FLOW_LIBRARY_READY = 10;
    public static final int KERNEL_LIBRARY_BEGIN = 11;
    public static final int KERNEL_LIBRARY_READY = 12;
    public static final int MAIN_ACTIVITY_BEGIN = 1;
    public static final int MAIN_ACTIVITY_LAYOUT_READY = 2;
    public static final int MAIN_ACTIVITY_SETTINGS_READY = 3;
    public static final int MAIN_TRY_LOAD_BEGIN = 4;
    public static final int MAIN_STORAGE_READY = 5;
    public static final int MAIN_DEVICE_SETTINGS_READY = 6;
    public static final int MAIN_FRAGMENT_BINDING_BEGIN = 7;
    public static final int MAIN_FRAGMENT_BINDING_READY = 8;
    public static final int MAIN_FRAGMENT_MODELS_READY = 9;
    public static final int MAIN_CONTROLLER_BEGIN = 10;
    public static final int MAIN_CONTROLLER_READY = 11;
    public static final int MAIN_SETTINGS_BAR_BEGIN = 12;
    public static final int MAIN_SETTINGS_BAR_READY = 13;
    public static final int MAIN_FRAGMENT_VIEW_READY = 14;
    public static final int MAIN_RESUME_BEGIN = 15;
    public static final int MAIN_RESUME_SETTINGS_BAR_READY = 16;
    public static final int MAIN_RESUME_UI_READY = 17;
    public static final int MAIN_RESUME_SENSORS_READY = 18;
    public static final int MAIN_RESUME_WORKERS_READY = 19;
    public static final int VIEW_CREATED_BEGIN = 1;
    public static final int VIEW_INSETS_READY = 2;
    public static final int VIEW_UI_CONSTRUCTOR_BEGIN = 3;
    public static final int VIEW_SHUTTER_MORPH_READY = 4;
    public static final int VIEW_RECORD_DRAWABLE_READY = 5;
    public static final int VIEW_LISTENERS_READY = 6;
    public static final int VIEW_MODE_PICKER_READY = 7;
    public static final int VIEW_MODE_STATE_READY = 8;
    public static final int VIEW_CONTROLLERS_READY = 9;
    public static final int APPLICATION_INITIALIZATION = 101;
    public static final int CAMERA_OPEN_WORK = 102;
    public static final int CAMERA_ENUMERATION = 103;
    public static final int CAMERA_OUTPUT_SETUP = 104;
    public static final int PREVIEW_UI_TRANSFORM = 105;
    public static final int CAMERA_OPEN_CALLBACK = 106;
    public static final int SESSION_CONFIGURED_CALLBACK = 107;
    public static final int CAMERA_OPEN_API = 108;
    public static final int SESSION_CREATE_API = 109;
    public static final int FLOW_LIBRARY_LOAD = 110;
    public static final int KERNEL_LIBRARY_LOAD = 111;
    public static final int NATIVE_ENGINE_LIBRARY_LOAD = 112;

    private static int seen;
    private static int seenMain;
    private static int seenView;
    private static int boundaryCount;
    private static int lastCompletedBoundary;
    private static int lastCompletedPhase;
    private static int lastCompletedTid;
    private static final ThreadLocal<Integer> currentBoundary = new ThreadLocal<>();

    private CameraBootTiming() {}

    public static Boundary beginBoundary(int phase) {
        return beginBoundary(phase, 0);
    }

    public static Boundary beginBoundary(int phase, int owner) {
        if (!BuildConfig.CAMERA_STARTUP_TIMING) return Boundary.NONE;
        return reserveBoundary(phase, owner).start();
    }

    public static Runnable asyncBoundary(int phase, Runnable task) {
        return asyncBoundary(phase, 0, task);
    }

    public static Runnable asyncBoundary(int phase, int owner, Runnable task) {
        if (!BuildConfig.CAMERA_STARTUP_TIMING) return task;
        Boundary boundary = reserveBoundary(phase, owner);
        if (boundary == Boundary.NONE) return task;
        boundary.record(0);
        return () -> {
            try (Boundary running = boundary.start()) {
                task.run();
                running.complete();
            }
        };
    }

    private static synchronized Boundary reserveBoundary(int phase, int owner) {
        if (phase < APPLICATION_INITIALIZATION || phase > NATIVE_ENGINE_LIBRARY_LOAD) {
            throw new IllegalArgumentException("Unknown camera initialization boundary");
        }
        if (boundaryCount >= 64) return Boundary.NONE;
        Integer parent = currentBoundary.get();
        return new Boundary(++boundaryCount, phase, owner, parent == null ? 0 : parent,
                SystemClock.elapsedRealtimeNanos());
    }

    public static final class Boundary implements AutoCloseable {
        private static final Boundary NONE = new Boundary(0, 0, 0, 0, 0);
        private final int id, phase, owner, parent;
        private final long queuedNs;
        private long startedNs, startedCpuMs;
        private Integer previous;
        private boolean started, completed, closed;

        private Boundary(int id, int phase, int owner, int parent, long queuedNs) {
            this.id = id;
            this.phase = phase;
            this.owner = owner;
            this.parent = parent;
            this.queuedNs = queuedNs;
        }

        private synchronized Boundary start() {
            if (id == 0 || started || closed) return NONE;
            started = true;
            startedNs = SystemClock.elapsedRealtimeNanos();
            startedCpuMs = SystemClock.currentThreadTimeMillis();
            previous = currentBoundary.get();
            currentBoundary.set(id);
            boolean sectionOpened = false;
            boolean ready = false;
            try {
                Trace.beginSection("PhotonInit." + phase);
                sectionOpened = true;
                record(1);
                ready = true;
                return this;
            } finally {
                if (!ready) {
                    closed = true;
                    if (previous == null) currentBoundary.remove();
                    else currentBoundary.set(previous);
                    if (sectionOpened) Trace.endSection();
                }
            }
        }

        public void complete() {
            if (id != 0) completed = true;
        }

        @Override public void close() {
            if (id == 0 || closed) return;
            closed = true;
            try {
                record(completed ? 2 : 3);
            } finally {
                if (previous == null) currentBoundary.remove();
                else currentBoundary.set(previous);
                Trace.endSection();
            }
        }

        private void record(int event) {
            long now = SystemClock.elapsedRealtimeNanos();
            int tid = Process.myTid();
            Looper mainLooper = Looper.getMainLooper();
            synchronized (CameraBootTiming.class) {
                android.util.Log.i("PhotonStartup", "boundary=" + id + " boundary_phase=" + phase
                        + " boundary_event=" + event + " owner=" + owner + " parent=" + parent
                        + " ns=" + now + " queued_ns=" + queuedNs
                        + " queue_ns=" + (event == 0 ? 0 : startedNs - queuedNs)
                        + " wall_ns=" + (event < 2 ? 0 : now - startedNs)
                        + " cpu_ms=" + (event < 2 ? 0
                        : SystemClock.currentThreadTimeMillis() - startedCpuMs)
                        + " thread=" + Thread.currentThread().getId() + " tid=" + tid
                        + " main=" + (mainLooper != null && Looper.myLooper() == mainLooper ? 1 : 0)
                        + " last_boundary=" + lastCompletedBoundary
                        + " last_phase=" + lastCompletedPhase + " last_tid=" + lastCompletedTid);
                if (event == 2) {
                    lastCompletedBoundary = id;
                    lastCompletedPhase = phase;
                    lastCompletedTid = tid;
                }
            }
        }
    }

    public static synchronized void mark(int phase) {
        if (phase < APPLICATION_BEGIN || phase > KERNEL_LIBRARY_READY) {
            throw new IllegalArgumentException("Unknown camera boot phase");
        }
        if (!BuildConfig.CAMERA_STARTUP_TIMING) return;
        int bit = 1 << phase;
        if ((seen & bit) != 0) return;
        seen |= bit;
        android.util.Log.i("PhotonStartup", "boot_phase=" + phase
                + " ns=" + SystemClock.elapsedRealtimeNanos());
    }

    public static synchronized void markMain(int phase) {
        if (phase < MAIN_ACTIVITY_BEGIN || phase > MAIN_RESUME_WORKERS_READY) {
            throw new IllegalArgumentException("Unknown camera main-thread phase");
        }
        if (!BuildConfig.CAMERA_STARTUP_TIMING) return;
        int bit = 1 << phase;
        if ((seenMain & bit) != 0) return;
        seenMain |= bit;
        android.util.Log.i("PhotonStartup", "main_phase=" + phase
                + " ns=" + SystemClock.elapsedRealtimeNanos());
    }

    public static synchronized void markView(int phase) {
        if (phase < VIEW_CREATED_BEGIN || phase > VIEW_CONTROLLERS_READY) {
            throw new IllegalArgumentException("Unknown camera view phase");
        }
        if (!BuildConfig.CAMERA_STARTUP_TIMING) return;
        int bit = 1 << phase;
        if ((seenView & bit) != 0) return;
        seenView |= bit;
        android.util.Log.i("PhotonStartup", "view_phase=" + phase
                + " ns=" + SystemClock.elapsedRealtimeNanos());
    }
}
