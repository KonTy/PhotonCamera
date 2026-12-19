package com.particlesdevs.photoncamera.ui.camera;

import android.app.Activity;
import android.app.Application;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.params.ColorSpaceTransform;
import android.hardware.camera2.params.RggbChannelVector;
import android.media.ImageReader;
import android.os.Handler;
import android.os.Looper;
import android.util.Range;
import android.util.Rational;
import android.view.LayoutInflater;
import android.view.View;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.api.*;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.capture.DiagnosticWriteScope;
import com.particlesdevs.photoncamera.circularbarlib.console.ManualModeConsoleImpl;
import com.particlesdevs.photoncamera.circularbarlib.control.models.ManualModel;
import com.particlesdevs.photoncamera.control.IntervalCaptureSequence;
import com.particlesdevs.photoncamera.control.TouchFocus;
import com.particlesdevs.photoncamera.databinding.CameraFragmentBinding;
import com.particlesdevs.photoncamera.processing.parameters.ColorTemperatureConverter;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.ui.camera.model.CameraFragmentModel;
import com.particlesdevs.photoncamera.ui.camera.viewmodel.CameraFragmentViewModel;
import com.particlesdevs.photoncamera.ui.camera.viewmodel.AuxButtonsViewModel;
import com.particlesdevs.photoncamera.ui.camera.views.viewfinder.SurfaceViewOverViewfinder;

import org.junit.*;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.shadow.api.Shadow;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class, qualifiers = "w360dp-h800dp-mdpi")
public class IntervalManualRecoveryTest {
    private final List<AutoCloseable> mocks = new ArrayList<>();
    private final List<Runnable> mainTasks = new ArrayList<>();
    private ActivityController<Activity> activity;
    private CameraFragmentBinding binding;
    private ManualModeConsoleImpl console;
    private CaptureController controller;
    private CameraFragment fragment;
    private CameraEventsListener callbacks;
    private CameraCharacteristics metadata, previousMetadata;
    private Settings settings;
    private boolean previousProcessing, previousBurst;

    private <T extends AutoCloseable> T own(T mock) { mocks.add(mock); return mock; }

