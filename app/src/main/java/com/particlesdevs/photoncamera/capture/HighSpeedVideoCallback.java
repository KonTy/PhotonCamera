package com.particlesdevs.photoncamera.capture;

import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CaptureFailure;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.view.Surface;

import com.particlesdevs.photoncamera.util.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

final class HighSpeedVideoCallback extends CameraCaptureSession.CaptureCallback {
    private final CameraCaptureSession owner;
    private final CameraDevice device;
    private final List<CaptureRequest> requests;
    private final CameraCaptureSession.CaptureCallback delegate;
    private CameraCaptureSession callbackSession;
    private Integer submittedSequence;
    private final List<PendingSequence> pendingSequences = new ArrayList<>(2);
    private boolean rejectionReported;

    private static final class PendingSequence {
        final CameraCaptureSession session;
        final int id;
        final long frameNumber;
        final boolean completed;

        PendingSequence(CameraCaptureSession session, int id, long frameNumber,
                        boolean completed) {
            this.session = session;
            this.id = id;
            this.frameNumber = frameNumber;
            this.completed = completed;
        }
    }

    HighSpeedVideoCallback(CameraCaptureSession owner, List<CaptureRequest> requests,
                           CameraCaptureSession.CaptureCallback delegate) {
        this.owner = Objects.requireNonNull(owner);
        device = Objects.requireNonNull(owner.getDevice());
        this.delegate = Objects.requireNonNull(delegate);
        if (requests == null || requests.isEmpty() || requests.size() > 32
                || requests.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("Invalid high-speed callback request batch");
        }
        this.requests = new ArrayList<>(requests);
    }

    synchronized void submitted(int sequenceId) {
        if (sequenceId < 0 || submittedSequence != null) {
            throw new IllegalStateException("Invalid high-speed repeating sequence ownership");
        }
        submittedSequence = sequenceId;
        for (PendingSequence pending : new ArrayList<>(pendingSequences)) {
            pendingSequences.remove(pending);
            if (pending.id == sequenceId && pending.session == callbackSession) {
                dispatchSequence(pending);
            } else if (!rejectionReported) {
                Log.w("HighSpeedVideoCallback",
                        "Rejected foreign high-speed sequence identifier");
                rejectionReported = true;
            }
        }
    }

    private synchronized boolean accepts(CameraCaptureSession session, CaptureRequest request,
                                         boolean hasRequest) {
        boolean owned = !hasRequest;
        if (hasRequest) {
            for (CaptureRequest candidate : requests) if (candidate == request) owned = true;
        }
        boolean bound = callbackSession != null && callbackSession == session;
        if (owned && session != null && session.getDevice() == device
                && ((hasRequest && (callbackSession == null || bound))
                || (!hasRequest && bound))) {
            // Android's high-speed wrapper delegates capture callbacks to its internal session.
            callbackSession = session;
            return true;
        }
        if (!rejectionReported) {
            Log.w("HighSpeedVideoCallback", "Rejected foreign high-speed callback session or request");
            rejectionReported = true;
        }
        return false;
    }

    @Override public void onCaptureStarted(CameraCaptureSession session, CaptureRequest request,
                                            long timestamp, long frameNumber) {
        if (accepts(session, request, true))
            delegate.onCaptureStarted(owner, request, timestamp, frameNumber);
    }

    @Override public void onCaptureProgressed(CameraCaptureSession session, CaptureRequest request,
                                               CaptureResult result) {
        if (accepts(session, request, true)) delegate.onCaptureProgressed(owner, request, result);
    }

    @Override public void onCaptureCompleted(CameraCaptureSession session, CaptureRequest request,
                                              TotalCaptureResult result) {
        if (accepts(session, request, true)) delegate.onCaptureCompleted(owner, request, result);
    }

    @Override public void onCaptureFailed(CameraCaptureSession session, CaptureRequest request,
                                           CaptureFailure failure) {
        if (accepts(session, request, true)) delegate.onCaptureFailed(owner, request, failure);
    }

    @Override public void onCaptureBufferLost(CameraCaptureSession session, CaptureRequest request,
                                               Surface target, long frameNumber) {
        if (accepts(session, request, true))
            delegate.onCaptureBufferLost(owner, request, target, frameNumber);
    }

    @Override public void onCaptureSequenceCompleted(CameraCaptureSession session, int sequenceId,
                                                      long frameNumber) {
        PendingSequence pending = acceptsSequence(session, sequenceId, frameNumber, true);
        if (pending != null)
            delegate.onCaptureSequenceCompleted(owner, sequenceId, frameNumber);
    }

    @Override public void onCaptureSequenceAborted(CameraCaptureSession session, int sequenceId) {
        PendingSequence pending = acceptsSequence(session, sequenceId, -1, false);
        if (pending != null) delegate.onCaptureSequenceAborted(owner, sequenceId);
    }

    private synchronized PendingSequence acceptsSequence(CameraCaptureSession session,
                                                         int sequenceId, long frameNumber,
                                                         boolean completed) {
        boolean bound = callbackSession != null && callbackSession == session
                && session != null && session.getDevice() == device;
        if (!bound) {
            reject();
            return null;
        }
        PendingSequence pending = new PendingSequence(session, sequenceId, frameNumber, completed);
        if (submittedSequence == null) {
            pendingSequences.add(pending);
            return null;
        }
        if (sequenceId != submittedSequence) {
            reject();
            return null;
        }
        return pending;
    }

    private void dispatchSequence(PendingSequence pending) {
        if (pending.completed) {
            delegate.onCaptureSequenceCompleted(owner, pending.id, pending.frameNumber);
        } else {
            delegate.onCaptureSequenceAborted(owner, pending.id);
        }
    }

    private synchronized void reject() {
        if (!rejectionReported) {
            Log.w("HighSpeedVideoCallback",
                    "Rejected foreign high-speed callback session or request");
            rejectionReported = true;
        }
    }
}
