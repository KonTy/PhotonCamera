package com.particlesdevs.photoncamera.ui.camera;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;
import android.view.View;

import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.databinding.CameraFragmentBinding;
import com.particlesdevs.photoncamera.databinding.LayoutMainTopbarBinding;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.settings.SettingType;
import com.particlesdevs.photoncamera.settings.TunableInjector;
import com.particlesdevs.photoncamera.ui.camera.model.TopBarSettingsData;
import com.particlesdevs.photoncamera.ui.camera.views.FpsButton;
import com.particlesdevs.photoncamera.ui.camera.views.settingsbar.SettingsBarLayout;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;
import org.mockito.InOrder;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class VideoLabFpsUiTest {
    private MockedStatic<PhotonCamera> app;
    private MockedStatic<PreferenceKeys> preferences;
    private Settings settings;
    private CameraFragment fragment;
    private CaptureController capture;
    private FpsButton fps;
    private SettingsBarLayout quick;
    private CameraUIController controller;
    private final AtomicInteger normalIndex = new AtomicInteger(3);

    @Before public void setup() throws Exception {
        settings = mock(Settings.class);
        settings.selectedMode = CameraMode.VIDEO;
        app = mockStatic(PhotonCamera.class);
        app.when(PhotonCamera::getSettings).thenReturn(settings);
        preferences = mockStatic(PreferenceKeys.class);
        preferences.when(PreferenceKeys::isVideoLab).thenReturn(true);
        preferences.when(PreferenceKeys::getCameraModeOrdinal)
                .thenAnswer(call -> settings.selectedMode.ordinal());
        preferences.when(PreferenceKeys::getVideoLabFps).thenReturn("50");
        preferences.when(PreferenceKeys::getFpsMode).thenAnswer(call -> normalIndex.get());
        preferences.when(() -> PreferenceKeys.setFpsMode(anyInt())).thenAnswer(call -> {
            normalIndex.set(call.getArgument(0));
            return null;
        });
        fragment = mock(CameraFragment.class);
        capture = mock(CaptureController.class);
        fragment.captureController = capture;
        CameraFragmentBinding binding = mock(CameraFragmentBinding.class);
        LayoutMainTopbarBinding topbar = mock(LayoutMainTopbarBinding.class);
        fps = mock(FpsButton.class);
        quick = mock(SettingsBarLayout.class);
        setPublic(binding, "layoutTopbar", topbar);
        setPublic(binding, "settingsBar", quick);
        setPublic(topbar, "fpsToggleButton", fps);
        fragment.cameraFragmentBinding = binding;
        controller = new CameraUIController(fragment);
    }

    @After public void close() {
        preferences.close();
        app.close();
    }

    @Test public void activeLabTopbarCannotMutateNormalFpsOrPreview() {
        controller.onClick(topbarAction());
        preferences.verify(() -> PreferenceKeys.setFpsMode(anyInt()), never());
        verify(capture).hasIntervalCapture();
        verifyNoMoreInteractions(capture);
        verify(fragment).showSnackBar(any());
        assertEquals(3, normalIndex.get());
    }

    @Test public void activeLabQuickDispatchCannotMutateNormalFpsOrPreview() {
        controller.onChanged(quickAction(1));
        preferences.verify(() -> PreferenceKeys.setFpsMode(anyInt()), never());
        verifyNoInteractions(capture);
        verify(fragment).showSnackBar(any());
        assertEquals(3, normalIndex.get());
    }

    @Test public void selectedVideoGuardsBothActionsBeforeCachedCaptureModeCatchesUp() {
        settings.selectedMode = CameraMode.PHOTO;
        preferences.when(PreferenceKeys::getCameraModeOrdinal).thenReturn(CameraMode.VIDEO.ordinal());
        controller.onClick(topbarAction());
        controller.onChanged(quickAction(1));
        preferences.verify(() -> PreferenceKeys.setFpsMode(anyInt()), never());
        verify(capture).hasIntervalCapture();
        verifyNoMoreInteractions(capture);
    }

    @Test public void labOffTopbarStillCyclesNormalIndices() {
        preferences.when(PreferenceKeys::isVideoLab).thenReturn(false);
        controller.onClick(topbarAction());
        assertEquals(0, normalIndex.get());
        preferences.verify(() -> PreferenceKeys.setFpsMode(0));
        verify(capture).applyFpsRange();
        verify(fps).setFpsModeState(0);
        verify(fragment).updateSettingsBar();
    }

    @Test public void labOffQuickStillAppliesSelectedNormalIndex() {
        preferences.when(PreferenceKeys::isVideoLab).thenReturn(false);
        controller.onChanged(quickAction(2));
        assertEquals(2, normalIndex.get());
        verify(capture).applyFpsRange();
        verify(fps).setFpsModeState(2);
    }

    @Test public void photoRetainsBothNormalActionsEvenWhenLabIsSavedOn() {
        settings.selectedMode = CameraMode.PHOTO;
        controller.onClick(topbarAction());
        assertEquals(0, normalIndex.get());
        controller.onChanged(quickAction(1));
        assertEquals(1, normalIndex.get());
        verify(capture, times(2)).applyFpsRange();
        verify(fps).setFpsModeState(0);
        verify(fps).setFpsModeState(1);
        verify(fragment, never()).showSnackBar(any());
    }

    @Test public void labPresentationUsesActualLabRequestAndHidesQuickEntry() throws Exception {
        sync(CameraMode.VIDEO);
        verify(fps).setVideoLabFpsState("50");
        verify(fps, never()).setFpsModeState(anyInt());
        verify(quick).setChildVisibility(R.id.fps_entry_layout, View.GONE);
        preferences.verify(() -> PreferenceKeys.setFpsMode(anyInt()), never());
    }

    @Test public void customHighFpsBadgeAndBothDispatchGuardsPreserveNormalIndex() throws Exception {
        for (String requested : new String[]{"90", "100", "120", "240", "500", "1000"}) {
            preferences.when(PreferenceKeys::getVideoLabFps).thenReturn(requested);
            sync(CameraMode.VIDEO);
            verify(fps).setVideoLabFpsState(requested);
            controller.onClick(topbarAction());
            controller.onChanged(quickAction(1));
            assertEquals(3, normalIndex.get());
        }
        preferences.verify(() -> PreferenceKeys.setFpsMode(anyInt()), never());
        verify(capture, never()).applyFpsRange();
        preferences.when(PreferenceKeys::isVideoLab).thenReturn(false);
        sync(CameraMode.VIDEO);
        verify(fps).setFpsModeState(3);
    }

    @Test public void settingsReturnWithLabOffRestoresNormalPresentation() throws Exception {
        sync(CameraMode.VIDEO);
        preferences.when(PreferenceKeys::isVideoLab).thenReturn(false);
        sync(CameraMode.VIDEO);
        verify(fps).setFpsModeState(3);
        preferences.verify(() -> PreferenceKeys.setFpsMode(anyInt()), never());
    }

    @Test public void photoTransitionRestoresNormalPresentationWithLabStillOn() throws Exception {
        sync(CameraMode.VIDEO);
        sync(CameraMode.PHOTO);
        verify(fps).setFpsModeState(3);
        verify(fps, times(1)).setVideoLabFpsState("50");
    }

    @Test public void labBadgeDisablesAndRestoresOriginalWidgetState() {
        Context context = mock(Context.class);
        Resources resources = mock(Resources.class);
        FpsButton button = mock(FpsButton.class, CALLS_REAL_METHODS);
        when(button.getContext()).thenReturn(context);
        when(button.getResources()).thenReturn(resources);
        when(button.getTextSize()).thenReturn(18f);
        when(button.getPaddingLeft()).thenReturn(4);
        when(button.getPaddingTop()).thenReturn(5);
        when(button.getPaddingRight()).thenReturn(6);
        when(button.getPaddingBottom()).thenReturn(7);
        when(button.getContentDescription()).thenReturn("original");
        when(context.getString(R.string.video_lab_fps_settings_indicator, "50"))
                .thenReturn("Lab 50 fps; change in Settings");
        when(context.getString(R.string.video_lab_fps_badge, "50")).thenReturn("LAB\n50");
        try (MockedStatic<ContextCompat> icons = mockStatic(ContextCompat.class);
             MockedStatic<ViewCompat> tooltips = mockStatic(ViewCompat.class)) {
            icons.when(() -> ContextCompat.getDrawable(context, R.drawable.fps60_select_24px))
                    .thenReturn(mock(Drawable.class));
            button.setVideoLabFpsState("50");
            verify(button).setEnabled(false);
            verify(button).setText("LAB\n50");
            verify(button).setContentDescription("Lab 50 fps; change in Settings");
            tooltips.verify(() -> ViewCompat.setTooltipText(button, "Lab 50 fps; change in Settings"));
            button.setFpsModeState(3);
            verify(button).setEnabled(true);
            verify(button).setText("");
            verify(button).setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, 18f);
            verify(button).setPadding(4, 5, 6, 7);
            verify(button).setContentDescription("original");
        }
    }

    @Test public void normalRefreshHidesAfterModeResetAndRestoresRowWhenLabTurnsOff() throws Exception {
        CameraUIViewImpl ui = mock(CameraUIViewImpl.class, CALLS_REAL_METHODS);
        ui.enableQuadRes = true;
        Field owner = CameraUIViewImpl.class.getDeclaredField("cameraFragment");
        owner.setAccessible(true);
        owner.set(ui, fragment);
        Field quickModes = CameraUIViewImpl.class.getDeclaredField("mQuickModes");
        quickModes.setAccessible(true);
        quickModes.set(ui, QuickModeOrder.load(null, CameraMode.VIDEO));
        Field picker = CameraUIViewImpl.class.getDeclaredField("mModePicker");
        picker.setAccessible(true);
        picker.set(ui, mock(com.particlesdevs.photoncamera.ui.camera.views.modeswitcher.wefika.horizontalpicker.HorizontalPicker.class));
        Field topbar = CameraUIViewImpl.class.getDeclaredField("topbar");
        topbar.setAccessible(true);
        topbar.set(ui, fragment.cameraFragmentBinding.layoutTopbar);
        CameraModeState state = mock(CameraModeState.class);
        Field current = CameraUIViewImpl.class.getDeclaredField("currentState");
        current.setAccessible(true);
        current.set(ui, state);
        doAnswer(call -> {
            quick.setChildVisibility(R.id.fps_entry_layout, View.VISIBLE);
            return null;
        }).when(state).reConfigureModeViews(CameraMode.VIDEO);
        doNothing().when(ui).resetCaptureProgressBar();
        preferences.when(PreferenceKeys::getCameraModeOrdinal).thenReturn(CameraMode.VIDEO.ordinal());
        try (MockedStatic<TunableInjector> injector = mockStatic(TunableInjector.class)) {
            ui.refresh(true);
            InOrder order = inOrder(state, quick, fps);
            order.verify(state).reConfigureModeViews(CameraMode.VIDEO);
            order.verify(quick).setChildVisibility(R.id.fps_entry_layout, View.VISIBLE);
            order.verify(fps).setVideoLabFpsState("50");
            order.verify(quick).setChildVisibility(R.id.fps_entry_layout, View.GONE);
            preferences.when(PreferenceKeys::isVideoLab).thenReturn(false);
            ui.refresh(true);
            order.verify(state).reConfigureModeViews(CameraMode.VIDEO);
            order.verify(quick).setChildVisibility(R.id.fps_entry_layout, View.VISIBLE);
            order.verify(fps).setFpsModeState(3);
        }
        preferences.verify(() -> PreferenceKeys.setFpsMode(anyInt()), never());
        verify(capture, times(2)).hasIntervalCapture();
        verifyNoMoreInteractions(capture);
    }

    private void sync(CameraMode mode) throws Exception {
        CameraUIViewImpl ui = mock(CameraUIViewImpl.class, CALLS_REAL_METHODS);
        Field owner = CameraUIViewImpl.class.getDeclaredField("cameraFragment");
        owner.setAccessible(true);
        owner.set(ui, fragment);
        Method sync = CameraUIViewImpl.class.getDeclaredMethod("syncFpsButton", CameraMode.class);
        sync.setAccessible(true);
        sync.invoke(ui, mode);
    }

    private View topbarAction() {
        View button = mock(View.class);
        when(button.getId()).thenReturn(R.id.fps_toggle_button);
        return button;
    }

    private TopBarSettingsData<SettingType, Integer> quickAction(int index) {
        return new TopBarSettingsData<>(SettingType.FPS_60, index);
    }

    private static void setPublic(Object owner, String field, Object value) throws Exception {
        Field target = owner.getClass().getField(field);
        target.setAccessible(true);
        target.set(owner, value);
    }
}
