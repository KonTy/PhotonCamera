package com.particlesdevs.photoncamera.capture;

import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CaptureRequest;
import android.view.Surface;

import org.junit.Test;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

/** Actual provenance class, opaque public-SDK mocks; no target getter or framework constructor. */
public class SubjectPreviewProvenanceTest {
    private final PreviewRequestProvenance proof = new PreviewRequestProvenance();
    private final CaptureRequest.Builder builder = mock(CaptureRequest.Builder.class);
    private final CameraCaptureSession session = mock(CameraCaptureSession.class);
    private final CaptureRequest request = mock(CaptureRequest.class);
    private final Surface preview = mock(Surface.class);
    private final Surface recorder = mock(Surface.class);

    private void publish(CaptureRequest q, int sequence) {
        proof.built(builder,q);
        proof.submitted(session,builder,q,7,sequence);
    }

    private boolean qualifies(CaptureRequest q, Surface r, boolean video) {
        return proof.qualifies(session,builder,q,7,12,preview,r,video);
    }

    @Test public void acceptedSnapshotRequiresEveryIdentityAndSequenceWitness() {
        proof.begin(builder); proof.added(builder,preview); publish(request,12);
        assertTrue(qualifies(request,null,false));
        assertFalse(proof.qualifies(mock(CameraCaptureSession.class),builder,request,7,12,preview,null,false));
        assertFalse(proof.qualifies(session,mock(CaptureRequest.Builder.class),request,7,12,preview,null,false));
        assertFalse(qualifies(mock(CaptureRequest.class),null,false));
        assertFalse(proof.qualifies(session,builder,request,8,12,preview,null,false));
        assertFalse(proof.qualifies(session,builder,request,7,13,preview,null,false));
        verifyNoInteractions(builder,session,request,preview);
    }

    @Test public void replacementCannotReuseOldRequestOrRecorderMembership() {
        proof.begin(builder); proof.added(builder,preview); proof.added(builder,recorder);
        publish(request,12);
        assertTrue(qualifies(request,recorder,true));
        Surface replacement = mock(Surface.class);
        proof.removed(builder,recorder);
        proof.added(builder,replacement);
        assertFalse(qualifies(request,recorder,true));
        CaptureRequest next = mock(CaptureRequest.class);
        publish(next,12);
        assertTrue(qualifies(next,replacement,true));
        assertFalse(qualifies(next,recorder,true));
        assertFalse(qualifies(request,replacement,true));
    }

    @Test public void pendingFailedOrUnrecordedSubmissionCannotBorrowAcceptedProof() {
        proof.begin(builder); proof.added(builder,preview); publish(request,12);
        proof.beforeSubmission(); // A rejected backend call never invokes submitted().
        assertFalse(qualifies(request,null,false));
        proof.submitted(session,builder,mock(CaptureRequest.class),7,12);
        assertFalse(qualifies(request,null,false));
        publish(request,-1);
        assertFalse(qualifies(request,null,false));
        publish(request,12);
        assertTrue(qualifies(request,null,false));
        proof.invalidate();
        proof.submitted(session,builder,request,7,12);
        assertFalse(qualifies(request,null,false));
    }

    @Test public void regularVideoRequiresExactlyPreviewAndActualOwnerRecorder() {
        proof.begin(builder); proof.added(builder,recorder); publish(request,12);
        assertFalse(qualifies(request,recorder,true));
        proof.added(builder,preview); publish(request,12);
        assertTrue(qualifies(request,recorder,true));
        assertFalse(qualifies(request,preview,true));
        assertFalse(qualifies(request,null,true));
        proof.added(builder,mock(Surface.class)); publish(request,12);
        assertFalse(qualifies(request,recorder,true));
        assertTrue(qualifies(request,null,false)); // PHOTO can retain its separate RAW target.
    }

    @Test public void preconfiguredPairRequiresOnlySelectedOwnedNativeOutput() {
        proof.begin(builder);
        proof.added(builder, preview);
        publish(request, 12);
        assertTrue(proof.qualifiesIdlePair(session, builder, request, 7, 12, preview, preview, recorder));
        assertFalse(proof.qualifiesIdlePair(session, builder, request, 7, 12, recorder, preview, recorder));
        assertFalse(proof.qualifiesIdlePair(session, builder, request, 7, 13, preview, preview, recorder));
        assertFalse(proof.qualifiesIdlePair(session, builder, request, 8, 12, preview, preview, recorder));
        assertFalse(proof.qualifiesIdlePair(session, builder, request, 7, 12, preview, preview, preview));
        proof.added(builder, recorder);
        publish(request, 12);
        assertFalse(proof.qualifiesIdlePair(session, builder, request, 7, 12, preview, preview, recorder));
        proof.removed(builder, preview);
        publish(request, 12);
        assertTrue(proof.qualifiesIdlePair(session, builder, request, 7, 12, recorder, preview, recorder));
        proof.added(builder, mock(Surface.class));
        publish(request, 12);
        assertFalse(proof.qualifiesIdlePair(session, builder, request, 7, 12, recorder, preview, recorder));
    }
}
