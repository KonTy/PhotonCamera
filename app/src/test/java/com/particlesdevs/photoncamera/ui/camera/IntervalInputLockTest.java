package com.particlesdevs.photoncamera.ui.camera;

import android.app.Activity;
import android.app.Application;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;

import androidx.constraintlayout.widget.ConstraintLayout;

import com.particlesdevs.photoncamera.R;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ActivityController;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class, qualifiers = "w360dp-h800dp-mdpi")
public class IntervalInputLockTest {
    private ActivityController<Activity> activity;
    private CameraLayout root;
    private Button manual, shutter;
    private final AtomicInteger manualClicks = new AtomicInteger();
    private final AtomicInteger shutterClicks = new AtomicInteger();

    @Before public void setup() {
        assertTrue("Previous fixture must drain accepted callbacks",
                com.particlesdevs.photoncamera.capture.DiagnosticWriteScope.isOrdinaryIdle());
        activity = Robolectric.buildActivity(Activity.class).setup().visible();
        root = new CameraLayout(activity.get());
        manual = button(0);
        shutter = button(120);
        shutter.setId(R.id.shutter_button);
        manual.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        manual.setOnClickListener(view -> manualClicks.incrementAndGet());
        shutter.setOnClickListener(view -> shutterClicks.incrementAndGet());
        activity.get().setContentView(root);
        root.measure(View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(120, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 240, 120);
    }

    private Button button(int left) {
        Button button = new Button(activity.get());
        ConstraintLayout.LayoutParams params = new ConstraintLayout.LayoutParams(100, 100);
        params.leftToLeft = params.topToTop = ConstraintLayout.LayoutParams.PARENT_ID;
        params.leftMargin = left;
        root.addView(button, params);
        return button;
    }

    @After public void close() {
        if (activity != null) activity.pause().stop().destroy();
        assertTrue("Fixture must drain accepted callbacks",
                com.particlesdevs.photoncamera.capture.DiagnosticWriteScope.isOrdinaryIdle());
    }

    private void event(int action, float x) {
        long now = SystemClock.uptimeMillis();
        MotionEvent event = MotionEvent.obtain(now, now, action, x, 50, 0);
        try { root.dispatchTouchEvent(event); }
        finally { event.recycle(); }
    }

    private void tap(float x) {
        event(MotionEvent.ACTION_DOWN, x);
        event(MotionEvent.ACTION_UP, x);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    @Test public void onlyShutterTouchesPassWhileTheIntervalOwnsInput() {
        tap(50);
        assertEquals(1, manualClicks.get());
        root.setIntervalCaptureInputLocked(true);
        tap(50);
        tap(170);
        assertEquals(1, manualClicks.get());
        assertEquals(1, shutterClicks.get());
        assertTrue(manual.isEnabled());
        root.setIntervalCaptureInputLocked(false);
        tap(50);
        assertEquals(2, manualClicks.get());
    }

    @Test public void acquiringInputCancelsAnAlreadyStartedManualGesture() {
        event(MotionEvent.ACTION_DOWN, 50);
        root.setIntervalCaptureInputLocked(true);
        event(MotionEvent.ACTION_UP, 50);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(0, manualClicks.get());
        root.setIntervalCaptureInputLocked(false);
        tap(50);
        assertEquals(1, manualClicks.get());
    }

    @Test public void accessibilityFlagsRestoreWithoutResettingTheManualSelection() {
        manual.setSelected(true);
        int shutterAccessibility = shutter.getImportantForAccessibility();
        root.setIntervalCaptureInputLocked(true);
        root.setIntervalCaptureInputLocked(true);
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS,
                manual.getImportantForAccessibility());
        assertEquals(shutterAccessibility, shutter.getImportantForAccessibility());
        assertTrue(manual.isSelected());
        root.setIntervalCaptureInputLocked(false);
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_YES, manual.getImportantForAccessibility());
        assertTrue(manual.isSelected());
    }

