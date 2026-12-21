package com.particlesdevs.photoncamera.ui.camera.views.viewfinder;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.TotalCaptureResult;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.ImageReader;
import android.opengl.GLES20;
import android.view.Display;
import android.view.LayoutInflater;
import android.view.View;

import androidx.appcompat.view.ContextThemeWrapper;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.api.Camera2ApiAutoFix;
import com.particlesdevs.photoncamera.api.CameraEventsListener;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.api.CameraManager2;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.capture.ZoomController;
import com.particlesdevs.photoncamera.control.Gravity;
import com.particlesdevs.photoncamera.databinding.LayoutMainViewfinderBinding;
import com.particlesdevs.photoncamera.pro.SensorSpecifics;
import com.particlesdevs.photoncamera.processing.render.SpecificSettingSensor;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.ui.camera.CameraFragment;
import com.particlesdevs.photoncamera.util.CameraRequestTiming;
import com.particlesdevs.photoncamera.util.CameraStartupTiming;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class WarmPreviewAspectTest {
    private MockedStatic<PhotonCamera> app;
    private MockedStatic<PreferenceKeys> preferences;
    private MockedStatic<ImageReader> readers;
    private MockedStatic<Camera2ApiAutoFix> apiFix;
    private MockedStatic<GLES20> gl;
    private CaptureController controller;
    private CameraCharacteristics characteristics, previousCharacteristics;
    private CameraMode previousMode;
    private CameraEventsListener events;
    private Settings settings;
    private GLPreview preview;
    private MainRenderer renderer;
    private SurfaceTexture texture;
    private LayoutMainViewfinderBinding binding;
    private AtomicInteger token;
    private final List<Runnable> ui = new ArrayList<>();

    @Before public void retainedConsumerAndRealWarmOutputSetup() {
        app = mockStatic(PhotonCamera.class);
        app.when(() -> PhotonCamera.getStringStatic(anyInt())).thenAnswer(
                call -> RuntimeEnvironment.getApplication().getString(call.getArgument(0)));
        preferences = mockStatic(PreferenceKeys.class);
        preferences.when(PreferenceKeys::getVideoResolution).thenReturn("1920x1080");
        readers = mockStatic(ImageReader.class);
        apiFix = mockStatic(Camera2ApiAutoFix.class);
        gl = mockStatic(GLES20.class);
        settings = mock(Settings.class);
        settings.selectedMode = CameraMode.VIDEO;
        settings.mCameraID = "0";
        app.when(PhotonCamera::getSettings).thenReturn(settings);
        SensorSpecifics sensor = mock(SensorSpecifics.class);
        sensor.selectedSensorSpecifics = new SpecificSettingSensor();
        app.when(PhotonCamera::getSpecificSensor).thenReturn(sensor);
        app.when(PhotonCamera::getGravity).thenReturn(mock(Gravity.class));
        ImageReader reader = mock(ImageReader.class);
        readers.when(() -> ImageReader.newInstance(anyInt(), anyInt(), anyInt(), anyInt())).thenReturn(reader);
        readers.when(() -> ImageReader.newInstance(anyInt(), anyInt(), anyInt(), anyInt(), anyLong())).thenReturn(reader);

        Context context = new ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_Photon_BaseApp);
        binding = LayoutMainViewfinderBinding.inflate(LayoutInflater.from(context));
        binding.viewfinderFrame.setAspectRatio(1440, 2560);
        layout(1920);
        Activity activity = mock(Activity.class);
        when(activity.findViewById(R.id.viewfinder_frame)).thenReturn(binding.viewfinderFrame);
        doAnswer(call -> { ui.add(call.getArgument(0)); return null; }).when(activity).runOnUiThread(any());
        preview = mock(GLPreview.class);
        when(preview.getResources()).thenReturn(mock(Resources.class));
        when(preview.getStartupTiming()).thenReturn(mock(CameraStartupTiming.class));
        Display display = mock(Display.class);
        doAnswer(call -> { Point p = call.getArgument(0); p.set(1440, 3168); return null; })
                .when(display).getRealSize(any());
        when(preview.getDisplay()).thenReturn(display);
        renderer = new MainRenderer(preview);
        texture = mock(SurfaceTexture.class);
        ReflectionHelpers.setField(renderer, "mSTexture", texture);
        ReflectionHelpers.setField(renderer, "hTex", new int[]{1});
        ReflectionHelpers.setField(renderer, "mGLInit", true);
        for (String field : new String[]{"mSharpProgram", "mBlurOesProgram", "mBlur2dProgram",
                "mPanelBlurProgram", "mEdgeBlurProgram"}) ReflectionHelpers.setField(renderer, field, 1);
        ReflectionHelpers.setField(renderer, "mViewW", 1440);
        ReflectionHelpers.setField(renderer, "mViewH", 1920);
        when(preview.beginPreviewImageChange()).thenAnswer(call -> renderer.beginImageChange(0, 0));
        when(preview.beginPreviewImageChange(anyInt(), anyInt())).thenAnswer(
                call -> renderer.beginImageChange(call.getArgument(0), call.getArgument(1)));
        when(preview.isPreviewImageChangePending(anyLong())).thenAnswer(
                call -> renderer.isImageChangePending(call.getArgument(0)));
        doAnswer(call -> {
            renderer.admitImageTimestamp(call.getArgument(0), call.getArgument(1)); return null;
        }).when(preview).admitPreviewImageTimestamp(anyLong(), anyLong());
        publishFit(1920);

        controller = mock(CaptureController.class, CALLS_REAL_METHODS);
        token = new AtomicInteger(7);
        events = mock(CameraEventsListener.class);
        ReflectionHelpers.setField(controller, "mVideoLock", new Object());
        ReflectionHelpers.setField(controller, "openToken", token);
        ReflectionHelpers.setField(controller, "mCameraOpening", new AtomicBoolean());
        ReflectionHelpers.setField(controller, "isCameraResumed", true);
        ReflectionHelpers.setField(controller, "mPreviewImageChangeAfterToken", -1);
        ReflectionHelpers.setField(controller, "activity", activity);
        ReflectionHelpers.setField(controller, "mTextureView", preview);
        ReflectionHelpers.setField(controller, "cameraEventsListener", events);
        ReflectionHelpers.setField(controller, "zoomController", mock(ZoomController.class));
        ReflectionHelpers.setField(controller, "mCameraManager", mock(CameraManager.class));
        ReflectionHelpers.setField(controller, "mCameraManager2", mock(CameraManager2.class));
        ReflectionHelpers.setField(controller, "startupRequests", new CameraRequestTiming());
        ReflectionHelpers.setField(controller, "mRepeatingSequenceIds", new HashMap<>());
        characteristics = mock(CameraCharacteristics.class);
        StreamConfigurationMap sizes = mock(StreamConfigurationMap.class);
        when(sizes.getOutputSizes(anyInt())).thenAnswer(call ->
                new android.util.Size[]{new android.util.Size(320, 240), new android.util.Size(640, 480)});
        when(sizes.getOutputSizes(SurfaceTexture.class)).thenReturn(
                new android.util.Size[]{new android.util.Size(1920, 1080), new android.util.Size(1440, 1080)});
        when(characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)).thenReturn(sizes);
        when(characteristics.get(CameraCharacteristics.SENSOR_ORIENTATION)).thenReturn(90);
        HashMap<String, CameraCharacteristics> map = new HashMap<>();
        map.put("0", characteristics);
        ReflectionHelpers.setField(controller, "mCameraCharacteristicsMap", map);
        previousCharacteristics = CaptureController.mCameraCharacteristics;
        CaptureController.mCameraCharacteristics = characteristics;
        previousMode = CameraFragment.mSelectedMode;
        doReturn(false).when(controller).isVideoLogicalActive();
        doReturn(false).when(controller).hasOwnedVideoAttempt();
        doReturn(false).when(controller).isZslMode();
    }

    @After public void closeMocksAndRestoreGlobals() {
        CaptureController.mCameraCharacteristics = previousCharacteristics;
        CameraFragment.mSelectedMode = previousMode;
        gl.close();
        apiFix.close();
        readers.close();
        preferences.close();
        app.close();
    }

    @Test public void actualRetainedConsumerVideoToPhotoWarmOpenPublishesFullPhotoFitAndCurrentImage() throws Exception {
        for (int owner = 8; owner <= 11; owner++) {
            CameraMode mode = owner % 2 == 0 ? CameraMode.PHOTO : CameraMode.VIDEO;
            Rect previous = frameBounds();
            controller.beginPreviewModeChange();
            warmOpen(mode, owner);
            assertEquals(1, ui.size());
            assertEquals(previous, frameBounds());
            ui.remove(0).run();
            publishFit(1920);
            Rect expected = mode == CameraMode.PHOTO
                    ? new Rect(0, 0, 1440, 1920) : new Rect(180, 0, 1260, 1920);
            assertEquals(expected, frameBounds());
            assertEquals(1440, binding.getRoot().getWidth());
            assertEquals(1920, binding.getRoot().getHeight());
            assertEquals(expected.width(), binding.surfaceView.getWidth());
            assertEquals(expected.width(), binding.viewfinderHudView.getWidth());
            assertTrue(mockingDetails(controller).getInvocations().stream()
                    .filter(call -> call.getMethod().getName().equals("dispatchCharacteristicsUpdated"))
                    .allMatch(call -> call.getArgument(0) == characteristics
                            && call.<Integer>getArgument(1) == -1));
            verify(events, atLeastOnce()).onCharacteristicsUpdated(characteristics);
            assertCurrentImageCanDraw(owner);
        }
    }

    @Test public void camera3WarmOpenPublishesItsFirstOwnedResultAndTextureFrame() throws Exception {
        Map<String, CameraCharacteristics> characteristicsById =
                ReflectionHelpers.getField(controller, "mCameraCharacteristicsMap");
        characteristicsById.put("3", characteristics);
        settings.mCameraID = "3";
        controller.beginPreviewModeChange();

        warmOpen(CameraMode.PHOTO, 8, "3");
        assertEquals(1, ui.size());
        ui.remove(0).run();
        publishFit(1920);
        assertEquals("3", settings.mCameraID);
        assertCurrentImageCanDraw(8);
    }

    @Test public void queuedWarmAspectCannotPublishAfterReplacementOrPauseButNextOpenCan() throws Exception {
        controller.beginPreviewModeChange();
        warmOpen(CameraMode.PHOTO, 8);
        token.set(9);
        ui.remove(0).run();
        publishFit(1920);
        assertEquals(new Rect(180, 0, 1260, 1920), frameBounds());
        warmOpen(CameraMode.PHOTO, 9);
        ReflectionHelpers.setField(controller, "isCameraResumed", false);
        ui.remove(0).run();
        publishFit(1920);
        assertEquals(new Rect(180, 0, 1260, 1920), frameBounds());
        ReflectionHelpers.setField(controller, "isCameraResumed", true);
        warmOpen(CameraMode.PHOTO, 10);
        ui.remove(0).run();
        publishFit(1920);
        assertEquals(new Rect(0, 0, 1440, 1920), frameBounds());
        assertCurrentImageCanDraw(10);
    }

    @Test public void widePhotoWarmModeChangeRemainsLiveWithoutAnAspectLayoutChange() throws Exception {
        settings.aspect169 = true;
        publishFit(2560);
        ReflectionHelpers.setField(renderer, "mViewH", 2560);
        renderer.setSharpRect(frameBounds());
        Rect original = frameBounds();
        controller.beginPreviewModeChange();
        warmOpen(CameraMode.PHOTO, 8);
        ui.remove(0).run();
        assertEquals(1440, binding.viewfinderFrame.getRatioWidth());
        assertEquals(2560, binding.viewfinderFrame.getRatioHeight());
        assertEquals(original, frameBounds());
        assertCurrentImageCanDraw(8);
    }

    private void warmOpen(CameraMode mode, int owner) throws Exception {
        warmOpen(mode, owner, "0");
    }

    private void warmOpen(CameraMode mode, int owner, String cameraId) throws Exception {
        settings.selectedMode = mode;
        settings.mCameraID = cameraId;
        CameraFragment.mSelectedMode = mode;
        token.set(owner);
        ReflectionHelpers.setField(controller, "mCameraOpenCloseLock", new Semaphore(1));
        Method open = CaptureController.class.getDeclaredMethod("openCameraDevice", int.class, String.class, boolean.class);
        open.setAccessible(true);
        open.invoke(controller, owner, cameraId, false);
    }

    private void assertCurrentImageCanDraw(int owner) throws Exception {
        gl.clearInvocations();
        renderer.onDrawFrame(null);
        gl.verify(() -> GLES20.glDrawArrays(anyInt(), anyInt(), anyInt()), never());
        CameraCaptureSession session = mock(CameraCaptureSession.class);
        CameraDevice device = mock(CameraDevice.class);
        CaptureRequest request = mock(CaptureRequest.class);
        TotalCaptureResult result = mock(TotalCaptureResult.class);
        when(session.getDevice()).thenReturn(device);
        when(result.get(CaptureResult.SENSOR_TIMESTAMP)).thenReturn(100L + owner);
        ReflectionHelpers.setField(controller, "mSubjectSessionToken", owner);
        ReflectionHelpers.setField(controller, "mCaptureSession", session);
        ReflectionHelpers.setField(controller, "mSubjectSession", session);
        ReflectionHelpers.setField(controller, "mCameraDevice", device);
        ReflectionHelpers.setField(controller, "mPreviewInputRequest", request);
        Class<?> proofType = Class.forName("com.particlesdevs.photoncamera.capture.PreviewRequestProvenance");
        Object proof = mock(proofType, call -> call.getMethod().getName().equals("qualifies")
                ? true : RETURNS_DEFAULTS.answer(call));
        ReflectionHelpers.setField(controller, "mPreviewProvenance", proof);
        Method admit = CaptureController.class.getDeclaredMethod("admitPreviewImageResult",
                CameraCaptureSession.class, CaptureRequest.class, TotalCaptureResult.class);
        admit.setAccessible(true);
        admit.invoke(controller, session, request, result);
        when(texture.getTimestamp()).thenReturn(100L + owner);
        renderer.onFrameAvailable(texture);
        renderer.onDrawFrame(null);
        gl.verify(() -> GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4));
    }

    private void publishFit(int height) {
        layout(height);
        renderer.setSharpRect(frameBounds());
    }

    private Rect frameBounds() {
        View frame = binding.viewfinderFrame;
        return new Rect(frame.getLeft(), frame.getTop(), frame.getRight(), frame.getBottom());
    }

    private void layout(int height) {
        View root = binding.getRoot();
        binding.executePendingBindings();
        root.measure(View.MeasureSpec.makeMeasureSpec(1440, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 1440, height);
    }
}
