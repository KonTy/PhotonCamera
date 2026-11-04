package com.particlesdevs.photoncamera.capture;

import android.app.Activity;
import android.graphics.Rect;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraAccessException;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CaptureRequest;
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
        preferences = mockStatic(PreferenceKeys.class);
        logical = mockStatic(LogicalCameraResolver.class);
        managers = mockConstruction(CameraManager2.class, (manager, context) ->
                when(manager.getCameraIdList()).thenReturn(new String[0]));
        settings = mock(Settings.class);
        settings.selectedMode = CameraMode.VIDEO;
        app.when(PhotonCamera::getSettings).thenReturn(settings);
        app.when(() -> PhotonCamera.getInstance(any())).thenReturn(mock(PhotonCamera.class));
        preferences.when(PreferenceKeys::getAfMode).thenReturn(CONTROL_AF_MODE_AUTO);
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
        CaptureController.mCameraCharacteristics = previousCharacteristics;
        CaptureController.burst = false;
        CaptureController.isProcessing = false;
        managers.close();
        logical.close();
        preferences.close();
        app.close();
    }

    private CaptureRequest buildSnapshot() {
        CaptureRequest request = Shadow.newInstanceOf(CaptureRequest.class);
        snapshots.put(request, new HashMap<>(values));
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
                try { controller.rebuildPreviewBuilder(); }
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

    private boolean qualified() {
        Object accepted = acceptedSequences.get(session);
        return provenance.qualifies(session, controller.mPreviewRequestBuilder,
                controller.mPreviewInputRequest, TOKEN, accepted instanceof Integer id ? id : null, surface, null,
                settings.selectedMode == CameraMode.VIDEO);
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
