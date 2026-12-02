package com.particlesdevs.photoncamera.capture;

import android.app.Activity;
import android.graphics.Rect;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraConstrainedHighSpeedCaptureSession;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.DynamicRangeProfiles;
import android.hardware.camera2.params.MeteringRectangle;
import android.view.Surface;

import com.particlesdevs.photoncamera.BuildConfig;
import com.particlesdevs.photoncamera.api.CameraEventsListener;
import com.particlesdevs.photoncamera.api.CameraManager2;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.api.LogicalCameraResolver;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.circularbarlib.control.ManualParamModel;
import com.particlesdevs.photoncamera.control.TouchFocus;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowCameraCharacteristics;
import org.robolectric.shadows.ShadowCaptureRequestBuilder;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static android.hardware.camera2.CaptureRequest.*;
import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, manifest = Config.NONE, application = android.app.Application.class,
        shadows = InitialVideoRequestBatchTest.BuilderShadow.class)
public class InitialVideoRequestBatchTest {
    private MockedStatic<PhotonCamera> app;
    private MockedStatic<PreferenceKeys> preferences;
    private MockedStatic<LogicalCameraResolver> logical;
    private MockedConstruction<CameraManager2> managers;
    private CaptureController controller;
    private CameraEventsListener events;
    private CameraCharacteristics characteristics, previousCharacteristics;
    private CaptureRequest.Builder builder;
    private CameraCaptureSession session;
    private CameraDevice device;
    private Settings settings;
    private PreviewRequestProvenance provenance;
    private Map<?, ?> acceptedSequences;
    private Surface surface;
    private final Map<CaptureRequest.Key<?>, Object> values = new HashMap<>();
    private final Map<CaptureRequest, Map<CaptureRequest.Key<?>, Object>> snapshots = new IdentityHashMap<>();
    private final List<CaptureRequest> repeats = new ArrayList<>(), singles = new ArrayList<>();
    private final AtomicInteger sequence = new AtomicInteger();
    private static final int TOKEN = 2;

    @Before public void setUp() throws Exception {
        assertNotNull(CONTROL_AF_TRIGGER);
        assertNotEquals(CONTROL_AF_TRIGGER, CONTROL_AWB_MODE);
        app = mockStatic(PhotonCamera.class);
        app.when(() -> PhotonCamera.getStringStatic(anyInt())).thenAnswer(call ->
                org.robolectric.RuntimeEnvironment.getApplication().getString(call.getArgument(0)));
        preferences = mockStatic(PreferenceKeys.class);
        logical = mockStatic(LogicalCameraResolver.class);
        managers = mockConstruction(CameraManager2.class, (manager, context) ->
                when(manager.getCameraIdList()).thenReturn(new String[0]));
        settings = mock(Settings.class);
        settings.selectedMode = CameraMode.VIDEO;
        app.when(PhotonCamera::getSettings).thenReturn(settings);
        app.when(() -> PhotonCamera.getInstance(any())).thenReturn(mock(PhotonCamera.class));
        preferences.when(PreferenceKeys::getAfMode).thenReturn(CONTROL_AF_MODE_AUTO);
        preferences.when(PreferenceKeys::getVideoAfMode).thenReturn(CONTROL_AF_MODE_CONTINUOUS_VIDEO);
        preferences.when(PreferenceKeys::getAfRegionPolicy).thenReturn("legacy");
        preferences.when(PreferenceKeys::getAeMode).thenReturn(CONTROL_AE_MODE_ON);
        events = mock(CameraEventsListener.class);
        controller = new CaptureController(mock(Activity.class), mock(ExecutorService.class), events);
        device = mock(CameraDevice.class);
        session = mock(CameraCaptureSession.class);
        when(session.getDevice()).thenReturn(device);
        when(session.setRepeatingRequest(any(), any(), any())).thenAnswer(call -> {
            repeats.add(call.getArgument(0));
            return sequence.getAndIncrement();
        });
        when(session.capture(any(), any(), any())).thenAnswer(call -> {
            singles.add(call.getArgument(0));
            return sequence.getAndIncrement();
        });
        characteristics = ShadowCameraCharacteristics.newCameraCharacteristics();
        ShadowCameraCharacteristics metadata = Shadow.extract(characteristics);
        metadata.set(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE, 1f);
        metadata.set(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE, new Rect(0, 0, 4000, 3000));
        previousCharacteristics = CaptureController.mCameraCharacteristics;
        CaptureController.mCameraCharacteristics = characteristics;
        CaptureController.burst = false;
        CaptureController.isProcessing = false;
        surface = mock(Surface.class);
        provenance = (PreviewRequestProvenance) get("mPreviewProvenance");
        acceptedSequences = (Map<?, ?>) get("mRepeatingSequenceIds");
        seed();
    }

    @After public void tearDown() {
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        CaptureController.mCameraCharacteristics = previousCharacteristics;
        CaptureController.burst = false;
        CaptureController.isProcessing = false;
        managers.close();
        logical.close();
        preferences.close();
        app.close();
        assertTrue("Accepted main callbacks must drain", DiagnosticWriteScope.isOrdinaryIdle());
    }

    private CaptureRequest buildSnapshot() {
        CaptureRequest request = spy(Shadow.newInstanceOf(CaptureRequest.class));
        snapshots.put(request, new HashMap<>(values));
        doAnswer(call -> snapshots.get(request).get(call.getArgument(0)))
                .when(request).get(any());
        return request;
    }

    private void seed() throws Exception {
        values.clear();
        builder = newBuilder();
        builder.set(CONTROL_AF_MODE, CONTROL_AF_MODE_CONTINUOUS_VIDEO);
        builder.set(CONTROL_AWB_MODE, CONTROL_AWB_MODE_AUTO);
        builder.set(CONTROL_VIDEO_STABILIZATION_MODE, CONTROL_VIDEO_STABILIZATION_MODE_ON);
        repeats.clear();
        singles.clear();
        sequence.set(0);
        settings.selectedMode = CameraMode.VIDEO;
        controller.mPreviewRequestBuilder = builder;
        controller.mIsRecordingVideo = false;
        controller.mTouchFocus = null;
        controller.mState = 5;
        set("isCameraResumed", true);
        set("mCameraDevice", device);
        set("mCaptureSession", session);
        set("surface", surface);
        set("mCameraAfModes", new int[]{CONTROL_AF_MODE_AUTO, CONTROL_AF_MODE_CONTINUOUS_VIDEO});
        ((AtomicInteger) get("openToken")).set(TOKEN);
        provenance.begin(builder);
        provenance.added(builder, surface);
        controller.rebuildPreviewBuilder();
        assertTrue(qualified());
    }

