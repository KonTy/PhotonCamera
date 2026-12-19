package com.particlesdevs.photoncamera.manual;

import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CameraCharacteristics;

import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.circularbarlib.control.ManualParamModel;
import com.particlesdevs.photoncamera.control.TouchFocus;

import org.junit.Test;
import org.mockito.InOrder;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.junit.Assert.*;

public class ParamFocusTest {
    @Test public void fnAutoSelectionUpdatesActualManualModelAndRequestWithoutResettingExposureOrIso() {
        CaptureController controller = mock(CaptureController.class);
        CaptureRequest.Builder builder = mock(CaptureRequest.Builder.class);
        controller.mPreviewRequestBuilder = builder;
        when(builder.get(any())).thenReturn(CaptureRequest.CONTROL_AF_MODE_OFF);
        when(controller.getPreferredAfMode()).thenReturn(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO);
        CameraCharacteristics previous = CaptureController.mCameraCharacteristics;
        CameraCharacteristics characteristics = mock(CameraCharacteristics.class);
        when(characteristics.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE)).thenReturn(4f);
        CaptureController.mCameraCharacteristics = characteristics;
        try {
            ManualParamModel model = new ManualParamModel();
            model.setCurrentISOValue(400);
            model.setCurrentExposureValue(5_000_000);
            ParamController params = new ParamController(controller);
            model.addObserver(params);
            model.setCurrentFocusValue(2d);
            assertEquals(2f, params.FOCUS, 0);
            clearInvocations(controller, builder);
            params.selectAutoFocusMode();
            assertEquals(ManualParamModel.FOCUS_AUTO, model.getCurrentFocusValue(), 0);
            assertEquals((float) ManualParamModel.FOCUS_AUTO, params.FOCUS, 0);
            assertEquals(400d, model.getCurrentISOValue(), 0);
            assertEquals(5_000_000d, model.getCurrentExposureValue(), 0);
            verify(builder).set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO);
            verify(controller).rebuildPreviewBuilder();
        } finally {
            CaptureController.mCameraCharacteristics = previous;
        }
    }

    @Test public void returningToAutoHandsOffTapOwnershipAndAcquiresAfterRepeating() {
        CaptureController controller = mock(CaptureController.class);
        CaptureRequest.Builder builder = mock(CaptureRequest.Builder.class);
        TouchFocus touch = mock(TouchFocus.class);
        controller.mPreviewRequestBuilder = builder;
        controller.mTouchFocus = touch;
        when(controller.getPreferredAfMode()).thenReturn(CaptureRequest.CONTROL_AF_MODE_AUTO);
        when(builder.get(any())).thenReturn(CaptureRequest.CONTROL_AF_MODE_OFF);
        ParamController params = new ParamController(controller);
        params.setFocus((float) ManualParamModel.FOCUS_AUTO);
        InOrder order = inOrder(touch, builder, controller);
        order.verify(touch).clearFocusOwnership();
        order.verify(builder).set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO);
        order.verify(controller).rebuildPreviewBuilder();
        order.verify(controller).startPreviewAutoFocus();
        clearInvocations(controller);
        when(builder.get(any())).thenReturn(CaptureRequest.CONTROL_AF_MODE_AUTO);
        params.setFocus((float) ManualParamModel.FOCUS_AUTO);
        verify(controller, never()).startPreviewAutoFocus();
    }
}
