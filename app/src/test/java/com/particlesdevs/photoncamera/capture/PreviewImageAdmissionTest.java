package com.particlesdevs.photoncamera.capture;

import android.app.Application;
import android.app.Activity;
import android.util.Size;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;

import com.particlesdevs.photoncamera.ui.camera.views.viewfinder.GLPreview;
import com.particlesdevs.photoncamera.ui.camera.views.viewfinder.ViewfinderFrameView;
import com.particlesdevs.photoncamera.R;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.util.ReflectionHelpers;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class PreviewImageAdmissionTest {
    private CaptureController controller;
    private CameraCaptureSession session;
    private CameraDevice device;
    private CaptureRequest request;
    private TotalCaptureResult result;
    private GLPreview preview;
    private PreviewRequestProvenance provenance;
    private AtomicInteger token;

    @Before public void seedCurrentSessionAndRequest() {
        controller = mock(CaptureController.class, CALLS_REAL_METHODS);
        session = mock(CameraCaptureSession.class);
        device = mock(CameraDevice.class);
        request = mock(CaptureRequest.class);
        result = mock(TotalCaptureResult.class);
        preview = mock(GLPreview.class);
        provenance = mock(PreviewRequestProvenance.class);
        token = new AtomicInteger(7);
        ReflectionHelpers.setField(controller, "mVideoLock", new Object());
        ReflectionHelpers.setField(controller, "openToken", token);
        ReflectionHelpers.setField(controller, "isCameraResumed", true);
        ReflectionHelpers.setField(controller, "mPreviewImageChangeGeneration", 2L);
        ReflectionHelpers.setField(controller, "mPreviewImageChangeToken", 7);
        ReflectionHelpers.setField(controller, "mSubjectSessionToken", 7);
        ReflectionHelpers.setField(controller, "mCaptureSession", session);
        ReflectionHelpers.setField(controller, "mSubjectSession", session);
        ReflectionHelpers.setField(controller, "mCameraDevice", device);
        ReflectionHelpers.setField(controller, "mPreviewInputRequest", request);
        ReflectionHelpers.setField(controller, "mTextureView", preview);
        ReflectionHelpers.setField(controller, "mPreviewProvenance", provenance);
        ReflectionHelpers.setField(controller, "mRepeatingSequenceIds", new HashMap<>());
        when(session.getDevice()).thenReturn(device);
        when(preview.isPreviewImageChangePending(2L)).thenReturn(true);
        when(result.get(CaptureResult.SENSOR_TIMESTAMP)).thenReturn(100L);
        when(provenance.qualifies(any(), any(), any(), anyInt(), any(), any(), any(), anyBoolean())).thenReturn(true);
        doReturn(false).when(controller).isVideoMode();
    }

    @Test public void currentResultAloneAdmitsTimestampAndAllForeignOrRetiredJoinsAreRejected() throws Exception {
        admit(mock(CameraCaptureSession.class), request);
        admit(session, mock(CaptureRequest.class));
        token.set(8);
        admit(session, request);
        token.set(7);
        ReflectionHelpers.setField(controller, "isCameraResumed", false);
        admit(session, request);
        ReflectionHelpers.setField(controller, "isCameraResumed", true);
        ReflectionHelpers.setField(controller, "mSubjectClosing", true);
        admit(session, request);
        ReflectionHelpers.setField(controller, "mSubjectClosing", false);
        ReflectionHelpers.setField(controller, "mSubjectSessionToken", 6);
        admit(session, request);
        ReflectionHelpers.setField(controller, "mSubjectSessionToken", 7);
        when(session.getDevice()).thenReturn(mock(CameraDevice.class));
        admit(session, request);
        when(session.getDevice()).thenReturn(device);
        when(provenance.qualifies(any(), any(), any(), anyInt(), any(), any(), any(), anyBoolean())).thenReturn(false);
        admit(session, request);
        verify(preview, never()).admitPreviewImageTimestamp(anyLong(), anyLong());
        when(provenance.qualifies(any(), any(), any(), anyInt(), any(), any(), any(), anyBoolean())).thenReturn(true);
        admit(session, request);
        verify(preview).admitPreviewImageTimestamp(2L, 100L);
        verify(preview).admitCurrentPreviewImage(2L);
    }

    @Test public void absentInvalidTimestampOrAlreadyCompletedGateCannotAdmitAnImage() throws Exception {
        when(result.get(CaptureResult.SENSOR_TIMESTAMP)).thenReturn(null);
        admit(session, request);
        when(result.get(CaptureResult.SENSOR_TIMESTAMP)).thenReturn(0L);
        admit(session, request);
        when(result.get(CaptureResult.SENSOR_TIMESTAMP)).thenReturn(-1L);
        admit(session, request);
        when(preview.isPreviewImageChangePending(2L)).thenReturn(false);
        when(result.get(CaptureResult.SENSOR_TIMESTAMP)).thenReturn(100L);
        admit(session, request);
        verify(preview, never()).admitPreviewImageTimestamp(anyLong(), anyLong());
    }

    @Test public void stalePausedAspectCallbacksCannotArmAndReplacementOpenRearmsPendingSameAspect() throws Exception {
        Activity activity = mock(Activity.class);
        ViewfinderFrameView frame = new ViewfinderFrameView(RuntimeEnvironment.getApplication());
        frame.setAspectRatio(1440, 1920);
        when(activity.findViewById(R.id.viewfinder_frame)).thenReturn(frame);
        ReflectionHelpers.setField(controller, "activity", activity);
        ReflectionHelpers.setField(controller, "mPreviewSize", new Size(1920, 1440));
        ReflectionHelpers.setField(controller, "mPreviewImageChangeToken", 6);
        when(preview.beginPreviewImageChange(1440, 1920)).thenReturn(3L);
        Method apply = CaptureController.class.getDeclaredMethod("applyPreviewAspect", int.class);
        apply.setAccessible(true);
        apply.invoke(controller, 6);
        ReflectionHelpers.setField(controller, "isCameraResumed", false);
        apply.invoke(controller, 7);
        verify(preview, never()).beginPreviewImageChange(anyInt(), anyInt());
        ReflectionHelpers.setField(controller, "isCameraResumed", true);
        apply.invoke(controller, 7);
        verify(preview).beginPreviewImageChange(1440, 1920);
        apply.invoke(controller, 7);
        verify(preview, times(1)).beginPreviewImageChange(1440, 1920);
    }

    @Test public void modeChangeBlacksBeforeRestartAndCannotJoinTheRetiringOpen() throws Exception {
        Activity activity = mock(Activity.class);
        ViewfinderFrameView frame = new ViewfinderFrameView(RuntimeEnvironment.getApplication());
        frame.setAspectRatio(1440, 1920);
        when(activity.findViewById(R.id.viewfinder_frame)).thenReturn(frame);
        ReflectionHelpers.setField(controller, "activity", activity);
        ReflectionHelpers.setField(controller, "mPreviewSize", new Size(2560, 1440));
        when(preview.beginPreviewImageChange()).thenReturn(3L);
        when(preview.beginPreviewImageChange(1440, 2560)).thenReturn(4L);
        controller.beginPreviewModeChange();
        admit(session, request);
        verify(preview, never()).admitPreviewImageTimestamp(anyLong(), anyLong());
        Method apply = CaptureController.class.getDeclaredMethod("applyPreviewAspect", int.class);
        apply.setAccessible(true);
        apply.invoke(controller, 7);
        verify(preview, times(1)).beginPreviewImageChange();
        org.junit.Assert.assertEquals(1920, frame.getRatioHeight());
        token.set(8);
        apply.invoke(controller, 8);
        verify(preview).beginPreviewImageChange(1440, 2560);
        org.junit.Assert.assertEquals(2560, frame.getRatioHeight());
        admit(session, request);
        verify(preview, never()).admitPreviewImageTimestamp(anyLong(), anyLong());
        ReflectionHelpers.setField(controller, "mSubjectSessionToken", 8);
        when(preview.isPreviewImageChangePending(4L)).thenReturn(true);
        admit(session, request);
        verify(preview).admitPreviewImageTimestamp(4L, 100L);
    }

    private void admit(CameraCaptureSession owner, CaptureRequest input) throws Exception {
        Method method = CaptureController.class.getDeclaredMethod("admitPreviewImageResult",
                CameraCaptureSession.class, CaptureRequest.class, TotalCaptureResult.class);
        method.setAccessible(true);
        method.invoke(controller, owner, input, result);
    }
}