    @Test public void initialResetPreservesEveryFinalKeyAndCancelButCoalescesOnlyRepeating() throws Exception {
        initialize(-1);
        Map<CaptureRequest.Key<?>, Object> ordinaryFinal = snapshots.get(repeats.get(repeats.size() - 1));
        Map<CaptureRequest.Key<?>, Object> ordinaryCancel = snapshots.get(singles.get(0));
        assertEquals(5, repeats.size());
        seed();
        initialize(TOKEN);
        assertEquals(BuildConfig.CAMERA_INITIAL_VIDEO_REQUEST_BATCH ? 2 : 5, repeats.size());
        assertEquals(1, singles.size());
        assertEquals(ordinaryFinal, snapshots.get(repeats.get(repeats.size() - 1)));
        assertEquals(ordinaryCancel, snapshots.get(singles.get(0)));
        assertEquals(CONTROL_AF_TRIGGER_CANCEL, ordinaryCancel.get(CONTROL_AF_TRIGGER));
        assertEquals(CONTROL_AF_TRIGGER_IDLE, ordinaryFinal.get(CONTROL_AF_TRIGGER));
        assertEquals(CONTROL_AF_MODE_CONTINUOUS_VIDEO, ordinaryFinal.get(CONTROL_AF_MODE));
        assertEquals(CONTROL_AWB_MODE_OFF, ordinaryFinal.get(CONTROL_AWB_MODE));
        assertEquals(COLOR_CORRECTION_MODE_TRANSFORM_MATRIX, ordinaryFinal.get(COLOR_CORRECTION_MODE));
        assertEquals(CONTROL_VIDEO_STABILIZATION_MODE_ON, ordinaryFinal.get(CONTROL_VIDEO_STABILIZATION_MODE));
        assertTrue(qualified());
        assertNull(((ThreadLocal<?>) get("initialVideoRequestBatch")).get());
    }

    private void initialize(int token) {
        doAnswer(call -> {
            controller.resetZoom();
            if (BuildConfig.CAMERA_INITIAL_VIDEO_REQUEST_BATCH && token == TOKEN) assertFalse(qualified());
            ManualParamModel model = new ManualParamModel();
            model.addObserver(controller.getParamController());
            model.reset();
            controller.getParamController().setWB(4500);
            if (BuildConfig.CAMERA_INITIAL_VIDEO_REQUEST_BATCH && token == TOKEN) {
                assertEquals(1, repeats.size());
                assertEquals(1, singles.size());
                assertFalse(qualified());
                assertEquals(0, acceptedSequences.get(session));
            }
            return null;
        }).when(events).onCharacteristicsUpdated(characteristics);
        controller.dispatchCharacteristicsUpdated(characteristics, token);
    }

    @Test public void photoAndNoninitialVideoUpdatesRemainOrdinary() {
        for (CameraMode mode : new CameraMode[]{CameraMode.PHOTO, CameraMode.VIDEO}) {
            settings.selectedMode = mode;
            int before = repeats.size();
            repeatTwice(mode == CameraMode.PHOTO ? TOKEN : -1);
            assertEquals(before + 2, repeats.size());
        }
    }

    @Test public void physicalPhotoAndVideoZoomPreserveSensorCropCoordinates() throws Exception {
        ZoomController zoom = (ZoomController) get("zoomController");
        zoom.setLenses(java.util.Collections.singletonList(
                new ZoomController.LensEntry("2", 1f, 10f)));
        zoom.setActiveLens("2");
        zoom.setTargetZoom(2f, 0.25f, 0.75f, false);
        for (CameraMode mode : new CameraMode[]{CameraMode.PHOTO, CameraMode.VIDEO}) {
            settings.selectedMode = mode;
            builder.set(CONTROL_ZOOM_RATIO, 3f);
            controller.applyZoom(builder);
            assertEquals(new Rect(0, 1500, 2000, 3000), values.get(SCALER_CROP_REGION));
            assertEquals(1f, (Float) values.get(CONTROL_ZOOM_RATIO), 0f);
            assertEquals(2f, controller.getZoomRatio(), 0f);
        }
    }

    @Test public void logicalVideoZoomUsesRatioAndIdentityCrop() throws Exception {
        logical.when(() -> LogicalCameraResolver.isVideoLogicalActive(any())).thenReturn(true);
        ZoomController zoom = (ZoomController) get("zoomController");
        zoom.setLenses(java.util.Collections.singletonList(
                new ZoomController.LensEntry("2", 1f, 10f)));
        zoom.setActiveLens("2");
        zoom.setTargetZoom(2f, 0.5f, 0.5f, false);
        controller.applyZoom(builder);
        assertEquals(new Rect(0, 0, 4000, 3000), values.get(SCALER_CROP_REGION));
        assertEquals(2f, (Float) values.get(CONTROL_ZOOM_RATIO), 0f);
    }

    @Test public void supportedCenteredPhysicalZoomUsesOnlyRatioCoordinates() throws Exception {
        ShadowCameraCharacteristics metadata = Shadow.extract(characteristics);
        metadata.set(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE, new android.util.Range<>(1f, 10f));
        ZoomController zoom = (ZoomController) get("zoomController");
        zoom.setLenses(java.util.Collections.singletonList(
                new ZoomController.LensEntry("2", 1f, 10f)));
        zoom.setActiveLens("2");
        zoom.setTargetZoom(2f, 0.5f, 0.5f, false);
        for (CameraMode mode : new CameraMode[]{CameraMode.PHOTO, CameraMode.VIDEO}) {
            settings.selectedMode = mode;
            controller.applyZoom(builder);
            assertEquals(new Rect(0, 0, 4000, 3000), values.get(SCALER_CROP_REGION));
            assertEquals(2f, (Float) values.get(CONTROL_ZOOM_RATIO), 0f);
        }
    }

    @Test public void digitalZoomLimitIsAdvertisedNotArtificiallyRaisedToTwenty() throws Exception {
        java.lang.reflect.Method maximum = CaptureController.class.getDeclaredMethod(
                "readMaxDigitalZoom", String.class);
        maximum.setAccessible(true);
        for (float supported : new float[]{1f, 4f, 10f, 30f, Float.NaN}) {
            CameraCharacteristics sensor = ShadowCameraCharacteristics.newCameraCharacteristics();
            set("mCameraCharacteristicsMap", java.util.Collections.singletonMap("2", sensor));
            ShadowCameraCharacteristics metadata = Shadow.extract(sensor);
            metadata.set(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM, supported);
            assertEquals(Float.isNaN(supported) ? 1f : supported,
                    (Float) maximum.invoke(controller, "2"), 0f);
        }
    }

