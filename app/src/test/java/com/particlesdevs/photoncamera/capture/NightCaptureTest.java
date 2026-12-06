package com.particlesdevs.photoncamera.capture;

import android.app.Activity;
import android.graphics.ImageFormat;
import android.hardware.camera2.*;
import android.media.ImageReader;
import android.util.Rational;
import android.view.Display;
import android.view.Surface;
import android.view.WindowManager;

import com.particlesdevs.photoncamera.api.*;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.control.Gravity;
import com.particlesdevs.photoncamera.control.Gyro;
import com.particlesdevs.photoncamera.manual.ParamController;
import com.particlesdevs.photoncamera.processing.ImageSaver;
import com.particlesdevs.photoncamera.processing.SaverImplementation;
import com.particlesdevs.photoncamera.processing.parameters.*;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.settings.SensorConfigInjector;
import com.particlesdevs.photoncamera.ui.camera.views.viewfinder.GLPreview;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class NightCaptureTest {
    private final List<AutoCloseable> mocks = new ArrayList<>();
    private CaptureController controller;
    private CameraCaptureSession session;
    private CameraDevice device;
    private CameraEventsListener events;
    private CaptureRequest.Builder builder;
    private Settings settings;
    private MockedConstruction<ImageSaver> savers;
    private CameraCaptureSession.CaptureCallback callback;
    private List<CaptureRequest> requests;
    private Object tag;

    private <T extends AutoCloseable> T own(T mock) {
        mocks.add(mock);
        return mock;
    }

    private static void set(Object object, String name, Object value) throws Exception {
        Field field = CaptureController.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(object, value);
    }

    private static Object get(Object object, String name) throws Exception {
        Field field = CaptureController.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(object);
    }

    @Before public void setup() throws Exception {
        settings = mock(Settings.class);
        settings.selectedMode = CameraMode.NIGHT;
        settings.frameCount = 4;
        MockedStatic<PhotonCamera> app = own(mockStatic(PhotonCamera.class));
        app.when(PhotonCamera::getSettings).thenReturn(settings);
        app.when(() -> PhotonCamera.getInstance(any())).thenReturn(mock(PhotonCamera.class));
        app.when(PhotonCamera::getGyro).thenReturn(mock(Gyro.class));
        app.when(PhotonCamera::getGravity).thenReturn(mock(Gravity.class));
        MockedStatic<PreferenceKeys> prefs = own(mockStatic(PreferenceKeys.class));
        prefs.when(PreferenceKeys::getAfMode).thenReturn(CaptureRequest.CONTROL_AF_MODE_AUTO);
        prefs.when(() -> PreferenceKeys.getPref(PreferenceKeys.Key.KEY_NIGHT_RETAINED_AREA)).thenReturn("75");
        own(mockConstruction(CameraManager2.class, (manager, context) ->
                when(manager.getCameraIdList()).thenReturn(new String[0])));
        own(mockStatic(SensorConfigInjector.class));
        own(mockStatic(Camera2ApiAutoFix.class));
        own(mockStatic(VendorTagUtils.class));
        MockedStatic<FrameNumberSelector> frames = own(mockStatic(FrameNumberSelector.class));
        frames.when(FrameNumberSelector::getFrames).thenAnswer(call -> settings.frameCount);
        MockedStatic<IsoExpoSelector> exposure = own(mockStatic(IsoExpoSelector.class));
        exposure.when(() -> IsoExpoSelector.GenerateExpoPair(eq(-1), any()))
                .thenReturn(new IsoExpoSelector.ExpoPair(10_000_000L, 1, 100_000_000L, 100, 100, 100, 100));
        savers = own(mockConstruction(ImageSaver.class));
        events = mock(CameraEventsListener.class);
        controller = new CaptureController(mock(Activity.class), mock(ExecutorService.class), events);
        ParamController parameters = (ParamController) get(controller, "paramController");
        parameters.SHUTTER = -1;
        parameters.ISO = -1;
        parameters.FOCUS = -1;
        controller.mPreviewTemp = new Rational[3];
        controller.mPreviewRequestBuilder = mock(CaptureRequest.Builder.class);
        when(controller.mPreviewRequestBuilder.get(any())).thenReturn(CaptureRequest.CONTROL_AF_MODE_AUTO);
        device = mock(CameraDevice.class);
        controller.mCameraDevice = device;
        session = mock(CameraCaptureSession.class);
        when(session.getDevice()).thenReturn(device);
        set(controller, "mCaptureSession", session);
        controller.mImageReaderRaw = mock(ImageReader.class);
        when(controller.mImageReaderRaw.getImageFormat()).thenReturn(ImageFormat.RAW_SENSOR);
        CaptureController.mCameraCharacteristics = mock(CameraCharacteristics.class);
        // Local Android keys are null: AE active-array/max-regions, facing, then focus range.
        doReturn(null, null, CameraCharacteristics.LENS_FACING_BACK, null)
                .when(CaptureController.mCameraCharacteristics).get(any());
        builder = mock(CaptureRequest.Builder.class);
        when(device.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE)).thenReturn(builder);
        doAnswer(call -> { tag = call.getArgument(0); return null; }).when(builder).setTag(any());
        when(builder.build()).thenAnswer(call -> {
            CaptureRequest request = mock(CaptureRequest.class);
            when(request.getTag()).thenReturn(tag);
            return request;
        });
        doAnswer(call -> {
            requests = new ArrayList<>(call.getArgument(0));
            callback = call.getArgument(1);
            return 1;
        }).when(session).captureBurst(anyList(), any(), any());
        CaptureController.burst = false;
        CaptureController.isProcessing = false;
        SaverImplementation.IMAGE_BUFFER.clear();
    }

    private void capture() throws Exception {
        Method method = CaptureController.class.getDeclaredMethod("captureStillPicture");
        method.setAccessible(true);
        method.invoke(controller);
    }

    private TotalCaptureResult result(CaptureRequest request) {
        TotalCaptureResult result = mock(TotalCaptureResult.class);
        when(result.getRequest()).thenReturn(request);
        when(result.getFrameNumber()).thenReturn(1L);
        // Callback's legacy scalar reads: timestamp, ISO, exposure.
        doReturn(1000L, 100, 10_000_000L).when(result).get(any());
        return result;
    }

    @After public void teardown() throws Exception {
        SaverImplementation.IMAGE_BUFFER.clear();
        CaptureController.mCameraCharacteristics = null;
        CaptureController.burst = false;
        CaptureController.isProcessing = false;
        for (int i = mocks.size() - 1; i >= 0; i--) mocks.get(i).close();
    }

    @Test public void gateRequiresEveryNightPrerequisiteWithoutManualLog() {
        assertTrue(CaptureController.handheldNightEligible(CameraMode.NIGHT, 4, false,
                ImageFormat.RAW_SENSOR, false, false, -1, -1, CameraCharacteristics.LENS_FACING_BACK));
        assertFalse(CaptureController.handheldNightEligible(CameraMode.PHOTO, 4, false,
                ImageFormat.RAW_SENSOR, false, false, -1, -1, 1));
        for (int i = 0; i < 10; i++) {
            if (i == 2) continue;
            assertFalse("gate " + i, CaptureController.handheldNightEligible(
                    i == 0 ? CameraMode.UNLIMITED : CameraMode.NIGHT, i == 1 ? 1 : 4, i == 2 ? false : true,
                    i == 3 ? ImageFormat.RAW10 : ImageFormat.RAW_SENSOR, i == 4, i == 5,
                    i == 6 ? 0 : -1, i == 7 ? 0 : -1,
                    i == 8 ? null : i == 9 ? CameraCharacteristics.LENS_FACING_FRONT : 1));
        }
    }

    @Test public void tripodNightStillUsesNightStream() {
        assertTrue(CaptureController.handheldNightEligible(CameraMode.NIGHT, 20, true,
                ImageFormat.RAW_SENSOR, false, false, -1, -1, CameraCharacteristics.LENS_FACING_BACK));
    }

    @Test public void tripodChipShowsRealLongStack() {
        var h = com.particlesdevs.photoncamera.processing.parameters.NightHandheldPolicy.Preset.MAX;
        assertEquals("Tripod up to 1 s x20", com.particlesdevs.photoncamera.processing.parameters.NightHandheldPolicy.chipLabel(h, true, true, 20));
        assertEquals("Max 1/25 s x60", com.particlesdevs.photoncamera.processing.parameters.NightHandheldPolicy.chipLabel(h, false, true, 20));
        assertEquals("Max 1/25 s x60", com.particlesdevs.photoncamera.processing.parameters.NightHandheldPolicy.chipLabel(h, true, false, 20));
    }

    @Test public void cleanCallbackDeliversOnlyToItsShotSaverAndSnapshotsOnePolicy() throws Exception {
        capture();
        assertNotNull(callback);
        ImageSaver saver = savers.constructed().get(0);
        NightStackPolicy policy = (NightStackPolicy) requests.get(0).getTag();
        assertTrue(policy.enabled());
        assertEquals(75, policy.minimumPercent(), 0);
        verify(saver).setNightPolicy(same(policy));
        for (CaptureRequest request : requests) assertSame(policy, request.getTag());
        CaptureRequest request = requests.get(0);
        TotalCaptureResult result = result(request);
        callback.onCaptureCompleted(session, request, result);
        verify(saver).nightCaptureResult(request, result);
        CaptureRequest foreign = mock(CaptureRequest.class);
        callback.onCaptureCompleted(session, foreign, result(foreign));
        verify(saver, times(1)).nightCaptureResult(any(), any());
        controller.mImageSaver = mock(ImageSaver.class);
        callback.onCaptureCompleted(session, request, result(request));
        verify(saver, times(1)).nightCaptureResult(any(), any());
        verify(controller.mImageSaver, never()).nightCaptureResult(any(), any());
    }

    @Test public void staleDeviceSessionGenerationAndCallbackCannotAssociateResults() throws Exception {
        capture();
        ImageSaver saver = savers.constructed().get(0);
        CaptureRequest request = requests.get(0);
        callback.onCaptureCompleted(mock(CameraCaptureSession.class), request, result(request));
        controller.mCameraDevice = mock(CameraDevice.class);
        callback.onCaptureCompleted(session, request, result(request));
        controller.mCameraDevice = device;
        AtomicInteger token = (AtomicInteger) get(controller, "openToken");
        token.incrementAndGet();
        callback.onCaptureCompleted(session, request, result(request));
        token.decrementAndGet();
        set(controller, "CaptureCallback", mock(CameraCaptureSession.CaptureCallback.class));
        callback.onCaptureCompleted(session, request, result(request));
        verify(saver, never()).nightCaptureResult(any(), any());
    }

    @Test public void failedShotRejectsLateResultsAndReportsError() throws Exception {
        capture();
        ImageSaver saver = savers.constructed().get(0);
        CaptureRequest request = requests.get(0);
        CaptureFailure failure = mock(CaptureFailure.class);
        controller.mPreviewRequestBuilder = null;
        callback.onCaptureFailed(session, request, failure);
        callback.onCaptureCompleted(session, request, result(request));
        verify(saver).abortNightCapture();
        verify(saver, never()).nightCaptureResult(any(), any());
        verify(events).onProcessingError(contains("Night frame failed"));
    }

    @Test public void oversizedBurstIsRejectedBeforeSaverOrSubmission() throws Exception {
        settings.frameCount = 65;
        capture();
        assertNull(callback);
        assertTrue(savers.constructed().isEmpty());
        verify(session, never()).captureBurst(anyList(), any(), any());
        verify(events).onProcessingError(contains("at most 64"));
    }

    @Test public void invalidActualResultFailsShotWithoutDeliveringLegacyResult() throws Exception {
        capture();
        ImageSaver saver = savers.constructed().get(0);
        doThrow(new IllegalArgumentException("missing actual exposure"))
                .when(saver).nightCaptureResult(any(), any());
        controller.mPreviewRequestBuilder = null;
        CaptureRequest request = requests.get(0);
        callback.onCaptureCompleted(session, request, result(request));
        verify(saver).abortNightCapture();
        verify(events).onProcessingError(contains("Night metadata rejected"));
        verify(events, never()).onFrameCaptureCompleted(any());
    }

    @Test public void pendingShotCannotBeReplacedByAnotherStillRequest() throws Exception {
        capture();
        when(savers.constructed().get(0).hasPendingNightCapture()).thenReturn(true);
        capture();
        assertEquals(1, savers.constructed().size());
        verify(session, times(1)).captureBurst(anyList(), any(), any());
    }

    @Test public void nightInfinityUsesAcceptedFocusHelperWithoutOverridingTapAuto() throws Exception {
        ParamController parameters = (ParamController) get(controller, "paramController");
        parameters.FOCUS = 0;
        doReturn(null, null, CameraCharacteristics.LENS_FACING_BACK, 8f)
                .when(CaptureController.mCameraCharacteristics).get(any());
        when(controller.mPreviewRequestBuilder.get(any())).thenReturn(CaptureRequest.CONTROL_AF_MODE_OFF);
        capture();
        verify(builder).set(CaptureRequest.LENS_FOCUS_DISTANCE, 0f);
    }

    @Test public void nightTapAutoDoesNotWriteManualFocus() throws Exception {
        ParamController parameters = (ParamController) get(controller, "paramController");
        parameters.FOCUS = 0;
        doReturn(null, null, CameraCharacteristics.LENS_FACING_BACK, 8f)
                .when(CaptureController.mCameraCharacteristics).get(any());
        capture();
        verify(builder, never()).set(CaptureRequest.LENS_FOCUS_DISTANCE, 0f);
    }

    @Test public void displayRotationRetainsPendingNightShotAndItsActualMetadataOwner() throws Exception {
        set(controller, "isCameraResumed", true);
        Activity activity = (Activity) get(controller, "activity");
        WindowManager windows = mock(WindowManager.class);
        Display display = mock(Display.class);
        when(activity.getWindowManager()).thenReturn(windows);
        when(windows.getDefaultDisplay()).thenReturn(display);
        GLPreview preview = mock(GLPreview.class);
        set(controller, "mTextureView", preview);
        capture();
        ImageSaver saver = savers.constructed().get(0);
        when(saver.hasPendingNightCapture()).thenReturn(true);
        CaptureRequest request = requests.get(0);
        for (int rotation : new int[]{Surface.ROTATION_90, Surface.ROTATION_270, Surface.ROTATION_0}) {
            when(display.getRotation()).thenReturn(rotation);
            controller.onDisplayRotationChanged();
            assertSame(saver, controller.mImageSaver);
            assertSame(saver, get(controller, "activeNightSaver"));
            assertSame(callback, get(controller, "CaptureCallback"));
            assertSame(session, get(controller, "mCaptureSession"));
            verify(preview).setDisplayOrientation((Integer) get(controller, "mSensorOrientation"), rotation);
        }
        TotalCaptureResult actual = result(request);
        callback.onCaptureCompleted(session, request, actual);
        verify(saver).nightCaptureResult(request, actual);
        verify(saver, never()).abortNightCapture();
        verify(session, never()).close();
        verify(device, never()).close();
    }
}
