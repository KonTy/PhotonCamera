package com.particlesdevs.photoncamera.ui.camera;

import android.app.Application;
import android.content.Context;
import android.graphics.Rect;
import android.view.LayoutInflater;
import android.view.View;

import androidx.appcompat.view.ContextThemeWrapper;
import androidx.constraintlayout.widget.ConstraintLayout;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.databinding.CameraFragmentBinding;
import com.particlesdevs.photoncamera.databinding.LayoutMainTopbarBinding;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.ui.camera.model.CameraFragmentModel;

import org.junit.Test;
import org.junit.Before;
import org.junit.After;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.lang.reflect.Method;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.anyInt;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class ModeLayoutGeometryTest {
    private MockedStatic<PhotonCamera> photon;

    @Before public void initialisePreferenceResourceNames() {
        photon = mockStatic(PhotonCamera.class);
        photon.when(() -> PhotonCamera.getStringStatic(anyInt())).thenAnswer(
                call -> RuntimeEnvironment.getApplication().getString(call.getArgument(0)));
    }

    @After public void closeApplicationStub() {
        photon.close();
    }

    @Test public void photoVideoControlsKeepBoundsWithAndWithoutQuadAndFlash() {
        try (MockedStatic<PreferenceKeys> preferences = mockStatic(PreferenceKeys.class)) {
            for (boolean quadAvailable : new boolean[]{false, true}) {
              for (int width : new int[]{320, 411, 600, 900}) {
                for (boolean rtl : new boolean[]{false, true}) {
                    Context context = new ContextThemeWrapper(RuntimeEnvironment.getApplication(),
                            R.style.Theme_Photon_BaseApp);
                    LayoutMainTopbarBinding binding = LayoutMainTopbarBinding.inflate(
                            LayoutInflater.from(context));
                    binding.setUimodel(new CameraFragmentModel());
                    binding.getRoot().setLayoutDirection(rtl ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
                    binding.setTimerVisible(true);
                    binding.setQuadAvailable(quadAvailable);
                    binding.setQuadVisible(true);
                    binding.setFpsVisible(false);
                    binding.setFlashVisible(true);
                    layout(binding, width);
                    Rect timer = bounds(binding.countdownTimerButton);
                    Rect quad = bounds(binding.quadResToggleButton);
                    Rect grid = bounds(binding.gridToggleButton);
                    Rect flash = bounds(binding.flashButton);
                    int height = binding.getRoot().getMeasuredHeight();
                    assertTrue(height > 0);
                    assertTrue(timer.width() > 0);
                    for (int transition = 0; transition < 10; transition++) {
                        boolean video = transition % 2 == 0;
                        binding.setTimerVisible(!video);
                        binding.setFpsVisible(video);
                        binding.setQuadVisible(!video && transition % 3 == 0);
                        binding.setFlashVisible(transition % 3 != 0);
                        layout(binding, width);
                        assertEquals(height, binding.getRoot().getMeasuredHeight());
                        assertEquals(timer, bounds(binding.countdownTimerButton));
                        assertEquals(timer, bounds(binding.fpsToggleButton));
                        assertEquals(quad, bounds(binding.quadResToggleButton));
                        assertEquals(grid, bounds(binding.gridToggleButton));
                        assertEquals(flash, bounds(binding.flashButton));
                        for (int rotation : new int[]{0, 90, 180, 270}) {
                            binding.getUimodel().setOrientation(rotation);
                            layout(binding, width);
                            assertEquals(height, binding.getRoot().getMeasuredHeight());
                            assertEquals(timer, bounds(binding.countdownTimerButton));
                            assertEquals(timer, bounds(binding.fpsToggleButton));
                            assertEquals(grid, bounds(binding.gridToggleButton));
                        }
                        assertEquals(video ? View.INVISIBLE : View.VISIBLE, binding.countdownTimerButton.getVisibility());
                        assertEquals(video ? View.VISIBLE : View.INVISIBLE, binding.fpsToggleButton.getVisibility());
                    }
                }
              }
            }
        }
    }

    @Test public void modeSpecificButtonsKeepOriginalClickTargetsAndInactiveControlIsInvisible() {
        try (MockedStatic<PreferenceKeys> preferences = mockStatic(PreferenceKeys.class)) {
            Context context = new ContextThemeWrapper(RuntimeEnvironment.getApplication(),
                    R.style.Theme_Photon_BaseApp);
            LayoutMainTopbarBinding binding = LayoutMainTopbarBinding.inflate(LayoutInflater.from(context));
            View.OnClickListener listener = mock(View.OnClickListener.class);
            binding.setTopBarClickListener(listener);
            binding.setTimerVisible(true);
            binding.setFpsVisible(false);
            layout(binding, 411);
            assertEquals(View.VISIBLE, binding.countdownTimerButton.getVisibility());
            binding.countdownTimerButton.performClick();
            verify(listener).onClick(binding.countdownTimerButton);
            binding.setTimerVisible(false);
            binding.setFpsVisible(true);
            layout(binding, 411);
            binding.fpsToggleButton.performClick();
            verify(listener).onClick(binding.fpsToggleButton);
            assertEquals(View.INVISIBLE, binding.countdownTimerButton.getVisibility());
            assertFalse(binding.countdownTimerButton.isShown());
        }
    }

    @Test public void realModeConstraintMethodKeepsSavedPhotoEnvelopeAndAnchorsWithoutPreferenceWrites() throws Exception {
        Settings settings = mock(Settings.class);
        photon.when(PhotonCamera::getSettings).thenReturn(settings);
        try (MockedStatic<PreferenceKeys> preferences = mockStatic(PreferenceKeys.class)) {
            for (boolean wide : new boolean[]{false, true}) {
                settings.aspect169 = wide;
                for (float displayAspect : new float[]{4f / 3, 16f / 9, 22f / 9}) {
                    CameraFragment fragment = mock(CameraFragment.class);
                    CameraFragmentBinding binding = mock(CameraFragmentBinding.class);
                    fragment.cameraFragmentBinding = binding;
                    fragment.displayAspectRatio = displayAspect;
                    CameraFragmentModel model = new CameraFragmentModel();
                    String dummy = wide && displayAspect > 16f / 9
                            ? String.valueOf(1f / ((4f / 3 + 16f / 9) / 2)) : "3:4";
                    model.setDummyAspectRatio(dummy);
                    when(binding.getUimodel()).thenReturn(model);
                    CameraLayout holder = new CameraLayout(RuntimeEnvironment.getApplication());
                    ConstraintLayout container = new ConstraintLayout(RuntimeEnvironment.getApplication());
                    container.setId(R.id.camera_container);
                    ConstraintLayout.LayoutParams params = new ConstraintLayout.LayoutParams(0, 0);
                    params.topToBottom = R.id.layout_topbar;
                    holder.addView(container, params);
                    ReflectionHelpers.setField(binding, "textureHolder", holder);
                    CameraUIViewImpl ui = mock(CameraUIViewImpl.class, CALLS_REAL_METHODS);
                    ReflectionHelpers.setField(ui, "cameraFragment", fragment);
                    Method toggle = CameraUIViewImpl.class.getDeclaredMethod("toggleConstraints", CameraMode.class);
                    toggle.setAccessible(true);
                    for (int i = 0; i < 10; i++) {
                        toggle.invoke(ui, i % 2 == 0 ? CameraMode.PHOTO : CameraMode.VIDEO);
                        assertEquals(wide ? "9:16" : "3:4", model.getViewfinderAspectRatio());
                        assertEquals(dummy, model.getDummyAspectRatio());
                        assertEquals(R.id.layout_topbar, params.topToBottom);
                        assertEquals(ConstraintLayout.LayoutParams.UNSET, params.topToTop);
                        assertEquals(wide, settings.aspect169);
                    }
                }
            }
            preferences.verifyNoInteractions();
        }
    }

    private static void layout(LayoutMainTopbarBinding binding, int width) {
        binding.executePendingBindings();
        View root = binding.getRoot();
        root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.AT_MOST));
        root.layout(0, 0, root.getMeasuredWidth(), root.getMeasuredHeight());
    }

    private static Rect bounds(View view) {
        return new Rect(view.getLeft(), view.getTop(), view.getRight(), view.getBottom());
    }
}