    @Test public void rawCaptureDoesNotInheritPreviewZoomCrop() {
        values.remove(SCALER_CROP_REGION);
        values.remove(CONTROL_ZOOM_RATIO);
        controller.applyZoom(builder, false);
        assertFalse(values.containsKey(SCALER_CROP_REGION));
        assertFalse(values.containsKey(CONTROL_ZOOM_RATIO));
    }

    @Test public void callbackBeforeSessionDoesNotCarryPendingWorkIntoLaterConfiguration() throws Exception {
        set("mCaptureSession", null);
        repeatTwice(TOKEN);
        assertEquals(1, repeats.size());
        assertNull(((ThreadLocal<?>) get("initialVideoRequestBatch")).get());
        set("mCaptureSession", session);
        controller.rebuildPreviewBuilder();
        assertEquals(2, repeats.size());
    }

    @Test public void activeTapSubjectRecordingAndDiagnosticScopesAreExcluded() throws Exception {
        TouchFocus touch = mock(TouchFocus.class);
        touch.isTouchFocus = true;
        controller.mTouchFocus = touch;
        repeatTwice(TOKEN);
        assertEquals(3, repeats.size());
        controller.mTouchFocus = null;
        SubjectAutoFocus subject = mock(SubjectAutoFocus.class);
        when(subject.active()).thenReturn(true);
        Object previous = get("mSubjectFocus");
        set("mSubjectFocus", subject);
        repeatTwice(TOKEN);
        assertEquals(5, repeats.size());
        set("mSubjectFocus", previous);
        controller.mIsRecordingVideo = true;
        repeatTwice(TOKEN);
        assertEquals(7, repeats.size());
        controller.mIsRecordingVideo = false;
        try (MockedStatic<DiagnosticWriteScope> diagnostic = mockStatic(DiagnosticWriteScope.class)) {
            diagnostic.when(DiagnosticWriteScope::readOnly).thenReturn(true);
            repeatTwice(TOKEN);
        }
        assertEquals(9, repeats.size());
    }

    @Test public void openingClosingHighSpeedAndPreparingRecordingAreExcluded() throws Exception {
        ((java.util.concurrent.atomic.AtomicBoolean) get("mCameraOpening")).set(true);
        repeatTwice(TOKEN);
        assertEquals(3, repeats.size());
        ((java.util.concurrent.atomic.AtomicBoolean) get("mCameraOpening")).set(false);
        set("mSubjectClosing", true);
        repeatTwice(TOKEN);
        assertEquals(5, repeats.size());
        set("mSubjectClosing", false);
        set("mHighSpeedRecording", true);
        repeatTwice(TOKEN);
        assertEquals(7, repeats.size());
        set("mHighSpeedRecording", false);
        set("mVideoAttempt", mock(CaptureController.class.getDeclaredField("mVideoAttempt").getType()));
        repeatTwice(TOKEN);
        assertEquals(9, repeats.size());
    }

    @Test public void changedOpenDeviceSessionBuilderAndTargetsCannotFlushIntoForeignOwner() throws Exception {
        for (int kind = 0; kind < 6; kind++) {
            seed();
            int change = kind;
            doAnswer(call -> {
                controller.rebuildPreviewBuilder();
                switch (change) {
                    case 0 -> ((AtomicInteger) get("openToken")).incrementAndGet();
                    case 1 -> set("mCameraDevice", mock(CameraDevice.class));
                    case 2 -> set("mCaptureSession", mock(CameraCaptureSession.class));
                    case 3 -> controller.mPreviewRequestBuilder = newBuilder();
                    case 4 -> provenance.added(builder, mock(Surface.class));
                    case 5 -> set("surface", mock(Surface.class));
                    default -> throw new AssertionError();
                }
                return null;
            }).when(events).onCharacteristicsUpdated(characteristics);
            controller.dispatchCharacteristicsUpdated(characteristics, TOKEN);
            assertEquals(BuildConfig.CAMERA_INITIAL_VIDEO_REQUEST_BATCH ? 1 : 2, repeats.size());
            assertNull(((ThreadLocal<?>) get("initialVideoRequestBatch")).get());
        }
    }

    @Test public void actualPauseDuringUiClosesSessionAndDoesNotFlush() throws Exception {
        doAnswer(call -> {
            controller.rebuildPreviewBuilder();
            controller.closeCamera();
            return null;
        }).when(events).onCharacteristicsUpdated(characteristics);
        controller.dispatchCharacteristicsUpdated(characteristics, TOKEN);
        assertEquals(BuildConfig.CAMERA_INITIAL_VIDEO_REQUEST_BATCH ? 1 : 2, repeats.size());
        verify(session).close();
        assertNull(get("mCaptureSession"));
        assertNull(((ThreadLocal<?>) get("initialVideoRequestBatch")).get());
    }

    @Test public void nestedNoninitialCallbackRemainsOrdinaryAndCannotFlushForeignPublication() {
        AtomicInteger depth = new AtomicInteger();
        doAnswer(call -> {
            controller.rebuildPreviewBuilder();
            if (depth.getAndIncrement() == 0) controller.dispatchCharacteristicsUpdated(characteristics, -1);
            return null;
        }).when(events).onCharacteristicsUpdated(characteristics);
        controller.dispatchCharacteristicsUpdated(characteristics, TOKEN);
        assertEquals(BuildConfig.CAMERA_INITIAL_VIDEO_REQUEST_BATCH ? 2 : 3, repeats.size());
        assertTrue(qualified());
    }

    @Test public void anotherThreadIsNotBatchedAndItsCurrentRequestIsNotReplayed() throws Exception {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        doAnswer(call -> {
            controller.rebuildPreviewBuilder();
            Thread worker = new Thread(() -> {
                try (MockedStatic<PhotonCamera> workerApp = mockStatic(PhotonCamera.class);
                     MockedStatic<PreferenceKeys> workerPreferences = mockStatic(PreferenceKeys.class)) {
                    workerApp.when(PhotonCamera::getSettings).thenReturn(settings);
                    workerPreferences.when(PreferenceKeys::getAfRegionPolicy).thenReturn("legacy");
                    controller.rebuildPreviewBuilder();
                }
                catch (Throwable error) { failure.set(error); }
            });
            worker.start();
            worker.join(5000);
            assertFalse(worker.isAlive());
            assertNull(failure.get());
            return null;
        }).when(events).onCharacteristicsUpdated(characteristics);
        controller.dispatchCharacteristicsUpdated(characteristics, TOKEN);
        assertEquals(BuildConfig.CAMERA_INITIAL_VIDEO_REQUEST_BATCH ? 2 : 3, repeats.size());
        assertTrue(qualified());
    }

