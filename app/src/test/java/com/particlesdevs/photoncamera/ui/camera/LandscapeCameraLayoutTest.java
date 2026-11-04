package com.particlesdevs.photoncamera.ui.camera;

import android.app.Application;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.view.LayoutInflater;
import android.view.View;

import androidx.appcompat.view.ContextThemeWrapper;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.widget.NestedScrollView;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.databinding.CameraFragmentBinding;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.ui.camera.model.CameraFragmentModel;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class, qualifiers = "mdpi")
public class LandscapeCameraLayoutTest {
    private MockedStatic<PhotonCamera> app;
    private MockedStatic<PreferenceKeys> preferences;
    private CameraFragmentBinding binding;
    private CameraFragmentModel model;

    @Before public void inflateActualCameraLayout() {
        app = mockStatic(PhotonCamera.class);
        app.when(() -> PhotonCamera.getStringStatic(anyInt())).thenAnswer(
                call -> RuntimeEnvironment.getApplication().getString(call.getArgument(0)));
        app.when(PhotonCamera::getSettings).thenReturn(mock(Settings.class));
        preferences = mockStatic(PreferenceKeys.class);
        Context context = new ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_Photon_BaseApp);
        binding = CameraFragmentBinding.inflate(LayoutInflater.from(context));
        model = new CameraFragmentModel();
        model.setScreenAspectRatio(20f / 9);
        model.setViewfinderAspectRatio("3:4");
        model.setDummyAspectRatio("3:4");
        binding.setUimodel(model);
        binding.executePendingBindings();
    }

    @After public void close() {
        preferences.close();
        app.close();
    }

    private void layout(int width, int height) {
        Configuration config = new Configuration(binding.getRoot().getResources().getConfiguration());
        config.orientation = width > height ? Configuration.ORIENTATION_LANDSCAPE : Configuration.ORIENTATION_PORTRAIT;
        binding.getRoot().getResources().updateConfiguration(config, null);
        binding.invalidateAll();
        binding.executePendingBindings();
        View root = binding.getRoot();
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, width, height);
    }

    private Rect bounds(int id) {
        View view = binding.getRoot().findViewById(id);
        Rect bounds = new Rect(0, 0, view.getWidth(), view.getHeight());
        binding.textureHolder.offsetDescendantRectToMyCoords(view, bounds);
        return bounds;
    }

    @Test public void actualRetainedControlsFitCompactLandscapeAndRestorePortraitWithoutReinflation() {
        layout(360, 800);
        View shutter = binding.getRoot().findViewById(R.id.shutter_button);
        Rect portraitShutter = bounds(R.id.shutter_button);
        Rect portraitViewport = bounds(R.id.layout_viewfinder);
        for (int[] size : new int[][]{{640, 360}, {800, 360}, {960, 600}, {640, 320}, {800, 360}}) {
            layout(size[0], size[1]);
            assertTrue(binding.textureHolder.isLandscapeLayout());
            Rect window = new Rect(0, 0, size[0], size[1]);
            for (int id : new int[]{R.id.layout_topbar, R.id.layout_viewfinder, R.id.dummy_reference_view, R.id.viewfinder_frame,
                    R.id.shutter_button, R.id.flip_camera_button, R.id.gallery_image_button,
                    R.id.mode_picker_view, R.id.capture_fn_button, R.id.capture_configuration_hud,
                    R.id.open_close_manual}) {
                Rect rect = bounds(id);
                assertTrue("empty " + id + " " + rect, rect.width() > 0 && rect.height() > 0);
                assertTrue("clipped " + id + " " + rect + " in " + window, window.contains(rect));
            }
            assertFalse(Rect.intersects(bounds(R.id.shutter_button), bounds(R.id.mode_picker_view)));
            assertFalse(Rect.intersects(bounds(R.id.shutter_button), bounds(R.id.layout_viewfinder)));
            assertFalse(Rect.intersects(bounds(R.id.flip_camera_button), bounds(R.id.shutter_button)));
            assertFalse(Rect.intersects(bounds(R.id.gallery_image_button), bounds(R.id.shutter_button)));
            assertSame(shutter, binding.getRoot().findViewById(R.id.shutter_button));
        }
        layout(360, 800);
        assertFalse(binding.textureHolder.isLandscapeLayout());
        assertEquals(portraitShutter, bounds(R.id.shutter_button));
        assertEquals(portraitViewport, bounds(R.id.layout_viewfinder));
        preferences.verify(() -> PreferenceKeys.setCameraModeOrdinal(anyInt()), never());
        preferences.verify(() -> PreferenceKeys.setFpsMode(anyInt()), never());
        preferences.verify(() -> PreferenceKeys.setVideoResolution(anyString()), never());
    }

    @Test public void boundedFnScrollsBelowHeaderAndClosingRemovesItsHitSurface() {
        layout(640, 360);
        CameraQuickControlsView fn = binding.layoutViewfinder.captureQuickControls;
        NestedScrollView scroll = (NestedScrollView) fn.getParent();
        // Keep real rows and dispatch; the settings fixture supplies backend capability separately.
        fn.addView(new View(fn.getContext()), new android.widget.LinearLayout.LayoutParams(400, 600));
        fn.setVisibility(View.VISIBLE);
        layout(640, 360);
        assertEquals(View.VISIBLE, scroll.getVisibility());
        assertTrue(scroll.getHeight() > 0);
        assertTrue(fn.getHeight() > scroll.getHeight());
        assertTrue(bounds(R.id.viewfinder_frame).contains(localBounds(scroll)));
        scroll.scrollTo(0, 1000);
        assertTrue(scroll.getScrollY() > 0);
        Rect frame = bounds(R.id.viewfinder_frame);
        fn.setVisibility(View.GONE);
        layout(640, 360);
        assertEquals(View.GONE, scroll.getVisibility());
        assertEquals(frame, bounds(R.id.viewfinder_frame));
    }

    private Rect localBounds(View view) {
        Rect rect = new Rect(0, 0, view.getWidth(), view.getHeight());
        binding.textureHolder.offsetDescendantRectToMyCoords(view, rect);
        return rect;
    }

    @Test public void landscapeInsetsAreOwnedOnceAndSavedAspectChangesSurvivePortraitRestoration() {
        layout(800, 360);
        View bottomBar = binding.getRoot().findViewById(R.id.layout_bottombar);
        com.particlesdevs.photoncamera.util.SystemBarsHelper.padBottomForNavBar(bottomBar);
        WindowInsetsCompat insets = new WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(24, 0, 0, 12))
                .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(0, 0, 32, 0)).build();
        WindowInsetsCompat remaining = ViewCompat.dispatchApplyWindowInsets(binding.textureHolder, insets);
        assertEquals(24, binding.textureHolder.getPaddingLeft());
        assertEquals(32, binding.textureHolder.getPaddingRight());
        assertEquals(12, binding.textureHolder.getPaddingBottom());
        assertEquals(Insets.NONE, remaining.getInsets(WindowInsetsCompat.Type.navigationBars()
                | WindowInsetsCompat.Type.displayCutout()));
        assertEquals(0, bottomBar.getPaddingLeft());
        assertEquals(0, bottomBar.getPaddingBottom());
        model.setViewfinderAspectRatio("9:16");
        model.setDummyAspectRatio("9:16");
        layout(800, 360);
        layout(360, 800);
        assertEquals(0, binding.textureHolder.getPaddingLeft());
        androidx.constraintlayout.widget.ConstraintLayout.LayoutParams params =
                (androidx.constraintlayout.widget.ConstraintLayout.LayoutParams) binding.layoutViewfinder.getRoot().getLayoutParams();
        assertEquals("9:16", params.dimensionRatio);
        assertEquals(360, bounds(R.id.layout_viewfinder).width());
        assertEquals(640, bounds(R.id.layout_viewfinder).height());
    }

    @Test public void realFittedFrameTransposesCanonicalAspectForBothAttachedLandscapeDisplays() {
        android.view.Display display = mock(android.view.Display.class);
        com.particlesdevs.photoncamera.ui.camera.views.viewfinder.ViewfinderFrameView frame =
                new com.particlesdevs.photoncamera.ui.camera.views.viewfinder.ViewfinderFrameView(binding.getRoot().getContext()) {
                    @Override public android.view.Display getDisplay() { return display; }
                };
        for (int[] aspect : new int[][]{{3, 4}, {9, 16}}) {
            frame.setAspectRatio(aspect[0], aspect[1]);
            for (int rotation : new int[]{1, 3, 0}) {
                when(display.getRotation()).thenReturn(rotation);
                int width = rotation == 0 ? 360 : 640, height = rotation == 0 ? 640 : 360;
                frame.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
                assertEquals(aspect[0], frame.getRatioWidth());
                assertEquals(aspect[1], frame.getRatioHeight());
                assertTrue(frame.getMeasuredWidth() <= width);
                assertTrue(frame.getMeasuredHeight() <= height);
                assertEquals(rotation == 0 ? (double) aspect[0] / aspect[1] : (double) aspect[1] / aspect[0],
                        (double) frame.getMeasuredWidth() / frame.getMeasuredHeight(), .003);
            }
        }
    }

    @Test public void actualLensDockBecomesHorizontalInLandscapeAndRestoresConfiguredDock() {
        com.particlesdevs.photoncamera.ui.camera.views.LensZoomBarController lens =
                new com.particlesdevs.photoncamera.ui.camera.views.LensZoomBarController(
                        binding.cameraContainer, binding.lensZoomBar, binding.auxButtonsContainer,
                        binding.zoomSliderContainer, binding.zoomSlider, binding.zoomLockPill,
                        binding.zoomLockButton, mock(com.particlesdevs.photoncamera.capture.CaptureController.class),
                        mock(com.particlesdevs.photoncamera.ui.camera.viewmodel.CameraFragmentViewModel.class));
        for (int i = 0; i < 4; i++) {
            binding.auxButtonsContainer.addView(new View(binding.getRoot().getContext()),
                    new android.widget.LinearLayout.LayoutParams(36, 36));
        }
        preferences.when(PreferenceKeys::isAutoZoomSwitchOn).thenReturn(true);
        lens.applyPosition("right", false);
        binding.textureHolder.setOrientationLayoutChanged(lens::setLandscape);
        layout(360, 800);
        assertEquals(android.widget.LinearLayout.VERTICAL, binding.lensZoomBar.getOrientation());
        Rect original = bounds(R.id.lens_zoom_bar);
        for (int width : new int[]{640, 800}) {
            layout(width, 360);
            assertEquals(android.widget.LinearLayout.HORIZONTAL, binding.lensZoomBar.getOrientation());
            binding.zoomSliderContainer.setVisibility(View.VISIBLE);
            layout(width, 360);
            Rect available = bounds(R.id.camera_container);
            for (int id : new int[]{R.id.lens_zoom_bar, R.id.zoom_lock_pill, R.id.zoom_slider_container}) {
                assertTrue("clipped lens control " + bounds(id), available.contains(bounds(id)));
                assertFalse(Rect.intersects(bounds(id), bounds(R.id.layout_bottombar)));
            }
        }
        binding.zoomSliderContainer.setVisibility(View.GONE);
        layout(360, 800);
        assertEquals(android.widget.LinearLayout.VERTICAL, binding.lensZoomBar.getOrientation());
        assertEquals(original, bounds(R.id.lens_zoom_bar));
        assertEquals("right", org.robolectric.util.ReflectionHelpers.getField(lens, "configuredPosition"));
    }

    @Test public void actualManualToggleCorrectionUsesLandscapeBottomRatherThanSideRailTop() {
        layout(640, 360);
        CameraFragment fragment = new CameraFragment();
        fragment.cameraFragmentBinding = binding;
        View toggle = binding.getRoot().findViewById(R.id.open_close_manual);
        org.robolectric.util.ReflectionHelpers.setField(fragment, "manualToggle", toggle);
        org.robolectric.util.ReflectionHelpers.callInstanceMethod(fragment, "syncManualTogglePosition");
        assertTrue(toggle.getY() >= 0);
        assertTrue(toggle.getY() + toggle.getHeight() <= ((View) toggle.getParent()).getHeight());
    }

    @Test public void actualModeGeometryChangedInLandscapeRestoresItsCurrentPortraitAnchors() {
        CameraFragment fragment = mock(CameraFragment.class);
        fragment.cameraFragmentBinding = binding;
        fragment.displayAspectRatio = 16f / 9;
        CameraUIViewImpl ui = mock(CameraUIViewImpl.class, CALLS_REAL_METHODS);
        org.robolectric.util.ReflectionHelpers.setField(ui, "cameraFragment", fragment);
        for (com.particlesdevs.photoncamera.api.CameraMode mode :
                new com.particlesdevs.photoncamera.api.CameraMode[]{
                        com.particlesdevs.photoncamera.api.CameraMode.RAWVIDEO,
                        com.particlesdevs.photoncamera.api.CameraMode.PHOTO}) {
            layout(640, 360);
            org.robolectric.util.ReflectionHelpers.callInstanceMethod(ui, "toggleConstraints",
                    org.robolectric.util.ReflectionHelpers.ClassParameter.from(
                            com.particlesdevs.photoncamera.api.CameraMode.class, mode));
            assertEquals(R.id.layout_topbar,
                    ((androidx.constraintlayout.widget.ConstraintLayout.LayoutParams)
                            binding.cameraContainer.getLayoutParams()).topToBottom);
            layout(360, 640);
            androidx.constraintlayout.widget.ConstraintLayout.LayoutParams params =
                    (androidx.constraintlayout.widget.ConstraintLayout.LayoutParams) binding.cameraContainer.getLayoutParams();
            assertEquals(mode == com.particlesdevs.photoncamera.api.CameraMode.RAWVIDEO
                    ? R.id.textureHolder : -1, params.topToTop);
            assertEquals(mode == com.particlesdevs.photoncamera.api.CameraMode.RAWVIDEO
                    ? -1 : R.id.layout_topbar, params.topToBottom);
        }
    }

    @Test public void openFnOwnsOverlappingLensHitTargetAndClosingRestoresChromeLayer() {
        // Attach the real controls so View's deferred click queue runs; GL is a separate fixture.
        binding.textureHolder.removeView(binding.texture);
        org.robolectric.android.controller.ActivityController<android.app.Activity> lifecycle =
                org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup().visible();
        lifecycle.get().setContentView(binding.getRoot());
        try {
            View lensButton = new View(binding.getRoot().getContext());
            binding.auxButtonsContainer.addView(lensButton, new android.widget.LinearLayout.LayoutParams(200, 40));
            java.util.concurrent.atomic.AtomicInteger lensClicks = new java.util.concurrent.atomic.AtomicInteger();
            binding.lensZoomBar.setOnClickListener(v -> lensClicks.incrementAndGet());
            android.widget.Button option = new android.widget.Button(binding.getRoot().getContext());
            java.util.concurrent.atomic.AtomicInteger choices = new java.util.concurrent.atomic.AtomicInteger();
            option.setOnClickListener(v -> choices.incrementAndGet());
            binding.layoutViewfinder.captureQuickControls.addView(option,
                    new android.widget.LinearLayout.LayoutParams(-1, 120));
            binding.layoutViewfinder.captureQuickControls.setVisibility(View.VISIBLE);
            CameraFragment fragment = new CameraFragment();
            fragment.cameraFragmentBinding = binding;
            CameraUIView ui = mock(CameraUIView.class);
            when(ui.areQuickControlsVisible()).thenReturn(true);
            org.robolectric.util.ReflectionHelpers.setField(fragment, "mCameraUIView", ui);
            fragment.onQuickControlsVisibilityChanged();
            layout(640, 360);
            Rect lens = bounds(R.id.lens_zoom_bar);
            Rect optionRect = localBounds(option);
            assertTrue(optionRect.contains(lens.centerX(), lens.centerY()));
            assertTrue(binding.layoutViewfinder.getRoot().getZ() > binding.lensZoomBar.getZ());
            java.util.List<String> touches = new java.util.ArrayList<>();
            option.setOnTouchListener((v, event) -> { touches.add("option:" + event.getAction()); return false; });
            binding.layoutViewfinder.captureQuickControls.setOnTouchListener(
                    (v, event) -> { touches.add("fn:" + event.getAction()); return false; });
            binding.lensZoomBar.setOnTouchListener((v, event) -> { touches.add("lens:" + event.getAction()); return false; });
            for (int action : new int[]{android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP}) {
                android.view.MotionEvent event = android.view.MotionEvent.obtain(0, 10, action,
                        lens.centerX(), lens.centerY(), 0);
                try { assertTrue(binding.getRoot().dispatchTouchEvent(event)); }
                finally { event.recycle(); }
            }
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200));
            assertEquals("dispatch=" + touches + " option=" + optionRect + " lens=" + lens, 1, choices.get());
            assertEquals(0, lensClicks.get());
            binding.layoutViewfinder.captureQuickControls.setVisibility(View.GONE);
            when(ui.areQuickControlsVisible()).thenReturn(false);
            fragment.onQuickControlsVisibilityChanged();
            assertEquals(0f, binding.layoutViewfinder.getRoot().getTranslationZ(), 0f);
        } finally {
            lifecycle.pause().stop().destroy();
        }
    }
}
