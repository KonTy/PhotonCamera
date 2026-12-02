package com.particlesdevs.photoncamera.ui.camera;

import android.app.Application;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.appcompat.view.ContextThemeWrapper;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.widget.NestedScrollView;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.databinding.CameraFragmentBinding;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.settings.TunableInjector;
import com.particlesdevs.photoncamera.ui.camera.model.CameraFragmentModel;
import com.particlesdevs.photoncamera.ui.widget.MorphShapeDrawable;
import com.particlesdevs.photoncamera.ui.widget.RecordButtonDrawable;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedConstruction;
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
    private Settings settings;

    @Before public void inflateActualCameraLayout() {
        app = mockStatic(PhotonCamera.class);
        app.when(() -> PhotonCamera.getStringStatic(anyInt())).thenAnswer(
                call -> RuntimeEnvironment.getApplication().getString(call.getArgument(0)));
        settings = mock(Settings.class);
        app.when(PhotonCamera::getSettings).thenReturn(settings);
        preferences = mockStatic(PreferenceKeys.class);
        Context context = new ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_Photon_BaseApp);
        binding = CameraFragmentBinding.inflate(LayoutInflater.from(context));
        model = new CameraFragmentModel();
        model.setScreenAspectRatio(20f / 9);
        model.setViewfinderAspectRatio("3:4");
        model.setDummyAspectRatio("3:4");
        binding.setUimodel(model);
        binding.executePendingBindings();
        binding.settingsBar.animate().cancel();
        binding.settingsBar.setVisibility(View.INVISIBLE);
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
        return localBounds(binding.getRoot().findViewById(id));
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

    @Test public void externalPortraitBindingCannotOverwriteRetainedLandscapeGeometry() {
        model.setViewfinderAspectRatio("9:16");
        model.setDummyAspectRatio("9:16");
        layout(3168, 1440);
        Rect viewfinder = bounds(R.id.layout_viewfinder);
        Rect frame = bounds(R.id.viewfinder_frame);

        Configuration portrait = new Configuration(
                binding.getRoot().getResources().getConfiguration());
        portrait.orientation = Configuration.ORIENTATION_PORTRAIT;
        binding.getRoot().getResources().updateConfiguration(portrait, null);
        com.particlesdevs.photoncamera.ui.camera.binding.CustomBinding
                .setAspectRatio(binding.layoutViewfinder.getRoot(), "9:16");
        Configuration landscape = new Configuration(portrait);
        landscape.orientation = Configuration.ORIENTATION_LANDSCAPE;
        binding.getRoot().getResources().updateConfiguration(landscape, null);
        layout(3168, 1440);

        assertEquals(viewfinder, bounds(R.id.layout_viewfinder));
        assertEquals(frame, bounds(R.id.viewfinder_frame));
    }

    @Test public void realModeToggleCannotOverwriteRetainedLandscapeGeometryDuringTransientPortrait() {
        settings.aspect169 = true;
        settings.selectedMode = CameraMode.PHOTO;
        preferences.when(PreferenceKeys::getCameraModeOrdinal)
                .thenReturn(CameraMode.PHOTO.ordinal());
        CameraFragment fragment = mock(CameraFragment.class);
        fragment.cameraFragmentBinding = binding;
        fragment.displayAspectRatio = 2f;
        when(fragment.requireContext()).thenReturn(binding.getRoot().getContext());
        when(fragment.getString(anyInt())).thenAnswer(call ->
                binding.getRoot().getContext().getString(call.getArgument(0)));
        binding.getRoot().getContext()
                .getSharedPreferences("saved_camera_modes", Context.MODE_PRIVATE)
                .edit().clear().commit();
        View auto = binding.getRoot().findViewById(R.id.capture_auto_button);
        View quickControls = binding.getRoot().findViewById(R.id.capture_quick_controls);
        ((ViewGroup) auto.getParent()).removeView(auto);
        ((ViewGroup) quickControls.getParent()).removeView(quickControls);

        try (MockedStatic<TunableInjector> ignoredInjector = mockStatic(TunableInjector.class);
             MockedStatic<MorphShapeDrawable> morphs = mockStatic(MorphShapeDrawable.class);
             MockedConstruction<RecordButtonDrawable> ignoredRecords =
                     mockConstruction(RecordButtonDrawable.class)) {
            morphs.when(() -> MorphShapeDrawable.shutter(binding.getRoot().getContext()))
                    .thenReturn(mock(MorphShapeDrawable.class));
            CameraUIViewImpl ui = new CameraUIViewImpl(fragment);
            binding.invalidateAll();
            binding.executePendingBindings();
            layout(3168, 1440);
            Rect viewfinder = bounds(R.id.layout_viewfinder);
            Rect frame = bounds(R.id.viewfinder_frame);
            Rect container = bounds(R.id.camera_container);
            androidx.constraintlayout.widget.ConstraintLayout.LayoutParams viewfinderParams =
                    (androidx.constraintlayout.widget.ConstraintLayout.LayoutParams)
                            binding.layoutViewfinder.getRoot().getLayoutParams();
            androidx.constraintlayout.widget.ConstraintLayout.LayoutParams frameParams =
                    (androidx.constraintlayout.widget.ConstraintLayout.LayoutParams)
                            binding.getRoot().findViewById(R.id.viewfinder_frame).getLayoutParams();
            androidx.constraintlayout.widget.ConstraintLayout.LayoutParams containerParams =
                    (androidx.constraintlayout.widget.ConstraintLayout.LayoutParams)
                            binding.cameraContainer.getLayoutParams();
            String viewfinderRatio = viewfinderParams.dimensionRatio;
            String frameRatio = frameParams.dimensionRatio;
            int containerTopToTop = containerParams.topToTop;
            int containerTopToBottom = containerParams.topToBottom;

            Configuration transientPortrait = new Configuration(
                    binding.getRoot().getResources().getConfiguration());
            transientPortrait.orientation = Configuration.ORIENTATION_PORTRAIT;
            binding.getRoot().getResources().updateConfiguration(transientPortrait, null);
            ui.initModeState(CameraMode.VIDEO);
            binding.invalidateAll();
            binding.executePendingBindings();
            assertRetainedConstraints(viewfinderRatio, frameRatio,
                    containerTopToTop, containerTopToBottom);
            ui.initModeState(CameraMode.PHOTO);
            binding.invalidateAll();
            binding.executePendingBindings();
            assertRetainedConstraints(viewfinderRatio, frameRatio,
                    containerTopToTop, containerTopToBottom);
            assertEquals(viewfinder, bounds(R.id.layout_viewfinder));
            assertEquals(frame, bounds(R.id.viewfinder_frame));
            assertEquals(container, bounds(R.id.camera_container));

            Configuration landscape = new Configuration(transientPortrait);
            landscape.orientation = Configuration.ORIENTATION_LANDSCAPE;
            binding.getRoot().getResources().updateConfiguration(landscape, null);
            layout(3168, 1440);

            assertEquals(viewfinder, bounds(R.id.layout_viewfinder));
            assertEquals(frame, bounds(R.id.viewfinder_frame));
            assertEquals(container, bounds(R.id.camera_container));

            layout(360, 800);
            assertFalse(binding.textureHolder.isLandscapeLayout());
            assertEquals("9:16",
                    ((androidx.constraintlayout.widget.ConstraintLayout.LayoutParams)
                            binding.layoutViewfinder.getRoot().getLayoutParams()).dimensionRatio);
            assertEquals(360, bounds(R.id.layout_viewfinder).width());
            assertEquals(640, bounds(R.id.layout_viewfinder).height());
            ui.destroy();
        }
    }

    private void assertRetainedConstraints(String viewfinderRatio, String frameRatio,
                                           int containerTopToTop, int containerTopToBottom) {
        androidx.constraintlayout.widget.ConstraintLayout.LayoutParams viewfinder =
                (androidx.constraintlayout.widget.ConstraintLayout.LayoutParams)
                        binding.layoutViewfinder.getRoot().getLayoutParams();
        androidx.constraintlayout.widget.ConstraintLayout.LayoutParams frame =
                (androidx.constraintlayout.widget.ConstraintLayout.LayoutParams)
                        binding.getRoot().findViewById(R.id.viewfinder_frame).getLayoutParams();
        androidx.constraintlayout.widget.ConstraintLayout.LayoutParams container =
                (androidx.constraintlayout.widget.ConstraintLayout.LayoutParams)
                        binding.cameraContainer.getLayoutParams();
        assertEquals(viewfinderRatio, viewfinder.dimensionRatio);
        assertEquals(frameRatio, frame.dimensionRatio);
        assertEquals(containerTopToTop, container.topToTop);
        assertEquals(containerTopToBottom, container.topToBottom);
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
        android.graphics.RectF transformed = new android.graphics.RectF(0, 0, view.getWidth(), view.getHeight());
        for (View current = view; current != binding.textureHolder; current = (View) current.getParent()) {
            current.getMatrix().mapRect(transformed);
            View parent = (View) current.getParent();
            transformed.offset(current.getLeft() - parent.getScrollX(), current.getTop() - parent.getScrollY());
        }
        Rect rect = new Rect();
        transformed.roundOut(rect);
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

    @Test public void openFnAndLensHaveSeparateActualHitTargetsAndClosingRestoresChromeLayer() {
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
            View manualToggle = binding.getRoot().findViewById(R.id.open_close_manual);
            org.robolectric.util.ReflectionHelpers.setField(fragment, "manualToggle", manualToggle);
            org.robolectric.util.ReflectionHelpers.setField(fragment, "manualPanelRoot", binding.manualMode);
            Runnable settleChrome = () -> {
                settle(640, 360);
                org.robolectric.util.ReflectionHelpers.callInstanceMethod(fragment, "syncLensClusterOffset");
                settle(640, 360);
            };
            CameraUIView ui = mock(CameraUIView.class);
            when(ui.areQuickControlsVisible()).thenReturn(true);
            org.robolectric.util.ReflectionHelpers.setField(fragment, "mCameraUIView", ui);
            fragment.onQuickControlsVisibilityChanged();
            settleChrome.run();
            Rect lens = bounds(R.id.lens_zoom_bar);
            Rect optionRect = localBounds(option);
            Rect viewport = localBounds((View) binding.layoutViewfinder.captureQuickControls.getParent());
            Rect arrow = localBounds(manualToggle);
            assertFalse(Rect.intersects(viewport, lens));
            assertFalse("production correction must separate manual and lens", Rect.intersects(arrow, lens));
            assertFalse("Fn must respect the corrected manual target", Rect.intersects(viewport, arrow));
            assertTrue(viewport.contains(optionRect.centerX(), optionRect.centerY()));
            assertTrue(binding.layoutViewfinder.getRoot().getZ() > binding.lensZoomBar.getZ());
            java.util.List<String> touches = new java.util.ArrayList<>();
            option.setOnTouchListener((v, event) -> { touches.add("option:" + event.getAction()); return false; });
            binding.layoutViewfinder.captureQuickControls.setOnTouchListener(
                    (v, event) -> { touches.add("fn:" + event.getAction()); return false; });
            binding.lensZoomBar.setOnTouchListener((v, event) -> { touches.add("lens:" + event.getAction()); return false; });
            manualToggle.setOnTouchListener((v, event) -> { touches.add("manual:" + event.getAction()); return false; });
            for (int action : new int[]{android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP}) {
                android.view.MotionEvent event = android.view.MotionEvent.obtain(0, 10, action,
                        optionRect.centerX(), optionRect.centerY(), 0);
                try { assertTrue(binding.getRoot().dispatchTouchEvent(event)); }
                finally { event.recycle(); }
            }
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(200));
            assertEquals("dispatch=" + touches + " option=" + optionRect + " lens=" + lens, 1, choices.get());
            assertEquals(0, lensClicks.get());
            settleChrome.run();
            Rect currentLens = bounds(R.id.lens_zoom_bar);
            Rect currentArrow = localBounds(manualToggle);
            Rect currentViewport = localBounds((View) binding.layoutViewfinder.captureQuickControls.getParent());
            assertFalse(Rect.intersects(currentViewport, currentLens));
            assertFalse("production correction must remain stable", Rect.intersects(currentArrow, currentLens));
            assertFalse(Rect.intersects(currentViewport, currentArrow));
            tap(currentLens.centerX(), currentLens.centerY());
            assertEquals("dispatch=" + touches + " lens=" + currentLens + " manual=" + currentArrow
                    + " fn=" + currentViewport, 1, lensClicks.get());
            assertEquals(1, choices.get());
            binding.layoutViewfinder.captureQuickControls.setVisibility(View.GONE);
            when(ui.areQuickControlsVisible()).thenReturn(false);
            fragment.onQuickControlsVisibilityChanged();
            assertEquals(0f, binding.layoutViewfinder.getRoot().getTranslationZ(), 0f);
        } finally {
            lifecycle.pause().stop().destroy();
        }
    }

    private void settle(int width, int height) {
        for (int pass = 0; pass < 4; pass++) {
            layout(width, height);
            binding.textureHolder.syncQuickControlsViewport();
        }
    }

    private void tap(float x, float y) {
        for (int action : new int[]{android.view.MotionEvent.ACTION_DOWN, android.view.MotionEvent.ACTION_UP}) {
            android.view.MotionEvent event = android.view.MotionEvent.obtain(0, 10, action, x, y, 0);
            try { assertTrue(binding.getRoot().dispatchTouchEvent(event)); }
            finally { event.recycle(); }
        }
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
                .idleFor(java.time.Duration.ofMillis(200));
    }

    @Test public void fnManualBothOpenOrdersKeepRealSwipeAndOptionsReachableAcrossRotations() {
        binding.textureHolder.removeView(binding.texture);
        org.robolectric.android.controller.ActivityController<android.app.Activity> lifecycle =
                org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup().visible();
        lifecycle.get().setContentView(binding.getRoot());
        try {
            com.particlesdevs.photoncamera.circularbarlib.console.ManualModeConsoleImpl console =
                    (com.particlesdevs.photoncamera.circularbarlib.console.ManualModeConsoleImpl)
                            com.particlesdevs.photoncamera.circularbarlib.console.ManualModeConsoleImpl.newInstance();
            console.getManualModeModel().addObserver((observable, value) ->
                    binding.manualMode.setVisibility(console.isPanelVisible() ? View.VISIBLE : View.GONE));
            com.particlesdevs.photoncamera.ui.camera.viewmodel.CameraFragmentViewModel vm =
                    new com.particlesdevs.photoncamera.ui.camera.viewmodel.CameraFragmentViewModel(
                            RuntimeEnvironment.getApplication());
            CameraFragment swipeFragment = mock(CameraFragment.class);
            when(swipeFragment.getContext()).thenReturn(binding.getRoot().getContext());
            when(swipeFragment.getManualModeConsole()).thenReturn(console);
            when(swipeFragment.getCameraFragmentViewModel()).thenReturn(vm);
            when(swipeFragment.getTouchFocus()).thenReturn(mock(com.particlesdevs.photoncamera.control.TouchFocus.class));
            when(swipeFragment.findViewById(anyInt())).thenAnswer(
                    call -> binding.getRoot().findViewById(call.getArgument(0)));
            com.particlesdevs.photoncamera.control.Swipe swipe =
                    new com.particlesdevs.photoncamera.control.Swipe(swipeFragment);
            swipe.init();
            View arrow = binding.getRoot().findViewById(R.id.open_close_manual);
            CameraFragment geometry = new CameraFragment();
            geometry.cameraFragmentBinding = binding;
            org.robolectric.util.ReflectionHelpers.setField(geometry, "manualToggle", arrow);
            org.robolectric.util.ReflectionHelpers.setField(geometry, "manualPanelRoot", binding.manualMode);
            CameraUIView ui = mock(CameraUIView.class);
            when(ui.areQuickControlsVisible()).thenReturn(true);
            org.robolectric.util.ReflectionHelpers.setField(geometry, "mCameraUIView", ui);
            CameraQuickControlsView fn = binding.layoutViewfinder.captureQuickControls;
            android.widget.Button choice = new android.widget.Button(binding.getRoot().getContext());
            java.util.concurrent.atomic.AtomicInteger choices = new java.util.concurrent.atomic.AtomicInteger();
            choice.setOnClickListener(v -> choices.incrementAndGet());
            fn.addView(choice, new android.widget.LinearLayout.LayoutParams(-1, 48));
            ViewCompat.dispatchApplyWindowInsets(binding.textureHolder, new WindowInsetsCompat.Builder()
                    .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(24, 0, 0, 12))
                    .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(0, 0, 32, 0)).build());
            for (int rotation : new int[]{0, 1, 3, 0}) {
                org.robolectric.Shadows.shadowOf(lifecycle.get().getWindowManager().getDefaultDisplay())
                        .setRotation(rotation);
                int width = rotation == 0 ? 360 : 800, height = rotation == 0 ? 800 : 480;
                for (boolean manualFirst : new boolean[]{false, true}) {
                    fn.setVisibility(View.GONE);
                    console.setPanelVisibility(false);
                    vm.setSettingsBarVisible(false);
                    binding.settingsBar.setVisibility(View.INVISIBLE);
                    settle(width, height);
                    if (manualFirst) {
                        Rect arrowRect = bounds(R.id.open_close_manual);
                        tap(arrowRect.centerX(), arrowRect.centerY());
                        assertTrue(console.isPanelVisible());
                    }
                    fn.setVisibility(View.VISIBLE);
                    geometry.onQuickControlsVisibilityChanged();
                    settle(width, height);
                    org.robolectric.util.ReflectionHelpers.callInstanceMethod(geometry, "syncManualTogglePosition");
                    settle(width, height);
                    if (!manualFirst) {
                        Rect arrowRect = bounds(R.id.open_close_manual);
                        assertFalse(Rect.intersects(localBounds((View) fn.getParent()), arrowRect));
                        tap(arrowRect.centerX(), arrowRect.centerY());
                        assertTrue("real Swipe must open the manual panel, not an Fn tile", console.isPanelVisible());
                        org.robolectric.util.ReflectionHelpers.callInstanceMethod(geometry, "syncManualTogglePosition");
                        settle(width, height);
                    }
                    assertEquals(View.VISIBLE, ((View) fn.getParent()).getVisibility());
                    Rect viewport = localBounds((View) fn.getParent());
                    assertFalse(Rect.intersects(viewport, bounds(R.id.open_close_manual)));
                    assertFalse(Rect.intersects(viewport, bounds(R.id.manual_mode)));
                    assertFalse(Rect.intersects(viewport, bounds(R.id.lens_zoom_bar)));
                    int before = choices.get();
                    Rect choiceRect = localBounds(choice);
                    assertTrue(viewport.contains(choiceRect.centerX(), choiceRect.centerY()));
                    tap(choiceRect.centerX(), choiceRect.centerY());
                    assertEquals(before + 1, choices.get());
                    assertTrue(console.isPanelVisible());
                }
            }
        } finally {
            lifecycle.pause().stop().destroy();
        }
    }

    @Test public void transformedLegacyPanelLeavesScrollableFnBandAndManualTapDoesNotSelectFn() {
        binding.textureHolder.removeView(binding.texture);
        org.robolectric.android.controller.ActivityController<android.app.Activity> lifecycle =
                org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup().visible();
        lifecycle.get().setContentView(binding.getRoot());
        try {
            CameraQuickControlsView fn = binding.layoutViewfinder.captureQuickControls;
            android.widget.Button choice = new android.widget.Button(fn.getContext());
            java.util.concurrent.atomic.AtomicInteger choices = new java.util.concurrent.atomic.AtomicInteger();
            java.util.concurrent.atomic.AtomicInteger manual = new java.util.concurrent.atomic.AtomicInteger();
            choice.setOnClickListener(v -> choices.incrementAndGet());
            binding.getRoot().findViewById(R.id.open_close_manual).setOnClickListener(v -> manual.incrementAndGet());
            fn.addView(choice, new android.widget.LinearLayout.LayoutParams(-1, 600));
            fn.setVisibility(View.VISIBLE);
            CameraFragment fragment = new CameraFragment();
            fragment.cameraFragmentBinding = binding;
            CameraUIView ui = mock(CameraUIView.class);
            when(ui.areQuickControlsVisible()).thenReturn(true);
            org.robolectric.util.ReflectionHelpers.setField(fragment, "mCameraUIView", ui);
            fragment.onQuickControlsVisibilityChanged();
            binding.settingsBar.setVisibility(View.VISIBLE);
            binding.settingsBar.setScaleX(.9f);
            binding.settingsBar.setScaleY(.8f);
            binding.settingsBar.setRotation(5);
            binding.settingsBar.setTranslationY(-10);
            settle(360, 800);
            NestedScrollView scroll = (NestedScrollView) fn.getParent();
            assertEquals(View.VISIBLE, scroll.getVisibility());
            assertTrue(fn.getHeight() > scroll.getHeight());
            Rect viewport = localBounds(scroll);
            assertFalse(Rect.intersects(viewport, bounds(R.id.open_close_manual)));
            android.graphics.RectF panel = new android.graphics.RectF(0, 0,
                    binding.settingsBar.getWidth(), binding.settingsBar.getHeight());
            binding.settingsBar.getMatrix().mapRect(panel);
            panel.offset(binding.settingsBar.getLeft(), binding.settingsBar.getTop());
            Rect viewportInContainer = new Rect(viewport);
            Rect container = bounds(R.id.camera_container);
            viewportInContainer.offset(-container.left, -container.top);
            assertFalse(android.graphics.RectF.intersects(new android.graphics.RectF(viewportInContainer), panel));
            scroll.scrollTo(0, 1000);
            assertTrue(scroll.getScrollY() > 0);
            Rect arrow = bounds(R.id.open_close_manual);
            tap(arrow.centerX(), arrow.centerY());
            assertEquals(1, manual.get());
            assertEquals(0, choices.get());
        } finally {
            lifecycle.pause().stop().destroy();
        }
    }

    @Test public void noRoomSuppressesFnHitAndAccessibilitySurfaceButBackRetainsOpenPriority() {
        binding.textureHolder.removeView(binding.texture);
        org.robolectric.android.controller.ActivityController<android.app.Activity> lifecycle =
                org.robolectric.Robolectric.buildActivity(android.app.Activity.class).setup().visible();
        lifecycle.get().setContentView(binding.getRoot());
        try {
            CameraQuickControlsView fn = binding.layoutViewfinder.captureQuickControls;
            fn.addView(new View(fn.getContext()), new android.widget.LinearLayout.LayoutParams(-1, 600));
            fn.setVisibility(View.VISIBLE);
            settle(640, 360);
            assertTrue(fn.isShown());
            View frame = binding.getRoot().findViewById(R.id.viewfinder_frame);
            Rect image = bounds(R.id.viewfinder_frame);
            Rect container = bounds(R.id.camera_container);
            binding.settingsBar.setVisibility(View.VISIBLE);
            binding.settingsBar.setScaleX(1);
            binding.settingsBar.setScaleY(1);
            binding.settingsBar.layout(image.left - container.left, image.top - container.top,
                    image.right - container.left, image.bottom - container.top);
            new QuickControlsViewport().update(binding.textureHolder);
            View scroll = (View) fn.getParent();
            assertEquals(View.INVISIBLE, scroll.getVisibility());
            assertFalse(fn.isShown());
            assertFalse(fn.createAccessibilityNodeInfo().isVisibleToUser());
            CameraFragment fragment = new CameraFragment();
            fragment.cameraFragmentBinding = binding;
            CameraUIViewImpl ui = mock(CameraUIViewImpl.class, CALLS_REAL_METHODS);
            org.robolectric.util.ReflectionHelpers.setField(ui, "cameraFragment", fragment);
            org.robolectric.util.ReflectionHelpers.setField(ui, "mQuickControls", fn);
            org.robolectric.util.ReflectionHelpers.setField(fragment, "mCameraUIView", ui);
            assertTrue(ui.areQuickControlsVisible());
            Rect frameBefore = bounds(R.id.viewfinder_frame);
            fragment.onQuickControlsVisibilityChanged();
            androidx.activity.OnBackPressedCallback back =
                    org.robolectric.util.ReflectionHelpers.getField(fragment, "cameraBackCallback");
            assertTrue(back.isEnabled());
            back.handleOnBackPressed();
            assertFalse(ui.areQuickControlsVisible());
            assertEquals(View.GONE, scroll.getVisibility());
            assertEquals(View.VISIBLE, binding.settingsBar.getVisibility());
            assertEquals(frameBefore, bounds(R.id.viewfinder_frame));
            fn.setVisibility(View.VISIBLE);
            binding.settingsBar.setVisibility(View.INVISIBLE);
            new QuickControlsViewport().update(binding.textureHolder);
            settle(640, 360);
            assertEquals(View.VISIBLE, scroll.getVisibility());
            assertSame(frame, binding.getRoot().findViewById(R.id.viewfinder_frame));
            assertTrue(fn.isShown());
        } finally {
            lifecycle.pause().stop().destroy();
        }
    }

    @Test public void productionPreDrawReboundsTranslatedChromeBeforeAllowingTheFrame() {
        CameraQuickControlsView fn = binding.layoutViewfinder.captureQuickControls;
        fn.addView(new View(fn.getContext()), new android.widget.LinearLayout.LayoutParams(-1, 600));
        fn.setVisibility(View.VISIBLE);
        settle(360, 800);
        CameraFragment fragment = new CameraFragment();
        fragment.cameraFragmentBinding = binding;
        org.robolectric.util.ReflectionHelpers.setField(fragment, "lensClusterOffset", 0f);
        android.view.ViewTreeObserver.OnPreDrawListener preDraw =
                org.robolectric.util.ReflectionHelpers.getField(fragment, "lensOffsetCorrection");
        View arrow = binding.getRoot().findViewById(R.id.open_close_manual);
        arrow.setTranslationY(-100);
        assertFalse("a stale Fn hit surface must not be drawn", preDraw.onPreDraw());
        settle(360, 800);
        assertTrue(preDraw.onPreDraw());
        Rect viewport = localBounds((View) fn.getParent());
        Rect translatedArrow = bounds(R.id.open_close_manual);
        assertFalse(Rect.intersects(viewport, translatedArrow));
    }
}