    @Test public void exceptionalUiExitClearsScopeAndDoesNotFlushPartialState() throws Exception {
        IllegalStateException failure = new IllegalStateException("synthetic UI failure");
        doAnswer(call -> {
            controller.rebuildPreviewBuilder();
            throw failure;
        }).when(events).onCharacteristicsUpdated(characteristics);
        assertSame(failure, assertThrows(IllegalStateException.class,
                () -> controller.dispatchCharacteristicsUpdated(characteristics, TOKEN)));
        assertEquals(BuildConfig.CAMERA_INITIAL_VIDEO_REQUEST_BATCH ? 1 : 2, repeats.size());
        assertNull(((ThreadLocal<?>) get("initialVideoRequestBatch")).get());
        controller.rebuildPreviewBuilder();
        assertEquals(BuildConfig.CAMERA_INITIAL_VIDEO_REQUEST_BATCH ? 2 : 3, repeats.size());
        assertTrue(qualified());
    }

    @Test public void caughtBuildFailurePreventsPartialBatchFlushAndDoesNotStick() throws Exception {
        doAnswer(call -> {
            controller.rebuildPreviewBuilder();
            ((BuilderShadow) Shadow.extract(builder)).failure =
                    new IllegalStateException("synthetic build failure");
            controller.rebuildPreviewBuilder();
            return null;
        }).when(events).onCharacteristicsUpdated(characteristics);
        controller.dispatchCharacteristicsUpdated(characteristics, TOKEN);
        assertEquals(BuildConfig.CAMERA_INITIAL_VIDEO_REQUEST_BATCH ? 1 : 2, repeats.size());
        assertNull(((ThreadLocal<?>) get("initialVideoRequestBatch")).get());
        ((BuilderShadow) Shadow.extract(builder)).failure = null;
        controller.rebuildPreviewBuilder();
        assertTrue(qualified());
    }

    @Test public void rejectedFinalSubmissionCannotPublishAcceptedProvenance() throws Exception {
        doThrow(new CameraAccessException(CameraAccessException.CAMERA_ERROR))
                .when(session).setRepeatingRequest(any(), any(), any());
        repeatTwice(TOKEN);
        assertEquals(1, repeats.size());
        assertFalse(qualified());
        assertEquals(0, acceptedSequences.get(session));
        assertNull(((ThreadLocal<?>) get("initialVideoRequestBatch")).get());
        verify(session, times(BuildConfig.CAMERA_INITIAL_VIDEO_REQUEST_BATCH ? 2 : 3))
                .setRepeatingRequest(any(), any(), any());
    }

    private void repeatTwice(int token) {
        doAnswer(call -> {
            controller.rebuildPreviewBuilder();
            controller.rebuildPreviewBuilder();
            return null;
        }).when(events).onCharacteristicsUpdated(characteristics);
        controller.dispatchCharacteristicsUpdated(characteristics, token);
    }

