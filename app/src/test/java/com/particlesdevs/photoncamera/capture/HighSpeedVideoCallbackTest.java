package com.particlesdevs.photoncamera.capture;

import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CaptureFailure;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.view.Surface;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Collections;

import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, application = android.app.Application.class)
public class HighSpeedVideoCallbackTest {
    @Test public void actualDelegatedSessionPreservesOwnedCallbackAndEvidenceIdentity() {
        CameraDevice device = mock(CameraDevice.class);
        CameraCaptureSession owner = session(device);
        CameraCaptureSession internal = session(device);
        CaptureRequest request = mock(CaptureRequest.class);
        CameraCaptureSession.CaptureCallback delegate = mock(CameraCaptureSession.CaptureCallback.class);
        HighSpeedVideoCallback callback = new HighSpeedVideoCallback(
                owner, Collections.singletonList(request), delegate);
        CaptureResult partial = mock(CaptureResult.class);
        TotalCaptureResult result = mock(TotalCaptureResult.class);
        CaptureFailure failure = mock(CaptureFailure.class);
        Surface surface = mock(Surface.class);
        callback.onCaptureStarted(internal, request, 10, 20);
        callback.onCaptureProgressed(internal, request, partial);
        callback.onCaptureCompleted(internal, request, result);
        callback.onCaptureFailed(internal, request, failure);
        callback.onCaptureBufferLost(internal, request, surface, 20);
        callback.submitted(3);
        callback.onCaptureSequenceCompleted(internal, 3, 20);
        callback.onCaptureSequenceAborted(internal, 3);
        verify(delegate).onCaptureStarted(owner, request, 10, 20);
        verify(delegate).onCaptureProgressed(owner, request, partial);
        verify(delegate).onCaptureCompleted(owner, request, result);
        verify(delegate).onCaptureFailed(owner, request, failure);
        verify(delegate).onCaptureBufferLost(owner, request, surface, 20);
        verify(delegate).onCaptureSequenceCompleted(owner, 3, 20);
        verify(delegate).onCaptureSequenceAborted(owner, 3);
        verifyNoMoreInteractions(delegate);
    }

    @Test public void rejectsForeignDeviceRequestAndChangedDelegatedSession() {
        CameraDevice device = mock(CameraDevice.class);
        CameraCaptureSession owner = session(device);
        CameraCaptureSession internal = session(device);
        CaptureRequest request = mock(CaptureRequest.class);
        TotalCaptureResult result = mock(TotalCaptureResult.class);
        CameraCaptureSession.CaptureCallback delegate = mock(CameraCaptureSession.CaptureCallback.class);
        HighSpeedVideoCallback callback = new HighSpeedVideoCallback(
                owner, Collections.singletonList(request), delegate);
        callback.onCaptureCompleted(session(mock(CameraDevice.class)), request, result);
        callback.onCaptureCompleted(internal, mock(CaptureRequest.class), result);
        verifyNoInteractions(delegate);
        callback.onCaptureCompleted(internal, request, result);
        callback.onCaptureCompleted(session(device), request, result);
        callback.onCaptureSequenceAborted(session(device), 4);
        verify(delegate).onCaptureCompleted(owner, request, result);
        verifyNoMoreInteractions(delegate);
    }

    @Test public void sequenceEventsCannotClaimAnUnboundSameDeviceSession() {
        CameraDevice device = mock(CameraDevice.class);
        CameraCaptureSession owner = session(device);
        CameraCaptureSession internal = session(device);
        CameraCaptureSession foreign = session(device);
        CaptureRequest request = mock(CaptureRequest.class);
        CameraCaptureSession.CaptureCallback delegate =
                mock(CameraCaptureSession.CaptureCallback.class);
        HighSpeedVideoCallback callback = new HighSpeedVideoCallback(
                owner, Collections.singletonList(request), delegate);

        callback.onCaptureSequenceCompleted(foreign, 1, 20);
        callback.onCaptureSequenceAborted(foreign, 2);
        verifyNoInteractions(delegate);

        callback.onCaptureStarted(internal, request, 10, 20);
        callback.onCaptureSequenceCompleted(foreign, 3, 20);
        verify(delegate).onCaptureStarted(owner, request, 10, 20);
        callback.submitted(4);
        callback.onCaptureSequenceCompleted(internal, 4, 20);
        verify(delegate).onCaptureSequenceCompleted(owner, 4, 20);
        verifyNoMoreInteractions(delegate);
    }

    @Test public void sequenceIdentifierCannotBeReplacedByAnotherOwnedSessionValue() {
        CameraDevice device = mock(CameraDevice.class);
        CameraCaptureSession owner = session(device);
        CameraCaptureSession internal = session(device);
        CaptureRequest request = mock(CaptureRequest.class);
        CameraCaptureSession.CaptureCallback delegate =
                mock(CameraCaptureSession.CaptureCallback.class);
        HighSpeedVideoCallback callback = new HighSpeedVideoCallback(
                owner, Collections.singletonList(request), delegate);

        callback.onCaptureStarted(internal, request, 10, 20);
        clearInvocations(delegate);
        callback.submitted(7);
        callback.onCaptureSequenceCompleted(internal, 8, 20);
        callback.onCaptureSequenceAborted(internal, 9);
        verifyNoInteractions(delegate);
    }

    @Test public void terminalCallbackArrivingBeforeReturnIsDeliveredOnlyAfterExactSequenceBinding() {
        CameraDevice device = mock(CameraDevice.class);
        CameraCaptureSession owner = session(device);
        CameraCaptureSession internal = session(device);
        CaptureRequest request = mock(CaptureRequest.class);
        CameraCaptureSession.CaptureCallback delegate =
                mock(CameraCaptureSession.CaptureCallback.class);
        HighSpeedVideoCallback callback = new HighSpeedVideoCallback(
                owner, Collections.singletonList(request), delegate);

        callback.onCaptureStarted(internal, request, 10, 20);
        callback.onCaptureSequenceCompleted(internal, 7, 20);
        verify(delegate).onCaptureStarted(owner, request, 10, 20);
        verify(delegate, never()).onCaptureSequenceCompleted(any(), anyInt(), anyLong());
        callback.submitted(7);
        verify(delegate).onCaptureSequenceCompleted(owner, 7, 20);
        verifyNoMoreInteractions(delegate);
    }

    private CameraCaptureSession session(CameraDevice device) {
        CameraCaptureSession session = mock(CameraCaptureSession.class);
        when(session.getDevice()).thenReturn(device);
        return session;
    }
}