    @Test public void productionManualConsoleAndVisibleDialRetainInfinityAndOwnerUnderBlockedChildGestures() {
        try (org.mockito.MockedStatic<com.particlesdevs.photoncamera.app.PhotonCamera> app =
                     mockStatic(com.particlesdevs.photoncamera.app.PhotonCamera.class);
             org.mockito.MockedStatic<com.particlesdevs.photoncamera.settings.PreferenceKeys> preferences =
                     mockStatic(com.particlesdevs.photoncamera.settings.PreferenceKeys.class)) {
            app.when(com.particlesdevs.photoncamera.app.PhotonCamera::getSettings)
                    .thenReturn(mock(com.particlesdevs.photoncamera.api.Settings.class));
            app.when(() -> com.particlesdevs.photoncamera.app.PhotonCamera.getStringStatic(anyInt()))
                    .thenAnswer(call -> activity.get().getString(call.getArgument(0)));
            activity.get().setTheme(R.style.Theme_Photon_BaseApp);
            com.particlesdevs.photoncamera.databinding.CameraFragmentBinding binding =
                    com.particlesdevs.photoncamera.databinding.CameraFragmentBinding.inflate(
                            android.view.LayoutInflater.from(activity.get()));
            root = binding.textureHolder;
            root.removeView(binding.texture);
            com.particlesdevs.photoncamera.ui.camera.model.CameraFragmentModel ui =
                    new com.particlesdevs.photoncamera.ui.camera.model.CameraFragmentModel();
            ui.setScreenAspectRatio(20f / 9);
            ui.setViewfinderAspectRatio("3:4");
            ui.setDummyAspectRatio("3:4");
            binding.setUimodel(ui);
            binding.executePendingBindings();
            binding.settingsBar.setVisibility(View.GONE);
            activity.get().setContentView(root);
            android.hardware.camera2.CameraCharacteristics metadata =
                    mock(android.hardware.camera2.CameraCharacteristics.class);
            when(metadata.get(android.hardware.camera2.CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE))
                    .thenReturn(2f);
            when(metadata.get(android.hardware.camera2.CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP))
                    .thenReturn(new android.util.Rational(1, 3));
            when(metadata.get(android.hardware.camera2.CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE))
                    .thenReturn(new android.util.Range<>(-3, 3));
            when(metadata.get(android.hardware.camera2.CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE))
                    .thenReturn(new android.util.Range<>(100, 800));
            when(metadata.get(android.hardware.camera2.CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE))
                    .thenReturn(new android.util.Range<>(1_000_000L, 100_000_000L));
            com.particlesdevs.photoncamera.circularbarlib.console.ManualModeConsoleImpl console =
                    (com.particlesdevs.photoncamera.circularbarlib.console.ManualModeConsoleImpl)
                            com.particlesdevs.photoncamera.circularbarlib.console.ManualModeConsoleImpl.newInstance();
            try {
                console.init(activity.get(), metadata);
                console.setPanelVisibility(true);
                settleProductionLayout();
                View focus = root.findViewById(R.id.focus_option_tv);
                View iso = root.findViewById(R.id.iso_option_tv);
                touch(focus, MotionEvent.ACTION_DOWN, 0);
                touch(focus, MotionEvent.ACTION_UP, 0);
                settleProductionLayout();
                assertTrue(console.isFocusParameterSelected());
                com.particlesdevs.photoncamera.circularbarlib.control.models.FocusModel model =
                        org.robolectric.util.ReflectionHelpers.getField(console, "mfModel");
                model.onSelectedKnobItemChanged(model.getKnobInfoList().stream()
                        .filter(item -> item.value == 0).findFirst().orElseThrow());
                console.getKnobModel().setManualModel(model);
                View dial = root.findViewById(R.id.knobView);
                settleProductionLayout();
                assertEquals(View.VISIBLE, dial.getVisibility());
                int accessibility = binding.manualMode.getImportantForAccessibility();
                AtomicInteger dialTouches = new AtomicInteger();
                dial.setOnTouchListener((view, event) -> { dialTouches.incrementAndGet(); return false; });
                binding.layoutBottombar.bottomButtons.setBottomBarClickListener(view -> {
                    if (view.getId() == R.id.shutter_button) shutterClicks.incrementAndGet();
                });
                binding.executePendingBindings();
                touch(dial, MotionEvent.ACTION_DOWN, 80);
                assertTrue(org.robolectric.util.ReflectionHelpers.<Boolean>getField(dial, "m_IsTouching"));
                root.setIntervalCaptureInputLocked(true);
                assertFalse(org.robolectric.util.ReflectionHelpers.<Boolean>getField(dial, "m_IsTouching"));
                touch(dial, MotionEvent.ACTION_UP, 80);
                dialTouches.set(0);
                touch(iso, MotionEvent.ACTION_DOWN, 0);
                touch(iso, MotionEvent.ACTION_UP, 0);
                touch(dial, MotionEvent.ACTION_DOWN, 0);
                touch(dial, MotionEvent.ACTION_MOVE, 16);
                touch(dial, MotionEvent.ACTION_UP, 16);
                touch(focus, MotionEvent.ACTION_DOWN, 0);
                Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofSeconds(1));
                touch(focus, MotionEvent.ACTION_UP, 0);
                assertEquals(0, dialTouches.get());
                assertEquals(0, console.getManualParamModel().getCurrentFocusValue(), 0);
                assertSame(model, console.getKnobModel().getManualModel());
                assertTrue(console.isFocusParameterSelected());
                assertTrue(console.isPanelVisible());
                assertEquals(View.VISIBLE, dial.getVisibility());
                assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS,
                        binding.manualMode.getImportantForAccessibility());
                View stop = root.findViewById(R.id.shutter_button);
                touch(stop, MotionEvent.ACTION_DOWN, 0);
                touch(stop, MotionEvent.ACTION_UP, 0);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertEquals(1, shutterClicks.get());
                root.setIntervalCaptureInputLocked(false);
                assertEquals(accessibility, binding.manualMode.getImportantForAccessibility());
                assertEquals(0, console.getManualParamModel().getCurrentFocusValue(), 0);
                touch(iso, MotionEvent.ACTION_DOWN, 0);
                touch(iso, MotionEvent.ACTION_UP, 0);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertFalse(console.isFocusParameterSelected());
                assertEquals(0, console.getManualParamModel().getCurrentFocusValue(), 0);
            } finally {
                root.setIntervalCaptureInputLocked(false);
                console.onDestroy();
            }
        }
    }

    private void settleProductionLayout() {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(400));
        root.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(800, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 360, 800);
    }

    private void touch(View target, int action, int delta) {
        android.graphics.Rect visible = new android.graphics.Rect();
        assertTrue(target.getGlobalVisibleRect(visible));
        int[] origin = new int[2];
        root.getLocationOnScreen(origin);
        long now = SystemClock.uptimeMillis();
        MotionEvent event = MotionEvent.obtain(now, now, action,
                visible.centerX() + delta, visible.centerY(), 0);
        event.offsetLocation(-origin[0], -origin[1]);
        try { assertTrue(root.dispatchTouchEvent(event)); }
        finally { event.recycle(); }
    }

    @Test public void retiredFragmentProcessingCallbacksStillScanSavedOutputWithoutTouchingDestroyedUi()
            throws Exception {
        CameraFragment fragment = new CameraFragment();
        fragment.activity = mock(Activity.class);
        doAnswer(call -> { ((Runnable) call.getArgument(0)).run(); return null; })
                .when(fragment.activity).runOnUiThread(any());
        androidx.core.app.NotificationManagerCompat notifications =
                mock(androidx.core.app.NotificationManagerCompat.class);
        org.robolectric.util.ReflectionHelpers.setField(fragment, "notificationManager", notifications);
        com.particlesdevs.photoncamera.ui.camera.viewmodel.CameraFragmentViewModel viewModel =
                mock(com.particlesdevs.photoncamera.ui.camera.viewmodel.CameraFragmentViewModel.class);
        org.robolectric.util.ReflectionHelpers.setField(fragment, "cameraFragmentViewModel", viewModel);
        java.lang.reflect.Constructor<?> constructor = Class.forName(
                CameraFragment.class.getName() + "$CameraEventsListenerImpl").getDeclaredConstructor(CameraFragment.class);
        constructor.setAccessible(true);
        com.particlesdevs.photoncamera.api.CameraEventsListener events =
                (com.particlesdevs.photoncamera.api.CameraEventsListener) constructor.newInstance(fragment);
        events.onProcessingFinished("after view destruction");
        events.onProcessingError(new IllegalStateException("synthetic"));
        events.notifyImageSavedStatus(true, java.nio.file.Paths.get("synthetic.jpg"));
        verify(notifications, times(2)).cancel(anyInt());
        verify(fragment.activity).sendBroadcast(argThat(intent ->
                android.content.Intent.ACTION_MEDIA_SCANNER_SCAN_FILE.equals(intent.getAction())));
        verify(viewModel, never()).updateGalleryThumb(any());
    }
}