    @Before public void setup() throws Exception {
        assertTrue("Previous fixture must drain accepted callbacks", DiagnosticWriteScope.isOrdinaryIdle());
        previousMetadata = CaptureController.mCameraCharacteristics;
        previousProcessing = CaptureController.isProcessing;
        previousBurst = CaptureController.burst;
        CaptureController.isProcessing = CaptureController.burst = false;
        activity = Robolectric.buildActivity(Activity.class).setup().visible();
        activity.get().setTheme(R.style.Theme_Photon_BaseApp);
        MockedStatic<PhotonCamera> app = own(mockStatic(PhotonCamera.class));
        own(mockStatic(PreferenceKeys.class));
        // Synthetic WB request metadata; sensor calibration is not modeled.
        MockedStatic<ColorTemperatureConverter> colors = own(mockStatic(ColorTemperatureConverter.class));
        colors.when(() -> ColorTemperatureConverter.kelvinToRggb(anyInt(), any()))
                .thenReturn(new RggbChannelVector(1.2f, 1, 1, 1.6f));
        Rational zero = new Rational(0, 1), one = new Rational(1, 1);
        colors.when(() -> ColorTemperatureConverter.createColorTransform(anyInt(), any()))
                .thenReturn(new ColorSpaceTransform(new Rational[]{
                        one, zero, zero, zero, one, zero, zero, zero, one}));
        own(mockConstruction(CameraManager2.class, (manager, context) ->
                when(manager.getCameraIdList()).thenReturn(new String[0])));
        own(mockConstruction(Class.forName("com.particlesdevs.photoncamera.capture.SubjectAutoFocus")));
        settings = mock(Settings.class);
        settings.selectedMode = CameraMode.PHOTO;
        settings.mCameraID = "2";
        app.when(PhotonCamera::getSettings).thenReturn(settings);
        app.when(() -> PhotonCamera.getInstance(any())).thenReturn(mock(PhotonCamera.class));
        app.when(() -> PhotonCamera.getStringStatic(anyInt()))
                .thenAnswer(call -> activity.get().getString(call.getArgument(0)));
        binding = layout();
        metadata = mock(CameraCharacteristics.class);
        when(metadata.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE)).thenReturn(2f);
        when(metadata.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)).thenReturn(new Rational(1, 3));
        when(metadata.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE)).thenReturn(new Range<>(-3, 3));
        when(metadata.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)).thenReturn(new Range<>(100, 800));
        when(metadata.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE))
                .thenReturn(new Range<>(1_000_000L, 100_000_000L));
        CaptureController.mCameraCharacteristics = metadata;
        console = spy((ManualModeConsoleImpl) ManualModeConsoleImpl.newInstance());
        console.init(activity.get(), metadata);
        console.setPanelVisibility(true);
        CameraEventsListener events = mock(CameraEventsListener.class);
        controller = mock(CaptureController.class, withSettings()
                .useConstructor(activity.get(), mock(ExecutorService.class), events).defaultAnswer(CALLS_REAL_METHODS));
        app.when(PhotonCamera::getCaptureController).thenReturn(controller);
        Class<?> nativeMetadata = Class.forName("android.hardware.camera2.impl.CameraMetadataNative");
        controller.mPreviewRequestBuilder = Shadow.newInstance(CaptureRequest.Builder.class,
                new Class<?>[]{nativeMetadata, boolean.class, int.class, String.class, Set.class},
                new Object[]{Shadow.newInstanceOf(nativeMetadata), false, -1, "2", null});
        controller.setManualModeConsole(console);
        assertSame(controller, ReflectionHelpers.getField(controller.getParamController(), "captureController"));
        console.addParamObserver(controller.getParamController());
        select("isoModel", false);
        select("expoTimeModel", false);
        select("evModel", true);
        select("wbModel", false);
        View focus = binding.textureHolder.findViewById(R.id.focus_option_tv);
        focus.performClick();
        ManualModel<?> model = ReflectionHelpers.getField(console, "mfModel");
        model.onSelectedKnobItemChanged(model.getKnobInfoList().stream()
                .filter(item -> item.value == 0).findFirst().orElseThrow());
        console.getKnobModel().setManualModel(model);
        console.onResume();
        settle();
        fragment = spy(new CameraFragment());
        fragment.activity = activity.get();
        fragment.captureController = controller;
        fragment.cameraFragmentBinding = binding;
        fragment.surfaceView = mock(SurfaceViewOverViewfinder.class);
        doReturn(binding.getRoot()).when(fragment).getView();
        ReflectionHelpers.setField(fragment, "manualModeConsole", console);
        ReflectionHelpers.setField(fragment, "mCameraUIView", mock(CameraUIView.class));
        ReflectionHelpers.setField(fragment, "cameraFragmentViewModel", mock(CameraFragmentViewModel.class));
        ReflectionHelpers.setField(fragment, "auxButtonsViewModel", mock(AuxButtonsViewModel.class));
        ReflectionHelpers.setField(fragment, "mTouchFocus", mock(TouchFocus.class));
        Constructor<?> constructor = Class.forName(CameraFragment.class.getName() + "$CameraEventsListenerImpl")
                .getDeclaredConstructor(CameraFragment.class);
        constructor.setAccessible(true);
        callbacks = (CameraEventsListener) constructor.newInstance(fragment);
        doAnswer(call -> { callbacks.onCameraRestarted(); return null; }).when(events).onCameraRestarted();
        doAnswer(call -> {
            binding.textureHolder.setIntervalCaptureInputLocked(controller.hasIntervalCapture());
            return null;
        }).when(events).onIntervalCaptureChanged();
        doNothing().when(controller).startBackgroundThread();
        doNothing().when(controller).stopBackgroundThread();
        ReflectionHelpers.setField(controller, "isCameraResumed", true);
        Handler main = mock(Handler.class);
        when(main.post(any(Runnable.class))).thenAnswer(call -> {
            mainTasks.add(call.getArgument(0));
            return true;
        });
        when(main.postDelayed(any(Runnable.class), anyLong())).thenReturn(true);
        ReflectionHelpers.setField(controller, "mMainHandler", main);
        clearInvocations(console);
    }

    private CameraFragmentBinding layout() {
        CameraFragmentBinding result = CameraFragmentBinding.inflate(LayoutInflater.from(activity.get()));
        result.textureHolder.removeView(result.texture);
        CameraFragmentModel ui = new CameraFragmentModel();
        ui.setScreenAspectRatio(20f / 9);
        ui.setViewfinderAspectRatio("3:4");
        ui.setDummyAspectRatio("3:4");
        result.setUimodel(ui);
        result.executePendingBindings();
        activity.get().setContentView(result.getRoot());
        return result;
    }

    private void select(String field, boolean negative) {
        ManualModel<?> model = ReflectionHelpers.getField(console, field);
        model.onSelectedKnobItemChanged(model.getKnobInfoList().stream()
                .filter(item -> negative ? item.value <= -1 : item.value > 0).findFirst().orElseThrow());
    }

    private void settle() {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(400));
        binding.textureHolder.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY));
        binding.textureHolder.layout(0, 0, 360, 800);
    }

    private void reopenAfterFailure() throws Exception {
        IntervalCaptureSequence sequence = ReflectionHelpers.getField(controller, "intervalCapture");
        sequence.start(2, 1000, android.os.SystemClock.elapsedRealtime());
        assertTrue(sequence.acquireProcess());
        long ticket = sequence.begin(android.os.SystemClock.elapsedRealtime());
        ReflectionHelpers.setField(controller, "intervalShot", ticket);
        ImageReader reader = mock(ImageReader.class);
        controller.mImageReaderRaw = reader;
        ReflectionHelpers.setField(controller, "intervalReader", reader);
        binding.textureHolder.setIntervalCaptureInputLocked(true);
        Method finish = CaptureController.class.getDeclaredMethod("finishIntervalShot", long.class, boolean.class);
        finish.setAccessible(true);
        finish.invoke(controller, ticket, false);
        assertFalse(sequence.busy());
        assertEquals(1, mainTasks.size());
        mainTasks.remove(0).run();
        controller.mCameraDevice = mock(CameraDevice.class); // Camera2 open delivery is mocked.
    }

    @Test public void actualErrorReopenAndCharacteristicsPreserveManualValuesVisibleInfinityDialAndAccessibility()
            throws Exception {
        var params = console.getManualParamModel();
        double iso = params.getCurrentISOValue(), shutter = params.getCurrentExposureValue();
        double ev = params.getCurrentEvValue(), wb = params.getCurrentWbValue();
        assertTrue("Manual ISO must be nondefault: " + iso, iso > 0);
        assertTrue("Manual exposure must be nondefault: " + shutter, shutter > 0);
        assertTrue("Manual EV must be nondefault: " + ev, ev != 0);
        assertTrue("Manual WB must be nondefault: " + wb, wb > 0);
        assertEquals((int) wb, controller.getParamController().WB);
        assertEquals(Integer.valueOf(CaptureRequest.CONTROL_AWB_MODE_OFF),
                controller.mPreviewRequestBuilder.get(CaptureRequest.CONTROL_AWB_MODE));
        assertNotNull(controller.mPreviewRequestBuilder.get(CaptureRequest.COLOR_CORRECTION_GAINS));
        assertNotNull(controller.mPreviewRequestBuilder.get(CaptureRequest.COLOR_CORRECTION_TRANSFORM));
        assertEquals("Actual observer must apply manual infinity before the error",
                0, controller.getParamController().FOCUS, 0);
        assertEquals(Integer.valueOf(CaptureRequest.CONTROL_AF_MODE_OFF),
                controller.mPreviewRequestBuilder.get(CaptureRequest.CONTROL_AF_MODE));
        assertEquals(Float.valueOf(0),
                controller.mPreviewRequestBuilder.get(CaptureRequest.LENS_FOCUS_DISTANCE));
        Object selected = console.getKnobModel().getManualModel();
        int accessibility = binding.manualMode.getImportantForAccessibility();
        reopenAfterFailure();
        callbacks.onCharacteristicsUpdated(metadata);
        settle();
        verify(console, never()).init(any(), any());
        assertEquals(iso, params.getCurrentISOValue(), 0);
        assertEquals(shutter, params.getCurrentExposureValue(), 0);
        assertEquals(ev, params.getCurrentEvValue(), 0);
        assertEquals(wb, params.getCurrentWbValue(), 0);
        assertEquals(0, params.getCurrentFocusValue(), 0);
        assertEquals(0, controller.getParamController().FOCUS, 0);
        assertSame(selected, console.getKnobModel().getManualModel());
        assertTrue(console.isFocusParameterSelected());
        assertTrue(binding.textureHolder.findViewById(R.id.focus_option_tv).isSelected());
        assertTrue(console.isPanelVisible());
        assertEquals(View.VISIBLE, binding.textureHolder.findViewById(R.id.knobView).getVisibility());
        assertTrue(binding.manualMode.isEnabled());
        assertEquals(accessibility, binding.manualMode.getImportantForAccessibility());
    }

    @Test public void realControlChangeInvalidatesRecoveryEvenWhenFocusIsSelectedAgain() throws Exception {
        reopenAfterFailure();
        binding.textureHolder.findViewById(R.id.iso_option_tv).performClick();
        binding.textureHolder.findViewById(R.id.focus_option_tv).performClick();
        callbacks.onCharacteristicsUpdated(metadata);
        verify(console).init(activity.get(), metadata);
        assertFalse(console.isFocusParameterSelected());
    }

    @Test public void changedOpenGenerationCannotReuseTheOldRecovery() throws Exception {
        reopenAfterFailure();
        ReflectionHelpers.<AtomicInteger>getField(controller, "openToken").incrementAndGet();
        callbacks.onCharacteristicsUpdated(metadata);
        verify(console).init(activity.get(), metadata);
    }

    @Test public void aDifferentRouteCannotReuseTheOldRecovery() throws Exception {
        reopenAfterFailure();
        settings.mCameraID = "3";
        callbacks.onCharacteristicsUpdated(metadata);
        verify(console).init(activity.get(), metadata);
    }

    @Test public void concurrentRetirementCannotClearRecoveryDuringItsCurrentStateRead() throws Exception {
        reopenAfterFailure();
        Object lock = ReflectionHelpers.getField(controller, "mVideoLock");
        java.util.concurrent.CountDownLatch entered = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicReference<Throwable> failure = new java.util.concurrent.atomic.AtomicReference<>();
        Method clear = CaptureController.class.getDeclaredMethod("clearIntervalManualRecovery");
        Method current = CaptureController.class.getDeclaredMethod("intervalManualRecoveryCurrent");
        clear.setAccessible(true);
        current.setAccessible(true);
        Thread retirement = new Thread(() -> {
            entered.countDown();
            try { clear.invoke(controller); }
            catch (Throwable error) { failure.set(error); }
        });
        try {
            synchronized (lock) {
                retirement.start();
                assertTrue(entered.await(2, java.util.concurrent.TimeUnit.SECONDS));
                Class<?> management = Class.forName("java.lang.management.ManagementFactory");
                Object threads = management.getMethod("getThreadMXBean").invoke(null);
                Method threadInfo = Class.forName("java.lang.management.ThreadMXBean")
                        .getMethod("getThreadInfo", long.class);
                Class<?> infoType = Class.forName("java.lang.management.ThreadInfo");
                Method stateOf = infoType.getMethod("getThreadState");
                Method lockOf = infoType.getMethod("getLockInfo");
                Method ownerOf = infoType.getMethod("getLockOwnerId");
                Method identityOf = Class.forName("java.lang.management.LockInfo").getMethod("getIdentityHashCode");
                long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(2);
                Object blocked = null;
                while (System.nanoTime() < deadline) {
                    Object state = threadInfo.invoke(threads, retirement.getId());
                    Object blockedLock = state == null ? null : lockOf.invoke(state);
                    if (state != null && stateOf.invoke(state) == Thread.State.BLOCKED
                            && blockedLock != null
                            && (int) identityOf.invoke(blockedLock) == System.identityHashCode(lock)
                            && (long) ownerOf.invoke(state) == Thread.currentThread().getId()) {
                        blocked = state;
                        break;
                    }
                    Thread.yield();
                }
                assertNotNull("Retirement must block on the actual controller monitor", blocked);
                assertEquals(true, current.invoke(controller));
            }
        } finally {
            retirement.join(2000);
            assertFalse("Fixture retirement thread must terminate", retirement.isAlive());
        }
        assertNull(failure.get());
        assertEquals(false, current.invoke(controller));
        callbacks.onCharacteristicsUpdated(metadata);
        verify(console).init(activity.get(), metadata);
    }

    @Test public void aReplacementViewCannotReuseTheOldRecovery() throws Exception {
        reopenAfterFailure();
        binding = layout();
        fragment.cameraFragmentBinding = binding;
        doReturn(binding.getRoot()).when(fragment).getView();
        callbacks.onCharacteristicsUpdated(metadata);
        verify(console).init(activity.get(), metadata);
    }

    @After public void close() throws Exception {
        try {
            if (controller != null) controller.closeCamera();
            while (!mainTasks.isEmpty()) mainTasks.remove(0).run();
            if (console != null) console.onDestroy();
            if (activity != null) activity.pause().stop().destroy();
            assertTrue("Fixture must drain accepted main-thread retirement callbacks",
                    DiagnosticWriteScope.isOrdinaryIdle());
        } finally {
            CaptureController.mCameraCharacteristics = previousMetadata;
            CaptureController.isProcessing = previousProcessing;
            CaptureController.burst = previousBurst;
            for (int i = mocks.size() - 1; i >= 0; i--) mocks.get(i).close();
        }
    }
}