    @Test public void highSpeedInitializationCarriesExactRateBeforeRepeatingSubmission() throws Exception {
        when(device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)).thenReturn(builder);
        for (int fps : new int[]{60, 120, 240}) {
            android.util.Range<Integer> range = new android.util.Range<>(fps, fps);
            CaptureRequest params = org.robolectric.util.ReflectionHelpers.callInstanceMethod(
                    controller, "buildHighSpeedSessionParams",
                    org.robolectric.util.ReflectionHelpers.ClassParameter.from(android.util.Range.class, range));
            assertEquals(range, params.get(CONTROL_AE_TARGET_FPS_RANGE));
        }
        verify(device, times(3)).createCaptureRequest(CameraDevice.TEMPLATE_RECORD);
        assertEquals(1, repeats.size());
    }

    @Test public void highSpeedInitializationRejectsVariableOrRegularRangesBeforeDeviceAccess() {
        for (android.util.Range<Integer> range : List.of(
                new android.util.Range<>(30, 240), new android.util.Range<>(30, 30))) {
            Throwable failure = assertThrows(RuntimeException.class, () ->
                    org.robolectric.util.ReflectionHelpers.callInstanceMethod(
                            controller, "buildHighSpeedSessionParams",
                            org.robolectric.util.ReflectionHelpers.ClassParameter.from(android.util.Range.class, range)));
            while (failure.getCause() != null) failure = failure.getCause();
            assertTrue(failure instanceof IllegalArgumentException);
        }
        verifyNoInteractions(device);
    }

    @Test public void explicitSlowMotionInitializesStabilizationBeforeSessionConfiguration() throws Exception {
        Class<?> inputType = Class.forName(CaptureController.class.getName() + "$VideoInput");
        Class<?> attemptType = Class.forName(CaptureController.class.getName() + "$VideoAttempt");
        var constructor = attemptType.getDeclaredConstructor(int.class, int.class,
                CameraDevice.class, inputType, android.media.MediaRecorder.class);
        constructor.setAccessible(true);
        Object input = mock(inputType);
        org.robolectric.util.ReflectionHelpers.setField(input, "lab", true);
        org.robolectric.util.ReflectionHelpers.setField(input, "labRequest",
                new com.particlesdevs.photoncamera.processing.encoder.VideoLab.Request(
                        "1280x720", "240", "15", "sdr8", false, false, true));
        set("mVideoAttempt", constructor.newInstance(
                1, TOKEN, device, input, mock(android.media.MediaRecorder.class)));
        when(device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)).thenReturn(builder);
        android.util.Range<Integer> range = new android.util.Range<>(240, 240);
        for (boolean eis : new boolean[]{false, true}) {
            for (boolean ois : new boolean[]{false, true}) {
                preferences.when(PreferenceKeys::isEisPhotoOn).thenReturn(eis);
                preferences.when(PreferenceKeys::isVideoOisOn).thenReturn(ois);
                CaptureRequest params = org.robolectric.util.ReflectionHelpers.callInstanceMethod(
                        controller, "buildHighSpeedSessionParams",
                        org.robolectric.util.ReflectionHelpers.ClassParameter.from(
                                android.util.Range.class, range));
                assertEquals(range, params.get(CONTROL_AE_TARGET_FPS_RANGE));
                assertEquals(Integer.valueOf(eis ? CONTROL_VIDEO_STABILIZATION_MODE_ON
                        : CONTROL_VIDEO_STABILIZATION_MODE_OFF),
                        params.get(CONTROL_VIDEO_STABILIZATION_MODE));
                assertEquals(Integer.valueOf(ois ? LENS_OPTICAL_STABILIZATION_MODE_ON
                        : LENS_OPTICAL_STABILIZATION_MODE_OFF),
                        params.get(LENS_OPTICAL_STABILIZATION_MODE));
            }
        }
    }

    @Test public void regularSlowMotionConfigurationCarriesExactRateAndBothStabilizationControls() throws Exception {
        Class<?> inputType = Class.forName(CaptureController.class.getName() + "$VideoInput");
        Class<?> attemptType = Class.forName(CaptureController.class.getName() + "$VideoAttempt");
        var constructor = attemptType.getDeclaredConstructor(int.class, int.class,
                CameraDevice.class, inputType, android.media.MediaRecorder.class);
        constructor.setAccessible(true);
        Object input = mock(inputType);
        org.robolectric.util.ReflectionHelpers.setField(input, "lab", true);
        org.robolectric.util.ReflectionHelpers.setField(input, "labRequest",
                new com.particlesdevs.photoncamera.processing.encoder.VideoLab.Request(
                        "1280x720", "240", "15", "sdr8", false, true, true, true));
        set("mVideoAttempt", constructor.newInstance(
                1, TOKEN, device, input, mock(android.media.MediaRecorder.class)));
        set("mCameraDevice", device);
        controller.mIsRecordingVideo = true;
        when(device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)).thenReturn(builder);
        var manager = mock(com.particlesdevs.photoncamera.settings.SettingsManager.class);
        when(manager.getContext()).thenReturn(org.robolectric.RuntimeEnvironment.getApplication());
        app.when(PhotonCamera::getSettingsManagerStatic).thenReturn(manager);
        try (MockedStatic<com.particlesdevs.photoncamera.settings.TunableKeyManager> keys =
                     mockStatic(com.particlesdevs.photoncamera.settings.TunableKeyManager.class)) {
            for (boolean eis : new boolean[]{false, true}) {
                for (boolean ois : new boolean[]{false, true}) {
                    preferences.when(PreferenceKeys::isEisPhotoOn).thenReturn(eis);
                    preferences.when(PreferenceKeys::isVideoOisOn).thenReturn(ois);
                    CaptureRequest params = org.robolectric.util.ReflectionHelpers.callInstanceMethod(
                            controller, "buildSessionParams");
                    assertNotNull(params);
                    assertEquals(new android.util.Range<>(240, 240), params.get(CONTROL_AE_TARGET_FPS_RANGE));
                    assertEquals(Integer.valueOf(eis ? CONTROL_VIDEO_STABILIZATION_MODE_ON
                            : CONTROL_VIDEO_STABILIZATION_MODE_OFF),
                            params.get(CONTROL_VIDEO_STABILIZATION_MODE));
                    assertEquals(Integer.valueOf(ois ? LENS_OPTICAL_STABILIZATION_MODE_ON
                            : LENS_OPTICAL_STABILIZATION_MODE_OFF),
                            params.get(LENS_OPTICAL_STABILIZATION_MODE));
                }
            }
        }
    }

    @Test public void ordinaryHighSpeedInitializationKeepsExistingStabilizationPolicy() throws Exception {
        builder.set(LENS_OPTICAL_STABILIZATION_MODE, LENS_OPTICAL_STABILIZATION_MODE_ON);
        when(device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD)).thenReturn(builder);
        CaptureRequest params = org.robolectric.util.ReflectionHelpers.callInstanceMethod(
                controller, "buildHighSpeedSessionParams",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(
                        android.util.Range.class, new android.util.Range<>(120, 120)));
        assertEquals(Integer.valueOf(CONTROL_VIDEO_STABILIZATION_MODE_ON),
                params.get(CONTROL_VIDEO_STABILIZATION_MODE));
        assertEquals(Integer.valueOf(LENS_OPTICAL_STABILIZATION_MODE_ON),
                params.get(LENS_OPTICAL_STABILIZATION_MODE));
    }

    @Test public void rawlessProviderSessionAndRequestsUseFixedFocusWithoutAfRegions() throws Exception {
        var manager = mock(com.particlesdevs.photoncamera.settings.SettingsManager.class);
        when(manager.getContext()).thenReturn(org.robolectric.RuntimeEnvironment.getApplication());
        app.when(PhotonCamera::getSettingsManagerStatic).thenReturn(manager);
        settings.fpsMode = 2;
        set("physicalID", "2");
        MeteringRectangle region = new MeteringRectangle(100, 100, 200, 200, 100);
        try (MockedStatic<com.particlesdevs.photoncamera.settings.TunableKeyManager> keys =
                     mockStatic(com.particlesdevs.photoncamera.settings.TunableKeyManager.class)) {
            keys.when(() -> com.particlesdevs.photoncamera.settings.TunableKeyManager
                    .loadKeys(any(), anyString())).thenReturn(List.of());
            keys.when(() -> com.particlesdevs.photoncamera.settings.TunableKeyManager
                    .loadVideoKeys(any())).thenReturn(List.of());
            keys.when(() -> com.particlesdevs.photoncamera.settings.TunableKeyManager
                    .sessionSubset(anyList())).thenReturn(List.of());

            values.clear();
            CaptureRequest.Builder normalBuilder = newBuilder();
            normalBuilder.set(CONTROL_AF_MODE, CONTROL_AF_MODE_CONTINUOUS_VIDEO);
            normalBuilder.set(CONTROL_AF_TRIGGER, CONTROL_AF_TRIGGER_START);
            normalBuilder.set(CONTROL_AF_REGIONS, new MeteringRectangle[]{region});
            normalBuilder.set(STATISTICS_FACE_DETECT_MODE, STATISTICS_FACE_DETECT_MODE_FULL);
            when(device.createCaptureRequest(anyInt())).thenReturn(normalBuilder);
            CaptureRequest normalParams = org.robolectric.util.ReflectionHelpers.callInstanceMethod(
                    controller, "buildSessionParams");
            assertEquals(Integer.valueOf(CONTROL_AF_MODE_CONTINUOUS_VIDEO),
                    normalParams.get(CONTROL_AF_MODE));
            assertEquals(Integer.valueOf(CONTROL_AF_TRIGGER_START),
                    normalParams.get(CONTROL_AF_TRIGGER));
            assertArrayEquals(new MeteringRectangle[]{region},
                    normalParams.get(CONTROL_AF_REGIONS));
            assertEquals(Integer.valueOf(STATISTICS_FACE_DETECT_MODE_FULL),
                    normalParams.get(STATISTICS_FACE_DETECT_MODE));

            values.clear();
            CaptureRequest.Builder safeBuilder = newBuilder();
            safeBuilder.set(CONTROL_AF_MODE, CONTROL_AF_MODE_CONTINUOUS_VIDEO);
            safeBuilder.set(CONTROL_AF_TRIGGER, CONTROL_AF_TRIGGER_START);
            safeBuilder.set(CONTROL_AF_REGIONS, new MeteringRectangle[]{region});
            safeBuilder.set(STATISTICS_FACE_DETECT_MODE, STATISTICS_FACE_DETECT_MODE_FULL);
            when(device.createCaptureRequest(anyInt())).thenReturn(safeBuilder);
            set("safePreviewWithoutRaw", true);
            CaptureRequest safeParams = org.robolectric.util.ReflectionHelpers.callInstanceMethod(
                    controller, "buildSessionParams");
            assertEquals(Integer.valueOf(CONTROL_AF_MODE_OFF), safeParams.get(CONTROL_AF_MODE));
            assertEquals(Integer.valueOf(CONTROL_AF_TRIGGER_IDLE),
                    safeParams.get(CONTROL_AF_TRIGGER));
            assertNull(safeParams.get(CONTROL_AF_REGIONS));
            assertEquals(Integer.valueOf(STATISTICS_FACE_DETECT_MODE_OFF),
                    safeParams.get(STATISTICS_FACE_DETECT_MODE));

            CaptureRequest safeRequest = org.robolectric.util.ReflectionHelpers.callInstanceMethod(
                    controller, "buildVideoCadenceRequest",
                    org.robolectric.util.ReflectionHelpers.ClassParameter.from(
                            CaptureRequest.Builder.class, safeBuilder));
            assertEquals(Integer.valueOf(CONTROL_AF_MODE_OFF), safeRequest.get(CONTROL_AF_MODE));
            assertEquals(Integer.valueOf(CONTROL_AF_TRIGGER_IDLE),
                    safeRequest.get(CONTROL_AF_TRIGGER));
            assertNull(safeRequest.get(CONTROL_AF_REGIONS));
            assertEquals(Integer.valueOf(STATISTICS_FACE_DETECT_MODE_OFF),
                    safeRequest.get(STATISTICS_FACE_DETECT_MODE));

            set("safePreviewWithoutRaw", false);
            values.clear();
            CaptureRequest.Builder unchanged = newBuilder();
            unchanged.set(CONTROL_AF_MODE, CONTROL_AF_MODE_AUTO);
            unchanged.set(CONTROL_AF_TRIGGER, CONTROL_AF_TRIGGER_START);
            unchanged.set(CONTROL_AF_REGIONS, new MeteringRectangle[]{region});
            unchanged.set(STATISTICS_FACE_DETECT_MODE, STATISTICS_FACE_DETECT_MODE_FULL);
            CaptureRequest normalRequest = org.robolectric.util.ReflectionHelpers.callInstanceMethod(
                    controller, "buildVideoCadenceRequest",
                    org.robolectric.util.ReflectionHelpers.ClassParameter.from(
                            CaptureRequest.Builder.class, unchanged));
            assertEquals(Integer.valueOf(CONTROL_AF_MODE_AUTO),
                    normalRequest.get(CONTROL_AF_MODE));
            assertEquals(Integer.valueOf(CONTROL_AF_TRIGGER_START),
                    normalRequest.get(CONTROL_AF_TRIGGER));
            assertArrayEquals(new MeteringRectangle[]{region},
                    normalRequest.get(CONTROL_AF_REGIONS));
            assertEquals(Integer.valueOf(STATISTICS_FACE_DETECT_MODE_FULL),
                    normalRequest.get(STATISTICS_FACE_DETECT_MODE));
        }
    }

    @Test public void onlyExplicitSlowMotionLabSelectsHighSpeedSession() throws Exception {
        Class<?> inputType = Class.forName(CaptureController.class.getName() + "$VideoInput");
        Class<?> attemptType = Class.forName(CaptureController.class.getName() + "$VideoAttempt");
        var constructor = attemptType.getDeclaredConstructor(int.class, int.class,
                CameraDevice.class, inputType, android.media.MediaRecorder.class);
        constructor.setAccessible(true);
        controller.mIsRecordingVideo = true;
        for (boolean slow : new boolean[]{true, false}) {
            Object input = mock(inputType);
            org.robolectric.util.ReflectionHelpers.setField(input, "lab", true);
            org.robolectric.util.ReflectionHelpers.setField(input, "labRequest",
                    new com.particlesdevs.photoncamera.processing.encoder.VideoLab.Request(
                            "1280x720", "240", "15", "sdr8", !slow, false, slow));
            set("mVideoAttempt", constructor.newInstance(
                    1, TOKEN, device, input, mock(android.media.MediaRecorder.class)));
            set("mHighSpeedRecording", slow);
            int sessionType = org.robolectric.util.ReflectionHelpers.callInstanceMethod(
                    controller, "resolveVideoSessionType");
            assertEquals(slow ? android.hardware.camera2.params.SessionConfiguration.SESSION_HIGH_SPEED
                    : android.hardware.camera2.params.SessionConfiguration.SESSION_REGULAR, sessionType);
        }
    }

    @Test public void actualHighSpeedSubmissionBindsOnlyCurrentAndPreviousGeneratedRequests() throws Exception {
        Class<?> inputType = Class.forName(CaptureController.class.getName() + "$VideoInput");
        Class<?> attemptType = Class.forName(CaptureController.class.getName() + "$VideoAttempt");
        Object input = mock(inputType);
        org.robolectric.util.ReflectionHelpers.setField(input, "fpsMode", 7);
        org.robolectric.util.ReflectionHelpers.setField(input, "lab", true);
        org.robolectric.util.ReflectionHelpers.setField(input, "labRequest",
                new com.particlesdevs.photoncamera.processing.encoder.VideoLab.Request(
                        "1280x720", "240", "15", "sdr8", false, true, true));
        var constructor = attemptType.getDeclaredConstructor(int.class, int.class,
                CameraDevice.class, inputType, android.media.MediaRecorder.class);
        constructor.setAccessible(true);
        Object attempt = constructor.newInstance(1, TOKEN, device, input,
                mock(android.media.MediaRecorder.class));
        org.robolectric.util.ReflectionHelpers.setField(attempt, "recorderSurface", surface);
        org.robolectric.util.ReflectionHelpers.setField(attempt, "cadenceRecorderTarget", surface);
        org.robolectric.util.ReflectionHelpers.setField(attempt, "cadenceBuilder", builder);
        org.robolectric.util.ReflectionHelpers.setField(attempt, "cadenceRequests", new CaptureRequest[8]);
        org.robolectric.util.ReflectionHelpers.setField(attempt, "started", true);
        set("mVideoAttempt", attempt);
        ((AtomicInteger) get("mVideoGeneration")).set(1);
        controller.mIsRecordingVideo = true;
        set("mHighSpeedRecording", true);
        set("mHighSpeedFpsRange", new android.util.Range<>(240, 240));
        builder.set(CONTROL_AE_TARGET_FPS_RANGE, new android.util.Range<>(240, 240));
        android.hardware.camera2.CameraConstrainedHighSpeedCaptureSession highSpeed =
                mock(android.hardware.camera2.CameraConstrainedHighSpeedCaptureSession.class);
        when(highSpeed.getDevice()).thenReturn(device);
        org.robolectric.util.ReflectionHelpers.setField(attempt, "session", highSpeed);
        set("mCaptureSession", highSpeed);
        CaptureRequest original = org.robolectric.util.ReflectionHelpers.callInstanceMethod(
                controller, "buildVideoCadenceRequest",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(CaptureRequest.Builder.class, builder));
        controller.mPreviewInputRequest = original;
        CaptureRequest first = mock(CaptureRequest.class), second = mock(CaptureRequest.class),
                third = mock(CaptureRequest.class), foreign = mock(CaptureRequest.class);
        when(highSpeed.createHighSpeedRequestList(original)).thenReturn(
                List.of(first), List.of(second), List.of(third));
        when(highSpeed.setRepeatingBurst(anyList(), any(), any())).thenReturn(7);
        for (int i = 0; i < 3; i++)
            org.robolectric.util.ReflectionHelpers.callInstanceMethod(controller, "submitVideoRepeatingLocked");
        org.mockito.ArgumentCaptor<CameraCaptureSession.CaptureCallback> submittedCallbacks =
                org.mockito.ArgumentCaptor.forClass(CameraCaptureSession.CaptureCallback.class);
        verify(highSpeed, times(3)).setRepeatingBurst(anyList(), submittedCallbacks.capture(), any());
        CameraCaptureSession internalSession = mock(CameraCaptureSession.class);
        when(internalSession.getDevice()).thenReturn(device);
        var callback = (CameraCaptureSession.CaptureCallback) get("mCaptureCallback");
        callback.onCaptureFailed(highSpeed, first, mock(android.hardware.camera2.CaptureFailure.class));
        submittedCallbacks.getAllValues().get(1).onCaptureFailed(
                internalSession, second, mock(android.hardware.camera2.CaptureFailure.class));
        submittedCallbacks.getAllValues().get(2).onCaptureFailed(
                internalSession, third, mock(android.hardware.camera2.CaptureFailure.class));
        callback.onCaptureFailed(highSpeed, foreign, mock(android.hardware.camera2.CaptureFailure.class));
        VideoCaptureCadence cadence = org.robolectric.util.ReflectionHelpers.getField(attempt, "cadence");
        String report = cadence.finish(false);
        assertTrue(report.contains("active_capture_failures=2"));
        assertTrue(report.contains("high_speed_batch_list_length=1"));
        assertTrue(report.contains("high_speed_batch_target_and_recorder_counts=[1:1]"));
        assertTrue(report.contains(
                "callback_timestamp_domain=CAMERA2_HIGH_SPEED_RECORDER_ONLY_UNEXPANDED"));
        assertTrue(report.contains("sensor_acquisition_rate=UNVERIFIED"));
        doReturn(new android.util.Range<>(30, 30)).when(original).get(CONTROL_AE_TARGET_FPS_RANGE);
        Throwable failure = assertThrows(RuntimeException.class, () ->
                org.robolectric.util.ReflectionHelpers.callInstanceMethod(
                        controller, "submitVideoRepeatingLocked"));
        while (failure.getCause() != null) failure = failure.getCause();
        assertTrue(failure instanceof IllegalStateException);
        assertTrue(failure.getMessage().contains("owned fixed frame rate"));
        verify(highSpeed, times(3)).setRepeatingBurst(anyList(), any(), any());
        verify(highSpeed, never()).setRepeatingRequest(any(), any(), any());
    }

    @Test public void actualHighSpeedSubmissionRejectsUnprovenRepeatingRequest() throws Exception {
        Class<?> inputType = Class.forName(CaptureController.class.getName() + "$VideoInput");
        Class<?> attemptType = Class.forName(CaptureController.class.getName() + "$VideoAttempt");
        Object input = mock(inputType);
        java.lang.reflect.Constructor<?> constructor = attemptType.getDeclaredConstructor(
                int.class, int.class, CameraDevice.class, inputType, android.media.MediaRecorder.class);
        constructor.setAccessible(true);
        Object attempt = constructor.newInstance(
                1, TOKEN, device, input, mock(android.media.MediaRecorder.class));
        org.robolectric.util.ReflectionHelpers.setField(attempt, "recorderSurface", surface);
        org.robolectric.util.ReflectionHelpers.setField(attempt, "cadenceRecorderTarget", surface);
        org.robolectric.util.ReflectionHelpers.setField(attempt, "cadenceRequests",
                new CaptureRequest[8]);
        org.robolectric.util.ReflectionHelpers.setField(attempt, "started", true);
        set("mVideoAttempt", attempt);
        ((AtomicInteger) get("mVideoGeneration")).set(1);
        controller.mIsRecordingVideo = true;
        set("mHighSpeedRecording", true);
        set("mHighSpeedFpsRange", new android.util.Range<>(240, 240));
        CameraConstrainedHighSpeedCaptureSession highSpeed =
                mock(CameraConstrainedHighSpeedCaptureSession.class);
        when(highSpeed.getDevice()).thenReturn(device);
        org.robolectric.util.ReflectionHelpers.setField(attempt, "session", highSpeed);
        set("mCaptureSession", highSpeed);
        CaptureRequest unproven = mock(CaptureRequest.class);
        doReturn(new android.util.Range<>(240, 240)).when(unproven)
                .get(CONTROL_AE_TARGET_FPS_RANGE);
        controller.mPreviewInputRequest = unproven;

        assertThrows(IllegalStateException.class, () ->
                org.robolectric.util.ReflectionHelpers.callInstanceMethod(
                        controller, "submitVideoRepeatingLocked"));
        verify(highSpeed, never()).createHighSpeedRequestList(any());
        verify(highSpeed, never()).setRepeatingBurst(anyList(), any(), any());
    }

    @Test public void normalHdrCannotBorrowCapabilityFromAnotherCamera() throws Exception {
        CameraCharacteristics opened = mock(CameraCharacteristics.class);
        CameraCharacteristics foreign = mock(CameraCharacteristics.class);
        DynamicRangeProfiles profiles = mock(DynamicRangeProfiles.class);
        when(foreign.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES))
                .thenReturn(new int[]{CameraCharacteristics
                        .REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT});
        when(foreign.get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES))
                .thenReturn(profiles);
        when(profiles.getSupportedProfiles()).thenReturn(
                java.util.Collections.singleton(DynamicRangeProfiles.HLG10));
        cameraCharacteristics().clear();
        cameraCharacteristics().put("2", opened);
        cameraCharacteristics().put("front", foreign);
        set("physicalID", "2");
        set("logicalID", "2");
        logical.when(() -> LogicalCameraResolver.isVideoLogicalActive(any())).thenReturn(false);
        preferences.when(PreferenceKeys::getVideoHdrTransfer).thenReturn("hlg");

        assertEquals(DynamicRangeProfiles.STANDARD,
                resolveVideoDynamicRangeProfile());
    }

    @Test public void normalHdrDoesNotUseUnidentifiedCachedCharacteristics() throws Exception {
        CameraCharacteristics unidentified = mock(CameraCharacteristics.class);
        DynamicRangeProfiles profiles = mock(DynamicRangeProfiles.class);
        when(unidentified.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES))
                .thenReturn(new int[]{CameraCharacteristics
                        .REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT});
        when(unidentified.get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES))
                .thenReturn(profiles);
        when(profiles.getSupportedProfiles()).thenReturn(
                java.util.Collections.singleton(DynamicRangeProfiles.HLG10));
        CaptureController.mCameraCharacteristics = unidentified;
        cameraCharacteristics().clear();
        set("physicalID", "2");
        set("logicalID", "2");
        logical.when(() -> LogicalCameraResolver.isVideoLogicalActive(any())).thenReturn(false);
        preferences.when(PreferenceKeys::getVideoHdrTransfer).thenReturn("hlg");

        assertEquals(DynamicRangeProfiles.STANDARD,
                resolveVideoDynamicRangeProfile());
    }

    @Test public void normalHdrDoesNotSubstituteAnotherTransferProfile() throws Exception {
        CameraCharacteristics opened = mock(CameraCharacteristics.class);
        DynamicRangeProfiles profiles = mock(DynamicRangeProfiles.class);
        when(opened.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES))
                .thenReturn(new int[]{CameraCharacteristics
                        .REQUEST_AVAILABLE_CAPABILITIES_DYNAMIC_RANGE_TEN_BIT});
        when(opened.get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES))
                .thenReturn(profiles);
        when(profiles.getSupportedProfiles()).thenReturn(
                java.util.Collections.singleton(DynamicRangeProfiles.HLG10));
        cameraCharacteristics().clear();
        cameraCharacteristics().put("2", opened);
        set("physicalID", "2");
        set("logicalID", "2");
        logical.when(() -> LogicalCameraResolver.isVideoLogicalActive(any())).thenReturn(false);
        AtomicReference<String> transfer = new AtomicReference<>("pq");
        preferences.when(PreferenceKeys::getVideoHdrTransfer).thenAnswer(call -> transfer.get());

        assertEquals(DynamicRangeProfiles.STANDARD,
                resolveVideoDynamicRangeProfile());
        transfer.set("hlg");
        assertEquals(DynamicRangeProfiles.HLG10,
                resolveVideoDynamicRangeProfile());
    }

    @Test public void constrainedHighSpeedLeavesOutputStreamUseCasesAtDefault() throws Exception {
        org.robolectric.shadows.ShadowCameraCharacteristics metadata = Shadow.extract(characteristics);
        metadata.set(CameraCharacteristics.SCALER_AVAILABLE_STREAM_USE_CASES, new long[]{
                android.hardware.camera2.CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW});
        android.hardware.camera2.params.OutputConfiguration output =
                mock(android.hardware.camera2.params.OutputConfiguration.class);
        controller.mIsRecordingVideo = true;
        set("mHighSpeedRecording", true);
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(controller, "applyVideoStreamUseCases",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(
                        android.hardware.camera2.params.OutputConfiguration.class, output),
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Surface.class, surface));
        verifyNoInteractions(output);
        set("mHighSpeedRecording", false);
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(controller, "applyVideoStreamUseCases",
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(
                        android.hardware.camera2.params.OutputConfiguration.class, output),
                org.robolectric.util.ReflectionHelpers.ClassParameter.from(Surface.class, surface));
        verify(output).setStreamUseCase(
                android.hardware.camera2.CameraMetadata.SCALER_AVAILABLE_STREAM_USE_CASES_PREVIEW);
    }

    private boolean qualified() {
        Object accepted = acceptedSequences.get(session);
        return provenance.qualifies(session, controller.mPreviewRequestBuilder,
                controller.mPreviewInputRequest, TOKEN, accepted instanceof Integer id ? id : null, surface, null,
                settings.selectedMode == CameraMode.VIDEO);
    }

    @SuppressWarnings("unchecked")
    private Map<String, CameraCharacteristics> cameraCharacteristics() throws Exception {
        return (Map<String, CameraCharacteristics>) get("mCameraCharacteristicsMap");
    }

    private long resolveVideoDynamicRangeProfile() throws Exception {
        return org.robolectric.util.ReflectionHelpers.callInstanceMethod(
                controller, "resolveVideoDynamicRangeProfile");
    }

    private CaptureRequest.Builder newBuilder() throws Exception {
        Class<?> metadata = Class.forName("android.hardware.camera2.impl.CameraMetadataNative");
        CaptureRequest.Builder result = Shadow.newInstance(CaptureRequest.Builder.class,
                new Class<?>[]{metadata, boolean.class, int.class, String.class, Set.class},
                new Object[]{Shadow.newInstanceOf(metadata), false, -1, "fixture", null});
        ((BuilderShadow) Shadow.extract(result)).owner = this;
        return result;
    }

    @Implements(CaptureRequest.Builder.class)
    public static class BuilderShadow extends ShadowCaptureRequestBuilder {
        InitialVideoRequestBatchTest owner;
        RuntimeException failure;

        @Implementation
        @Override protected <T> void set(CaptureRequest.Key<T> key, T value) {
            super.set(key, value);
            owner.values.put(key, value);
        }

        @Implementation
        protected CaptureRequest build() {
            if (failure != null) throw failure;
            return owner.buildSnapshot();
        }
    }

    private Object get(String name) throws Exception {
        Field field = CaptureController.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(controller);
    }

    private void set(String name, Object value) throws Exception {
        Field field = CaptureController.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(controller, value);
    }
}
