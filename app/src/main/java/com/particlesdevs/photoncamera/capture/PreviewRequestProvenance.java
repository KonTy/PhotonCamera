package com.particlesdevs.photoncamera.capture;

import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CaptureRequest;
import android.view.Surface;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/** Source-owned target proof, never hidden CaptureRequest target inspection. Guarded by mVideoLock. */
final class PreviewRequestProvenance {
    private CaptureRequest.Builder builder;
    private final Set<Surface> targets = Collections.newSetFromMap(new IdentityHashMap<>());
    private Set<Surface> builtTargets;
    private CaptureRequest builtRequest, submittedRequest;
    private CameraCaptureSession submittedSession;
    private long revision, builtRevision, submittedRevision;
    private int submittedToken, submittedSequence;
    private boolean known;

    void invalidate() {
        builder = null; targets.clear(); builtTargets = null; builtRequest = null;
        submittedRequest = null; submittedSession = null; known = false; revision++;
    }

    void begin(CaptureRequest.Builder builder) {
        invalidate();
        this.builder = builder;
        known = builder != null;
    }

    void beforeSubmission() {
        submittedRequest = null;
        submittedSession = null;
    }

    long targetRevision() {
        return revision;
    }

    void added(CaptureRequest.Builder builder, Surface target) {
        if (!known || this.builder != builder || target == null) { invalidate(); return; }
        targets.add(target); revision++;
        builtRequest = null; builtTargets = null; beforeSubmission();
    }

    void removed(CaptureRequest.Builder builder, Surface target) {
        if (!known || this.builder != builder || target == null) { invalidate(); return; }
        targets.remove(target); revision++;
        builtRequest = null; builtTargets = null; beforeSubmission();
    }

    void built(CaptureRequest.Builder builder, CaptureRequest request) {
        if (!known || this.builder != builder || request == null) { invalidate(); return; }
        builtTargets = Collections.newSetFromMap(new IdentityHashMap<>());
        builtTargets.addAll(targets);
        builtRequest = request;
        builtRevision = revision;
    }

    void submitted(CameraCaptureSession session, CaptureRequest.Builder builder, CaptureRequest request,
                   int token, int sequence) {
        beforeSubmission();
        if (!known || this.builder != builder || request == null || request != builtRequest
                || builtTargets == null || builtRevision != revision || session == null || sequence < 0) return;
        submittedRequest = request; submittedSession = session;
        submittedRevision = revision; submittedToken = token; submittedSequence = sequence;
    }

    boolean qualifies(CameraCaptureSession session, CaptureRequest.Builder builder, CaptureRequest request,
                      int token, Integer sequence, Surface preview, Surface recorder, boolean video) {
        return known && this.builder == builder && session == submittedSession
                && request != null && request == submittedRequest && request == builtRequest
                && submittedRevision == revision && builtRevision == revision
                && token == submittedToken && sequence != null && sequence == submittedSequence
                && preview != null && builtTargets != null && builtTargets.contains(preview)
                && (recorder == null || (recorder != preview && builtTargets.contains(recorder)))
                && (!video || builtTargets.size() == (recorder == null ? 1 : 2));
    }

    boolean qualifiesIdlePair(CameraCaptureSession session, CaptureRequest.Builder builder, CaptureRequest request,
                              int token, Integer sequence, Surface active, Surface photo, Surface video) {
        return photo != null && video != null && photo != video
                && (active == photo || active == video)
                && qualifies(session, builder, request, token, sequence, active, null, false)
                && builtTargets.size() == 1;
    }
}
