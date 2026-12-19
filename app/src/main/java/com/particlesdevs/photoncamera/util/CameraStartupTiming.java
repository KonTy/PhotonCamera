package com.particlesdevs.photoncamera.util;

import android.os.SystemClock;

import com.particlesdevs.photoncamera.BuildConfig;

import java.util.concurrent.atomic.AtomicLong;

/** Optional numeric milestones; owns no Activity, camera, surface or worker. */
public final class CameraStartupTiming {
    public static final int RESUME = 1;
    public static final int TEXTURE_AVAILABLE = 2;
    public static final int GL_PROGRAMS_READY = 3;
    public static final int OUTPUTS_BEGIN = 4;
    public static final int OUTPUTS_READY = 5;
    public static final int OPEN_ISSUED = 6;
    public static final int OPENED = 7;
    public static final int REPEATING_RESULT = 8;
    public static final int TEXTURE_ACQUIRED = 9;
    public static final int SHARP_DRAW_SUBMITTED = 10;
    public static final int SHUTTER_PREREQUISITES = 11;
    public static final int PAUSE = 12;
    public static final int VIDEO_START_PREREQUISITES = 13;
    public static final int CAMERA_ENUMERATION_BEGIN = 14;
    public static final int SESSION_REQUEST_BEGIN = 15;
    public static final int SESSION_CONFIGURED = 16;

    private static final AtomicLong NEXT_RUN = new AtomicLong();
    private long run;
    private int seen;
    private boolean active;
    private int guardCount;
    private int lastGuardMask, lastGuardState, lastGuardMode;
    private int requestCount;
    private int still3aCount;
    private String lastEnterResultTrace, lastBeforeResultTrace, lastAfterResultTrace;

    public synchronized void begin() {
        if (!BuildConfig.CAMERA_STARTUP_TIMING) return;
        run = NEXT_RUN.incrementAndGet();
        seen = 0;
        guardCount = 0;
        requestCount = 0;
        still3aCount = 0;
        lastEnterResultTrace = lastBeforeResultTrace = lastAfterResultTrace = null;
        active = true;
        mark(RESUME);
    }

    public synchronized void mark(int phase) {
        mark(run, phase);
    }

    public synchronized long currentRun() {
        return BuildConfig.CAMERA_STARTUP_TIMING && active ? run : 0;
    }

    public synchronized void mark(long expectedRun, int phase) {
        if (!BuildConfig.CAMERA_STARTUP_TIMING || !active) return;
        if (expectedRun == 0 || expectedRun != run) return;
        int bit = 1 << phase;
        if ((seen & bit) != 0) return;
        seen |= bit;
        android.util.Log.i("PhotonStartup", "run=" + run + " phase=" + phase
                + " ns=" + SystemClock.elapsedRealtimeNanos());
    }

    public synchronized void end() {
        if (!BuildConfig.CAMERA_STARTUP_TIMING) return;
        mark(PAUSE);
        active = false;
    }

    public synchronized void recordGuard(long expectedRun, int mask, int state, int mode) {
        if (!BuildConfig.CAMERA_STARTUP_TIMING || !active || expectedRun == 0 || expectedRun != run) return;
        if (guardCount != 0 && mask == lastGuardMask && state == lastGuardState && mode == lastGuardMode) return;
        if (guardCount >= 8) return;
        lastGuardMask = mask;
        lastGuardState = state;
        lastGuardMode = mode;
        android.util.Log.i("PhotonStartup", "run=" + run + " guard=" + (++guardCount)
                + " mask=" + mask + " state=" + state + " mode=" + mode
                + " ns=" + SystemClock.elapsedRealtimeNanos());
    }

    public record Still3a(long run, int callbackId, int callbackSequence,
                          long callbackFrame, int afState, int aeState, long waitMs,
                          int callbackRevision, int callbackRequest, int gate,
                          int callbackState, int mode, int openToken) {}

    public synchronized boolean recordStill3a(long expectedRun, String event, Still3a trace,
                                              int eventSession, int eventRequest,
                                              int submittedSequence, int observedSequence,
                                              int eventState) {
        if (!BuildConfig.CAMERA_STARTUP_TIMING || !active || expectedRun == 0
                || expectedRun != run || trace == null || event == null
                || still3aCount >= 32) return false;
        long boundedWaitMs = trace.waitMs() < 0 ? -1 : Math.min(trace.waitMs(), 60_000L);
        android.util.Log.i("PhotonStartup", "run=" + run
                + " still3a=" + (++still3aCount) + " event=" + event
                + " callback_id=" + trace.callbackId()
                + " callback_sequence=" + trace.callbackSequence()
                + " callback_frame=" + trace.callbackFrame()
                + " af=" + trace.afState() + " ae=" + trace.aeState()
                + " wait_ms=" + boundedWaitMs
                + " callback_revision=" + trace.callbackRevision()
                + " callback_request=" + trace.callbackRequest()
                + " event_session=" + eventSession
                + " event_request=" + eventRequest
                + " submitted_sequence=" + submittedSequence
                + " observed_sequence=" + observedSequence
                + " gate=" + trace.gate() + " callback_state=" + trace.callbackState()
                + " event_state=" + eventState + " mode=" + trace.mode()
                + " open=" + trace.openToken()
                + " ns=" + SystemClock.elapsedRealtimeNanos());
        return true;
    }

    public synchronized void recordRequest(long expectedRun, int event, int reason, long sourceRun,
                                           int sourceOpen, int activeOpen, int revision, int currentRevision,
                                           int sequence, int latestSequence, int gate, int state) {
        if (!BuildConfig.CAMERA_STARTUP_TIMING || !active || expectedRun == 0 || expectedRun != run) return;
        if (requestCount >= 64) return;
        String values = " event=" + event + " reason=" + reason + " source_run=" + sourceRun
                + " source_open=" + sourceOpen + " active_open=" + activeOpen
                + " revision=" + revision + " current_revision=" + currentRevision
                + " sequence=" + sequence + " latest_sequence=" + latestSequence
                + " gate=" + gate + " state=" + state;
        if (event == CameraRequestTiming.RESULT_ENTER) {
            if (values.equals(lastEnterResultTrace)) return;
            lastEnterResultTrace = values;
        } else if (event == CameraRequestTiming.RESULT_BEFORE_SUBJECT) {
            if (values.equals(lastBeforeResultTrace)) return;
            lastBeforeResultTrace = values;
        } else if (event == CameraRequestTiming.RESULT_AFTER_SUBJECT) {
            if (values.equals(lastAfterResultTrace)) return;
            lastAfterResultTrace = values;
        }
        android.util.Log.i("PhotonStartup", "run=" + run + " request=" + (++requestCount)
                + values + " ns=" + SystemClock.elapsedRealtimeNanos());
    }
}
