package com.particlesdevs.photoncamera.ui.camera;

import android.app.Application;
import android.content.SharedPreferences;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.*;
import android.hardware.camera2.params.SessionConfiguration;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.CamcorderProfile;
import android.media.ImageReader;
import android.util.Range;
import android.util.Size;
import android.view.Display;
import android.view.KeyEvent;
import android.view.Surface;
import com.particlesdevs.photoncamera.api.Camera2ApiAutoFix;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.api.CaptureModeIds;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.control.TouchFocus;
import com.particlesdevs.photoncamera.manual.ParamController;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.settings.SettingsManager;
import com.particlesdevs.photoncamera.settings.SensorConfigInjector;
import com.particlesdevs.photoncamera.settings.TunableKeyManager;
import com.particlesdevs.photoncamera.ui.camera.views.viewfinder.GLPreview;
import com.particlesdevs.photoncamera.ui.camera.views.viewfinder.ViewfinderFrameView;
import com.particlesdevs.photoncamera.api.VendorTagUtils;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.Implementation;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowCaptureRequestBuilder;
import org.robolectric.util.ReflectionHelpers;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

/** Reuses the real picker/controller fixture, not a direct mode-helper dispatch. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class, shadows = LiveModePickerAdmissionTest.BuilderShadow.class)
public class LiveModePickerAdmissionTest extends ModePickerAdmissionTest {
    @Override protected String resourceString(int resource) {
        return RuntimeEnvironment.getApplication().getString(resource);
    }

    @Override protected FrameworkPicker createPicker() {
        return spy(new FrameworkPicker(RuntimeEnvironment.getApplication()));
    }

    @Override protected SharedPreferences recipePreferences(String name) {
        return RuntimeEnvironment.getApplication().getSharedPreferences(
                name + java.util.UUID.randomUUID(), android.content.Context.MODE_PRIVATE);
    }

    @Override protected void configureSizeParsing() {
        // Robolectric runs the real Android size parser.
    }

    @Test public void realShutterDispatchesBothMovieVariantsToTheOwnedTimelapseBackend() throws Exception {
        configureCaptureRecipes();
        CaptureController capture = ReflectionHelpers.getField(this, "capture");
        CameraUIViewImpl ui = ReflectionHelpers.getField(this, "view");
        CameraUIController controller = ReflectionHelpers.getField(this, "controller");
        CameraFragment fragment = ReflectionHelpers.getField(this, "fragment");
        android.app.Application context = RuntimeEnvironment.getApplication();
        when(fragment.findViewById(com.particlesdevs.photoncamera.R.id.frameTimer))
                .thenReturn(new android.widget.TextView(context));
        doNothing().when(capture).startTimelapseCapture(any());
        android.widget.ImageButton shutter = new android.widget.ImageButton(context);
        shutter.setId(com.particlesdevs.photoncamera.R.id.shutter_button);

        for (String id : new String[]{CaptureModeIds.TIMELAPSE, CaptureModeIds.NIGHT_TIMELAPSE}) {
            assertTrue(ui.selectCaptureMode(id));
            controller.onClick(shutter);
        }

        var specs = org.mockito.ArgumentCaptor.forClass(
                com.particlesdevs.photoncamera.capture.TimelapseCaptureSpec.class);
        verify(capture, times(2)).startTimelapseCapture(specs.capture());
        assertFalse(specs.getAllValues().get(0).nightSky());
        assertTrue(specs.getAllValues().get(1).nightSky());
        assertEquals(4, specs.getAllValues().get(1).frameCount());
        assertEquals(45_000, specs.getAllValues().get(1).intervalMillis());
        assertTrue(PreferenceKeys.isAstrophotographyEnabled());
        verify(capture, never()).takePicture();
        verify(capture, never()).startIntervalCapture(anyInt(), anyLong());
    }
    private MockedStatic<Camera2ApiAutoFix> apiFix;
    private MockedStatic<VendorTagUtils> vendor;
    private MockedStatic<TunableKeyManager> tunables;
    private CaptureController camera;
    private CameraCharacteristics previousCharacteristics;
    private CameraMode previousMode;
    private CameraDevice device;
    private CameraCaptureSession session;
    private GLPreview preview;
    private Surface photo, video;
    private ViewfinderFrameView frame;
    private ParamController parameters;

    private CaptureRequest.Builder requestBuilder() throws Exception {
        Class<?> metadata = Class.forName("android.hardware.camera2.impl.CameraMetadataNative");
        CaptureRequest.Builder builder = Shadow.newInstance(CaptureRequest.Builder.class,
                new Class<?>[]{metadata, boolean.class, int.class, String.class, java.util.Set.class},
                new Object[]{Shadow.newInstanceOf(metadata), false, -1, "fixture", null});
        builder.set(CaptureRequest.CONTROL_AE_MODE, 1);
        builder.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, 0);
        builder.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, 0);
        return builder;
    }

    @Implements(CaptureRequest.Builder.class)
    public static class BuilderShadow extends ShadowCaptureRequestBuilder {
        final Map<CaptureRequest.Key<?>, Object> values = new HashMap<>();
        final java.util.Set<Surface> targets = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());

        @Implementation @Override protected <T> void set(CaptureRequest.Key<T> key, T value) {
            super.set(key, value);
            values.put(key, value);
        }

        @Implementation protected void addTarget(Surface surface) { targets.add(surface); }
        @Implementation protected void removeTarget(Surface surface) { targets.remove(surface); }

        @Implementation protected CaptureRequest build() {
            Map<CaptureRequest.Key<?>, Object> snapshot = new HashMap<>(values);
            CaptureRequest request = mock(CaptureRequest.class);
            when(request.get(any())).thenAnswer(read -> snapshot.get(read.getArgument(0)));
            return request;
        }
    }

    private void seedAdmittedDual() throws Exception {
        camera = ReflectionHelpers.getField(this, "capture");
        previousCharacteristics = CaptureController.mCameraCharacteristics;
        previousMode = CameraFragment.mSelectedMode;
        apiFix = mockStatic(Camera2ApiAutoFix.class);
        vendor = mockStatic(VendorTagUtils.class);
        tunables = mockStatic(TunableKeyManager.class);
        MockedStatic<PreferenceKeys> preferences = ReflectionHelpers.getField(this, "preferences");
        preferences.when(PreferenceKeys::isEisPhotoOn).thenReturn(true);
        preferences.when(PreferenceKeys::isVideoOisOn).thenReturn(true);
        preferences.when(PreferenceKeys::getVideoResolution).thenReturn("1920x1080");
        preferences.when(PreferenceKeys::isVideoLab).thenReturn(true);
        preferences.when(PreferenceKeys::getVideoSdrSessionType).thenReturn("0");
        preferences.when(PreferenceKeys::getVideoAfMode).thenReturn(3);
        CameraCharacteristics characteristics = mock(CameraCharacteristics.class);
        StreamConfigurationMap sizes = mock(StreamConfigurationMap.class);
        when(sizes.getOutputSizes(SurfaceTexture.class)).thenReturn(
                new Size[]{new Size(2560, 1920), new Size(1920, 1080)});
        when(characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)).thenReturn(sizes);
        CaptureController.mCameraCharacteristics = characteristics;
        preview = mock(GLPreview.class);
        when(preview.getStartupTiming()).thenReturn(mock(com.particlesdevs.photoncamera.util.CameraStartupTiming.class));
        SurfaceTexture photoTexture = mock(SurfaceTexture.class), videoTexture = mock(SurfaceTexture.class);
        when(preview.getSurfaceTexture()).thenReturn(photoTexture);
        when(preview.getSecondarySurfaceTexture()).thenReturn(videoTexture);
        when(preview.getActiveSurfaceTexture()).thenReturn(videoTexture);
        when(preview.canSwitchLivePreview()).thenReturn(true);
        when(preview.getWidth()).thenReturn(1440);
        when(preview.getHeight()).thenReturn(1920);
        when(preview.beginLivePreviewChange(anyInt(), anyInt(), anyInt())).thenReturn(42L);
        Display display = mock(Display.class);
        doAnswer(call -> { Point point = call.getArgument(0); point.set(1440, 3168); return null; })
                .when(display).getRealSize(any());
        when(preview.getDisplay()).thenReturn(display);
        frame = mock(ViewfinderFrameView.class);
        android.app.Activity activity = ReflectionHelpers.getField(camera, "activity");
        when(activity.findViewById(com.particlesdevs.photoncamera.R.id.viewfinder_frame)).thenReturn(frame);
        parameters = mock(ParamController.class);
        device = mock(CameraDevice.class);
        when(device.createCaptureRequest(anyInt())).thenAnswer(call -> requestBuilder());
        session = mock(CameraCaptureSession.class);
        when(session.getDevice()).thenReturn(device);
        when(session.setRepeatingRequest(any(), any(), any())).thenReturn(17);
        photo = mock(Surface.class);
        video = mock(Surface.class);
        ReflectionHelpers.setField(camera, "mTextureView", preview);
        ReflectionHelpers.setField(camera, "mCameraDevice", device);
        ReflectionHelpers.setField(camera, "mCaptureSession", session);
        ReflectionHelpers.setField(camera, "mIdleDualSession", session);
        AtomicInteger token = ReflectionHelpers.getField(camera, "openToken");
        ReflectionHelpers.setField(camera, "mIdleDualToken", token.get());
        ReflectionHelpers.setField(camera, "mIdleDualHasResult", true);
        ReflectionHelpers.setField(camera, "mIdleBaselineReady", true);
        ReflectionHelpers.setField(camera, "isCameraResumed", true);
        ReflectionHelpers.setField(camera, "mIdlePhotoSurface", photo);
        ReflectionHelpers.setField(camera, "mIdleVideoSurface", video);
        ReflectionHelpers.setField(camera, "mIdlePhotoSize", new Size(1920, 2560));
        ReflectionHelpers.setField(camera, "mIdleVideoSize", new Size(1080, 1920));
        ReflectionHelpers.setField(camera, "FpsRangeAuto", new Range<>(10, 30));
        ReflectionHelpers.setField(camera, "paramController", parameters);
        ReflectionHelpers.setField(camera, "mTouchFocus", mock(TouchFocus.class));
        doNothing().when(camera).unlockFocus();
        doNothing().when(camera).applyZoom(any());
    }

    private void pick(int mode) {
        FrameworkPicker picker = ReflectionHelpers.getField(this, "picker");
        picker.setSelectedItem(mode == CameraMode.VIDEO.ordinal() ? 1 : 0);
        assertTrue(picker.onKeyDown(KeyEvent.KEYCODE_ENTER, mock(KeyEvent.class)));
        ArrayDeque<Runnable> posts = ReflectionHelpers.getField(this, "posts");
        while (!posts.isEmpty()) posts.remove().run();
    }

    private void pickFamily(boolean videoFamily) {
        CameraUIViewImpl view = ReflectionHelpers.getField(this, "view");
        ReflectionHelpers.setField(view, "mLastPhotoMode", CameraMode.PHOTO);
        ReflectionHelpers.setField(view, "mLastVideoMode", CameraMode.VIDEO);
        FrameworkPicker picker = ReflectionHelpers.getField(this, "picker");
        picker.setValues(new CharSequence[]{"Photo", "Video"});
        picker.setOnItemSelectedListener(view::selectQuickMode);
        picker.setSelectedItem(videoFamily ? 1 : 0);
        assertTrue(picker.onKeyDown(KeyEvent.KEYCODE_ENTER, mock(KeyEvent.class)));
        ArrayDeque<Runnable> posts = ReflectionHelpers.getField(this, "posts");
        while (!posts.isEmpty()) posts.remove().run();
    }

    private TouchFocus pendingUnacknowledgedTap() {
        TouchFocus touch = new TouchFocus(camera, mock(android.view.View.class), null, mock(android.view.View.class));
        camera.mTouchFocus = touch;
        ReflectionHelpers.setField(touch, "seqBuilder", camera.mPreviewRequestBuilder);
        ReflectionHelpers.setField(touch, "seqState", 2);
        ReflectionHelpers.setField(touch, "activeAfMode", CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE);
        touch.isTouchFocus = true;
        Object watcher = ReflectionHelpers.getField(touch, "startAck");
        ReflectionHelpers.setField(watcher, "active", true);
        ReflectionHelpers.setField(watcher, "deadlineElapsed", 0L);
        return touch;
    }

    private static void awaitBlockedAt(Thread thread, String type, String method) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (System.nanoTime() < deadline) {
            StackTraceElement[] stack = thread.getStackTrace();
            if (thread.getState() == Thread.State.BLOCKED && stack.length > 0
                    && stack[0].getClassName().equals(type) && stack[0].getMethodName().equals(method)) return;
            Thread.yield();
        }
        fail("Thread did not block at the expected production ownership monitor: "
                + thread.getState() + " " + java.util.Arrays.toString(thread.getStackTrace()));
    }

    @Test public void actualFamilyPickerCancelsBlockedRecoveryBeforeItCanTouchReplacementBuilder() throws Exception {
        seedAdmittedDual();
        pickFamily(false);
        TouchFocus touch = pendingUnacknowledgedTap();
        CaptureRequest.Builder old = camera.mPreviewRequestBuilder;
        assertSame(camera.getPreviewRequestLock(), ReflectionHelpers.getField(touch, "seqLock"));
        CaptureResult result = mock(CaptureResult.class);
        CountDownLatch read = new CountDownLatch(1);
        when(result.get(CaptureResult.CONTROL_AF_STATE)).thenAnswer(call -> { read.countDown(); return 0; });
        AtomicReference<Throwable> failed = new AtomicReference<>();
        Thread recovery = new Thread(() -> {
            try { touch.onCaptureResult(result); } catch (Throwable error) { failed.set(error); }
        }, "focus-blocked-recovery");
        recovery.setDaemon(true);
        try {
            synchronized (camera.getPreviewRequestLock()) {
                recovery.start();
                assertTrue(read.await(3, TimeUnit.SECONDS));
                awaitBlockedAt(recovery, TouchFocus.class.getName(), "onCaptureResult");
                pickFamily(true);
                assertNotSame(old, camera.mPreviewRequestBuilder);
                assertEquals(CameraMode.VIDEO, PhotonCamera.getSettings().selectedMode);
                assertFalse(touch.isTouchFocus);
            }
        } finally { recovery.join(3000); }
        assertFalse(recovery.isAlive());
        assertNull(failed.get());
        assertEquals(0, (int) ReflectionHelpers.getField(touch, "seqState"));
        assertNull(ReflectionHelpers.getField(touch, "seqBuilder"));
    }

    @Test public void runningRecoverySerializesRealFamilyPickerAndSubmitsOnlyOldBuilder() throws Exception {
        runningRecoveryBeforePicker(false);
    }

    @Test public void runningAutoFallbackSerializesRealFamilyPickerAndSubmitsOnlyOldBuilder() throws Exception {
        runningRecoveryBeforePicker(true);
    }

    private void runningRecoveryBeforePicker(boolean autoFallback) throws Exception {
        seedAdmittedDual();
        pickFamily(false);
        TouchFocus touch = pendingUnacknowledgedTap();
        if (autoFallback) {
            ReflectionHelpers.setField(touch, "consecutiveTouchFailures", 2);
            ReflectionHelpers.setField(touch, "lastTapRegion",
                    new android.hardware.camera2.params.MeteringRectangle(100, 100, 200, 200, 122));
            when(CaptureController.mCameraCharacteristics.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES))
                    .thenReturn(new int[]{1, 3, 4});
            when(CaptureController.mCameraCharacteristics.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_MODES))
                    .thenReturn(new int[]{1});
            when(CaptureController.mCameraCharacteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF)).thenReturn(1);
            when(CaptureController.mCameraCharacteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE)).thenReturn(1);
            ReflectionHelpers.setField(camera, "mCameraAfModes", new int[]{1, 3, 4});
        }
        CaptureRequest.Builder old = camera.mPreviewRequestBuilder;
        CaptureResult result = mock(CaptureResult.class);
        when(result.get(CaptureResult.CONTROL_AF_STATE)).thenReturn(0);
        CountDownLatch recovering = new CountDownLatch(1), release = new CountDownLatch(1);
        AtomicReference<Throwable> failed = new AtomicReference<>();
        AtomicReference<CaptureRequest.Builder> submitted = new AtomicReference<>();
        AtomicReference<CaptureRequest> actualRequest = new AtomicReference<>();
        when(session.setRepeatingRequest(any(), any(), any())).thenAnswer(call -> {
            if (Thread.currentThread().getName().equals("focus-running-recovery"))
                actualRequest.set(call.getArgument(0));
            return 17;
        });
        com.particlesdevs.photoncamera.api.Settings settings = PhotonCamera.getSettings();
        Thread caller = Thread.currentThread();
        Thread recovery = new Thread(() -> {
            try (MockedStatic<com.particlesdevs.photoncamera.util.Log> log =
                         mockStatic(com.particlesdevs.photoncamera.util.Log.class);
                 MockedStatic<PhotonCamera> app = mockStatic(PhotonCamera.class);
                 MockedStatic<PreferenceKeys> prefs = mockStatic(PreferenceKeys.class)) {
                app.when(PhotonCamera::getSettings).thenReturn(settings);
                prefs.when(PreferenceKeys::getAeMode).thenReturn(1);
                log.when(() -> com.particlesdevs.photoncamera.util.Log.w(
                        eq("TouchFocus"), startsWith(autoFallback ? "continuous touch focus failed"
                                : "re-asserting AF mode to revive preview AF"))).thenAnswer(call -> {
                    recovering.countDown();
                    assertTrue(release.await(3, TimeUnit.SECONDS));
                    submitted.set(camera.mPreviewRequestBuilder);
                    return null;
                });
                touch.onCaptureResult(result);
            } catch (Throwable error) { failed.set(error); }
        }, "focus-running-recovery");
        recovery.setDaemon(true);
        Thread unlock = new Thread(() -> {
            try { awaitBlockedAt(caller, CaptureController.class.getName(), "hasOwnedVideoAttempt"); }
            catch (Throwable error) { failed.compareAndSet(null, error); }
            finally { release.countDown(); }
        }, "focus-picker-release");
        unlock.setDaemon(true);
        recovery.start();
        try {
            assertTrue(recovering.await(3, TimeUnit.SECONDS));
            unlock.start();
            pickFamily(true);
        } finally {
            release.countDown();
            recovery.join(3000);
            unlock.join(3000);
        }
        assertFalse(recovery.isAlive());
        assertFalse(unlock.isAlive());
        assertNull(failed.get());
        assertSame(old, submitted.get());
        assertNotNull(actualRequest.get());
        assertEquals(Integer.valueOf(autoFallback ? 1 : 4), actualRequest.get().get(CaptureRequest.CONTROL_AF_MODE));
        assertNotSame(old, camera.mPreviewRequestBuilder);
        assertEquals(CameraMode.VIDEO, PhotonCamera.getSettings().selectedMode);
        assertFalse(touch.isTouchFocus);
    }

    @Test public void staleBuilderAndRetiredSessionCannotAdvanceTapRecovery() throws Exception {
        seedAdmittedDual();
        pickFamily(false);
        TouchFocus touch = pendingUnacknowledgedTap();
        CaptureResult result = mock(CaptureResult.class);
        when(result.get(CaptureResult.CONTROL_AF_STATE)).thenReturn(0);
        clearInvocations(camera);
        ReflectionHelpers.callInstanceMethod(camera, "processTouchFocusResult",
                ReflectionHelpers.ClassParameter.from(CameraCaptureSession.class, mock(CameraCaptureSession.class)),
                ReflectionHelpers.ClassParameter.from(CaptureResult.class, result));
        assertEquals(2, (int) ReflectionHelpers.getField(touch, "seqState"));
        camera.mPreviewRequestBuilder = requestBuilder();
        touch.onCaptureResult(result);
        assertEquals(0, (int) ReflectionHelpers.getField(touch, "seqState"));
        verify(camera, never()).rebuildPreviewBuilder();
        verify(camera, never()).rebuildPreviewBuilderOneShot();
    }

    @After public void restoreDualFixture() {
        if (camera != null) {
            CaptureController.mCameraCharacteristics = previousCharacteristics;
            CameraFragment.mSelectedMode = previousMode;
        }
        if (tunables != null) tunables.close();
        if (vendor != null) vendor.close();
        if (apiFix != null) apiFix.close();
    }

    @Test public void actualPickerBothDirectionsReuseSessionConsumersAndSavedRequests() throws Exception {
        seedAdmittedDual();
        for (int target : new int[]{3, 5, 3, 5}) {
            pick(target);
            CaptureRequest.Builder builder = camera.mPreviewRequestBuilder;
            assertNotNull(builder);
            BuilderShadow metadata = Shadow.extract(builder);
            assertEquals(java.util.Collections.singleton(target == 3 ? photo : video), metadata.targets);
            assertSame(session, ReflectionHelpers.getField(camera, "mCaptureSession"));
            assertEquals(target == 3 ? new Size(1920, 2560) : new Size(1080, 1920), camera.mBufferSize);
            if (target == 5) {
                assertEquals(Integer.valueOf(1), builder.get(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE));
                assertEquals(Integer.valueOf(1), builder.get(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE));
                assertEquals(new Range<>(10, 30), builder.get(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE));
            }
        }
        verify(device, times(2)).createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
        verify(device, times(2)).createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
        verify(camera, never()).restartCamera();
        verify(camera, never()).beginPreviewModeChange();
        verify(camera, never()).createCameraPreviewSession(anyBoolean());
        verify(session, never()).close();
        verify(device, never()).close();
        verify(preview, never()).beginPreviewImageChange();
        verify(preview, never()).activateDualPreview(anyBoolean(), anyInt());
        verify(preview.getSurfaceTexture(), never()).setDefaultBufferSize(anyInt(), anyInt());
        verify(preview.getSecondarySurfaceTexture(), never()).setDefaultBufferSize(anyInt(), anyInt());
        verify(parameters, times(4)).setupPreview();
        assertFalse(camera.hasOwnedVideoAttempt());
        assertNull(ReflectionHelpers.getField(camera, "mVideoRecorderSurface"));
    }

    @Test public void actualPickerWithoutPresentedOrCurrentOwnerUsesExplicitFallback() throws Exception {
        seedAdmittedDual();
        when(preview.canSwitchLivePreview()).thenReturn(false);
        pick(3);
        verify(camera).restartCamera();
        verify(camera).beginPreviewModeChange();
        verify(device, never()).createCaptureRequest(anyInt());
    }

    @Test public void actualPickerWithoutCurrentOutputBaselineUsesExplicitFallback() throws Exception {
        seedAdmittedDual();
        ReflectionHelpers.setField(camera, "mIdleBaselineReady", false);
        pick(3);
        verify(camera).restartCamera();
        verify(preview, never()).beginLivePreviewChange(anyInt(), anyInt(), anyInt());
    }

    @Test public void fnAfAreaRequestsTrackZoomCropWithoutExitingManualFocus() throws Exception {
        seedAdmittedDual();
        pick(3);
        MockedStatic<PreferenceKeys> preferences = ReflectionHelpers.getField(this, "preferences");
        preferences.when(PreferenceKeys::getAfRegionPolicy).thenReturn("regions");
        when(CaptureController.mCameraCharacteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF)).thenReturn(3);
        Rect active = new Rect(0, 0, 4096, 3072);
        when(CaptureController.mCameraCharacteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)).thenReturn(active);
        camera.mPreviewRequestBuilder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF);
        camera.applyFocusConfiguration(false);
        android.hardware.camera2.params.MeteringRectangle[] full =
                camera.mPreviewRequestBuilder.get(CaptureRequest.CONTROL_AF_REGIONS);
        assertEquals(3, full.length);
        for (android.hardware.camera2.params.MeteringRectangle region : full) assertTrue(active.contains(region.getRect()));
        Rect zoomed = new Rect(1024, 768, 3072, 2304);
        camera.mPreviewRequestBuilder.set(CaptureRequest.SCALER_CROP_REGION, zoomed);
        camera.rebuildPreviewBuilder();
        android.hardware.camera2.params.MeteringRectangle[] cropped =
                camera.mPreviewRequestBuilder.get(CaptureRequest.CONTROL_AF_REGIONS);
        assertEquals(3, cropped.length);
        for (android.hardware.camera2.params.MeteringRectangle region : cropped) assertTrue(zoomed.contains(region.getRect()));
        assertTrue(cropped[0].getWidth() < full[0].getWidth());
        assertEquals(Integer.valueOf(CaptureRequest.CONTROL_AF_MODE_OFF),
                camera.mPreviewRequestBuilder.get(CaptureRequest.CONTROL_AF_MODE));
        verify(parameters, never()).selectAutoFocusMode();
        verify(session, atLeast(3)).setRepeatingRequest(any(), any(), any());
    }

    @Test public void fnSavedUnsupportedAreaFallsBackWithoutRepeatedToastsOrPreferenceWrites() throws Exception {
        seedAdmittedDual();
        pick(3);
        MockedStatic<PreferenceKeys> preferences = ReflectionHelpers.getField(this, "preferences");
        preferences.when(PreferenceKeys::getAfRegionPolicy).thenReturn("regions");
        when(CaptureController.mCameraCharacteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF)).thenReturn(1);
        camera.applyFocusConfiguration(false);
        camera.rebuildPreviewBuilder();
        camera.rebuildPreviewBuilder();
        assertNull(camera.mPreviewRequestBuilder.get(CaptureRequest.CONTROL_AF_REGIONS));
        MockedStatic<PhotonCamera> app = ReflectionHelpers.getField(this, "app");
        app.verify(() -> PhotonCamera.getStringStatic(com.particlesdevs.photoncamera.R.string.quick_area_fallback));
        preferences.verify(() -> PreferenceKeys.setCameraModeOrdinal(anyInt()), times(1));
        assertEquals("regions", PreferenceKeys.getAfRegionPolicy());
    }

    @Test public void preferredAfUsesFamilySettingAndAdvertisedContinuousOrAutoBeforeOff() throws Exception {
        seedAdmittedDual();
        MockedStatic<PreferenceKeys> preferences = ReflectionHelpers.getField(this, "preferences");
        preferences.when(PreferenceKeys::getAfMode).thenReturn(4);
        preferences.when(PreferenceKeys::getVideoAfMode).thenReturn(3);
        when(CaptureController.mCameraCharacteristics.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES))
                .thenReturn(new int[]{0, 1, 3, 4});
        pick(3);
        assertEquals(4, camera.getPreferredAfMode());
        camera.applyFocusConfiguration(true);
        assertEquals(Integer.valueOf(4), camera.mPreviewRequestBuilder.get(CaptureRequest.CONTROL_AF_MODE));
        verify(parameters).selectAutoFocusMode();
        pick(5);
        assertEquals(3, camera.getPreferredAfMode());
        when(CaptureController.mCameraCharacteristics.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES))
                .thenReturn(new int[]{0, 1, 4});
        assertEquals(4, camera.getPreferredAfMode());
        when(CaptureController.mCameraCharacteristics.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES))
                .thenReturn(new int[]{0, 1});
        assertEquals(1, camera.getPreferredAfMode());
        when(CaptureController.mCameraCharacteristics.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES))
                .thenReturn(new int[]{0});
        assertEquals(0, camera.getPreferredAfMode());
        assertEquals(3, PreferenceKeys.getVideoAfMode());
    }

    @Test public void photoResolutionUsesAdvertisedExactInputAndPreservesUnsupportedSavedValue() throws Exception {
        seedAdmittedDual();
        MockedStatic<PreferenceKeys> preferences = ReflectionHelpers.getField(this, "preferences");
        Size nativeSize = new Size(4096, 3072), selected = new Size(2048, 1536);
        preferences.when(PreferenceKeys::getPhotoResolution).thenReturn(selected.toString());
        Size actual = ReflectionHelpers.callInstanceMethod(camera, "selectedPhotoOutputSize",
                ReflectionHelpers.ClassParameter.from(Size.class, nativeSize),
                ReflectionHelpers.ClassParameter.from(Size[].class, new Size[]{nativeSize, selected}));
        assertEquals(selected, actual);
        actual = ReflectionHelpers.callInstanceMethod(camera, "selectedPhotoOutputSize",
                ReflectionHelpers.ClassParameter.from(Size.class, nativeSize),
                ReflectionHelpers.ClassParameter.from(Size[].class, new Size[]{nativeSize}));
        assertEquals(nativeSize, actual);
        assertEquals(selected.toString(), PreferenceKeys.getPhotoResolution());
        MockedStatic<PhotonCamera> app = ReflectionHelpers.getField(this, "app");
        app.verify(() -> PhotonCamera.getStringStatic(com.particlesdevs.photoncamera.R.string.quick_resolution_fallback));
    }

    @Test public void queuedHudObservationCannotCrossModeRequestSequencePauseOrPendingImageOwner() throws Exception {
        seedAdmittedDual();
        pick(3);
        CaptureResult result = mock(CaptureResult.class);
        when(result.getRequest()).thenReturn(ReflectionHelpers.getField(camera, "mPreviewInputRequest"));
        when(result.getSequenceId()).thenReturn(17);
        assertTrue(camera.isCurrentPreviewObservation(result));
        when(preview.isLivePreviewChangePending()).thenReturn(true);
        assertFalse(camera.isCurrentPreviewObservation(result));
        when(preview.isLivePreviewChangePending()).thenReturn(false);
        when(result.getSequenceId()).thenReturn(16);
        assertFalse(camera.isCurrentPreviewObservation(result));
        when(result.getSequenceId()).thenReturn(17);
        ReflectionHelpers.setField(camera, "mPreviewImageChangeGeneration", 99L);
        assertFalse(camera.isCurrentPreviewObservation(result));
        ReflectionHelpers.setField(camera, "mPreviewImageChangeGeneration", 0L);
        ReflectionHelpers.setField(camera, "isCameraResumed", false);
        assertFalse(camera.isCurrentPreviewObservation(result));
        ReflectionHelpers.setField(camera, "isCameraResumed", true);
        assertTrue(camera.isCurrentPreviewObservation(result));
        pick(5);
        assertFalse(camera.isCurrentPreviewObservation(result));
        when(result.getRequest()).thenReturn(ReflectionHelpers.getField(camera, "mPreviewInputRequest"));
        assertTrue(camera.isCurrentPreviewObservation(result));
        AtomicInteger token = ReflectionHelpers.getField(camera, "openToken");
        token.incrementAndGet();
        assertFalse(camera.isCurrentPreviewObservation(result));
    }

    @Test public void currentPhotoBaselineNeedsExactRequestSequenceAndActualUnpausedDraw() throws Exception {
        seedAdmittedDual();
        pick(3);
        ReflectionHelpers.setField(camera, "mLiveModeGeneration", 0L);
        ReflectionHelpers.setField(camera, "mIdleBaselineGeneration", 77L);
        ReflectionHelpers.setField(camera, "mIdleBaselineReady", false);
        CaptureRequest request = ReflectionHelpers.getField(camera, "mPreviewInputRequest");
        long revision = ReflectionHelpers.getField(camera, "mPreviewRequestSerial");
        TotalCaptureResult result = mock(TotalCaptureResult.class);
        when(result.get(CaptureResult.SENSOR_TIMESTAMP)).thenReturn(1234L);
        when(result.getSequenceId()).thenReturn(16);
        admit(request, result);
        verify(preview, never()).admitLivePreviewImage(anyLong(), anyLong(), anyLong(), anyInt(), anyLong());
        when(result.getSequenceId()).thenReturn(17);
        admit(request, result);
        verify(preview).admitLivePreviewImage(eq(77L), eq(1234L), eq(revision), eq(17), anyLong());
        assertFalse((boolean) ReflectionHelpers.getField(camera, "mIdleBaselineReady"));
        draw(77, 1234, revision - 1, 17, 1000, 1001);
        draw(77, 1234, revision, 16, 1000, 1001);
        draw(76, 1234, revision, 17, 1000, 1001);
        ReflectionHelpers.setField(camera, "isCameraResumed", false);
        draw(77, 1234, revision, 17, 1000, 1001);
        ReflectionHelpers.setField(camera, "isCameraResumed", true);
        when(preview.isLivePreviewChangePending()).thenReturn(true);
        draw(77, 1234, revision, 17, 1000, 1001);
        assertFalse((boolean) ReflectionHelpers.getField(camera, "mIdleBaselineReady"));
        when(preview.isLivePreviewChangePending()).thenReturn(false);
        draw(77, 1234, revision, 17, 1000, 1001);
        assertTrue((boolean) ReflectionHelpers.getField(camera, "mIdleBaselineReady"));
    }

    @Test public void delayedCommitReservesExactResultWitnessBeyondInitialThreeSamples() throws Exception {
        seedAdmittedDual();
        pick(3);
        org.robolectric.shadows.ShadowLog.clear();
        CaptureRequest request = ReflectionHelpers.getField(camera, "mPreviewInputRequest");
        long revision = ReflectionHelpers.getField(camera, "mPreviewRequestSerial");
        when(preview.isLivePreviewChangePending()).thenReturn(true);
        TotalCaptureResult result = mock(TotalCaptureResult.class);
        when(result.getSequenceId()).thenReturn(17);
        for (long timestamp = 100; timestamp < 108; timestamp++) {
            when(result.get(CaptureResult.SENSOR_TIMESTAMP)).thenReturn(timestamp);
            admit(request, result);
        }
        when(preview.isLivePreviewChangePending()).thenReturn(false);
        long[] observed = ReflectionHelpers.getField(camera, "mLiveResultTimes");
        draw(42, 107, revision, 17, observed[7], observed[7] + 1);
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertTrue("Accepted draw callbacks must drain",
                com.particlesdevs.photoncamera.capture.DiagnosticWriteScope.isOrdinaryIdle());
        assertTrue((boolean) ReflectionHelpers.getField(camera, "mLiveModeCommitted"));
        java.util.List<org.robolectric.shadows.ShadowLog.LogItem> logs =
                org.robolectric.shadows.ShadowLog.getLogsForTag("PhotonSwitch");
        if (com.particlesdevs.photoncamera.BuildConfig.CAMERA_STARTUP_TIMING) {
            assertEquals(5, logs.size());
            assertTrue(logs.get(3).msg.contains(" e=2 "));
            assertTrue(logs.get(4).msg.contains(" e=3 "));
            for (int i = 3; i <= 4; i++) {
                assertTrue(logs.get(i).msg.contains(" ts=107 rev=" + revision + " seq=17 "));
                assertTrue(logs.get(i).msg.contains(" result_ns=" + observed[7] + " draw_ns=" + (observed[7] + 1)));
            }
        } else assertTrue(logs.isEmpty());
    }

    @Test @Config(sdk = 28) public void api28NeverCallsApi29OutputSupportQuery() throws Exception {
        seedAdmittedDual();
        java.lang.reflect.Method method = CaptureController.class.getDeclaredMethod("idleDualCandidate", boolean.class);
        method.setAccessible(true);
        assertFalse((boolean) method.invoke(camera, false));
        verifyNoInteractions(device);
    }

    private void admit(CaptureRequest request, TotalCaptureResult result) throws Exception {
        java.lang.reflect.Method method = CaptureController.class.getDeclaredMethod("admitPreviewImageResult",
                CameraCaptureSession.class, CaptureRequest.class, TotalCaptureResult.class);
        method.setAccessible(true);
        method.invoke(camera, session, request, result);
    }

    private void draw(long generation, long timestamp, long revision, int sequence,
                      long resultNs, long drawNs) throws Exception {
        java.lang.reflect.Method method = CaptureController.class.getDeclaredMethod("onLivePreviewDraw",
                long.class, long.class, boolean.class, boolean.class, long.class, int.class, long.class, long.class);
        method.setAccessible(true);
        method.invoke(camera, generation, timestamp, true, true, revision, sequence, resultNs, drawNs);
    }

    @Test public void actualPickerPausedOrStaleOpenCannotUseLiveSession() throws Exception {
        seedAdmittedDual();
        ReflectionHelpers.setField(camera, "isCameraResumed", false);
        pick(3);
        ReflectionHelpers.setField(camera, "isCameraResumed", true);
        AtomicInteger token = ReflectionHelpers.getField(camera, "openToken");
        token.incrementAndGet();
        pick(5);
        verify(camera, times(2)).restartCamera();
        verify(device, never()).createCaptureRequest(anyInt());
    }

    @Test public void exactQueryIncludesSavedEisOneAndUnknownIsNotEligible() throws Exception {
        seedAdmittedDual();
        CameraManager manager = mock(CameraManager.class);
        CameraDevice.CameraDeviceSetup setup = mock(CameraDevice.CameraDeviceSetup.class);
        when(manager.isCameraDeviceSetupSupported(any())).thenReturn(true);
        when(manager.getCameraDeviceSetup(any())).thenReturn(setup);
        ReflectionHelpers.setField(camera, "mCameraManager", manager);
        AtomicInteger queries = new AtomicInteger();
        when(setup.isSessionConfigurationSupported(any())).thenAnswer(call -> {
            SessionConfiguration config = call.getArgument(0);
            if (queries.incrementAndGet() == 3) {
                assertEquals(Integer.valueOf(1),
                        config.getSessionParameters().get(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE));
                assertEquals(new Range<>(10, 30),
                        config.getSessionParameters().get(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE));
            }
            return true;
        });
        SessionConfiguration actual = new SessionConfiguration(0, java.util.Collections.emptyList(),
                Runnable::run, mock(CameraCaptureSession.StateCallback.class));
        assertTrue(query(actual));
        assertEquals(3, queries.get());
        when(setup.isSessionConfigurationSupported(any())).thenThrow(new UnsupportedOperationException("unknown"));
        assertFalse(query(actual));
    }

    private boolean query(SessionConfiguration actual) throws Exception {
        java.lang.reflect.Method method = CaptureController.class.getDeclaredMethod("idleDualSupported",
                SessionConfiguration.class, java.util.List.class, CameraCaptureSession.StateCallback.class);
        method.setAccessible(true);
        return (boolean) method.invoke(camera, actual, java.util.Collections.emptyList(), actual.getStateCallback());
    }
}
