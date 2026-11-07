package com.particlesdevs.photoncamera.ui.camera;

import android.widget.ImageButton;
import android.widget.TextView;
import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.databinding.CameraFragmentBinding;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.settings.TunableInjector;
import com.particlesdevs.photoncamera.ui.camera.views.modeswitcher.wefika.horizontalpicker.HorizontalPicker;
import com.particlesdevs.photoncamera.ui.widget.MorphShapeDrawable;
import com.particlesdevs.photoncamera.ui.widget.RecordButtonDrawable;
import com.particlesdevs.photoncamera.util.Log;
import com.particlesdevs.photoncamera.util.Utilities;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedConstruction;
import org.mockito.MockedStatic;
import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class ShutterAccessibilityTest {
    private MockedStatic<PhotonCamera> app;
    private MockedStatic<PreferenceKeys> preferences;
    private MockedStatic<TunableInjector> injector;
    private MockedStatic<MorphShapeDrawable> morphs;
    private MockedStatic<Utilities> utilities;
    private MockedStatic<Log> logging;
    private MockedConstruction<RecordButtonDrawable> records;
    private final AtomicInteger saved = new AtomicInteger(CameraMode.VIDEO.ordinal());
    private final AtomicReference<CharSequence> description = new AtomicReference<>("Shutter Button");
    private final ArrayDeque<Runnable> posts = new ArrayDeque<>();
    private Settings settings;
    private CameraFragment fragment;
    private CaptureController capture;
    private ImageButton shutter;
    private HorizontalPicker picker;
    private HorizontalPicker.OnItemSelected selected;
    private CameraUIViewImpl ui;

    @Before public void setup() throws Exception {
        app = mockStatic(PhotonCamera.class);
        app.when(() -> PhotonCamera.getStringStatic(anyInt())).thenAnswer(call -> "resource-" + call.getArgument(0));
        settings = mock(Settings.class);
        settings.selectedMode = CameraMode.VIDEO;
        app.when(PhotonCamera::getSettings).thenReturn(settings);
        preferences = mockStatic(PreferenceKeys.class);
        preferences.when(PreferenceKeys::getCameraModeOrdinal).thenAnswer(call -> saved.get());
        preferences.when(() -> PreferenceKeys.setCameraModeOrdinal(anyInt())).thenAnswer(call -> {
            saved.set(call.getArgument(0)); return null;
        });
        preferences.when(PreferenceKeys::getCameraID).thenReturn("2");
        injector = mockStatic(TunableInjector.class);
        morphs = mockStatic(MorphShapeDrawable.class);
        morphs.when(() -> MorphShapeDrawable.shutter(any())).thenReturn(mock(MorphShapeDrawable.class));
        utilities = mockStatic(Utilities.class);
        logging = mockStatic(Log.class);
        records = mockConstruction(RecordButtonDrawable.class);
        fragment = mock(CameraFragment.class, RETURNS_DEEP_STUBS);
        fragment.displayAspectRatio = 2f;
        wire(fragment, "activity");
        capture = mock(CaptureController.class);
        fragment.captureController = capture;
        when(fragment.getString(R.string.take_photo_desc)).thenReturn("Take photo");
        when(fragment.getString(R.string.record_video_desc)).thenReturn("Record video");
        when(fragment.getString(R.string.stop_recording_desc)).thenReturn("Stop recording");
        doAnswer(call -> { settings.selectedMode = CameraMode.valueOf(saved.get()); return null; })
                .when(capture).restartCamera();
        CameraFragmentBinding binding = mock(CameraFragmentBinding.class, RETURNS_DEEP_STUBS);
        fragment.cameraFragmentBinding = binding;
        when(binding.getRoot().findViewById(R.id.video_recording_info)).thenReturn(mock(TextView.class));
        when(binding.getRoot().findViewById(R.id.capture_quick_controls)).thenReturn(null);
        when(binding.getRoot().findViewById(R.id.capture_configuration_hud)).thenReturn(null);
        Object topbar = wire(binding, "layoutTopbar");
        wire(topbar, "fpsToggleButton");
        wire(binding, "settingsBar");
        Object viewfinder = wire(binding, "layoutViewfinder");
        wire(viewfinder, "frameTimer");
        wire(viewfinder, "captureProgressBar");
        Object bottom = wire(binding, "layoutBottombar");
        Object buttons = wire(bottom, "bottomButtons");
        wire(buttons, "processingProgressBar");
        shutter = (ImageButton) wire(buttons, "shutterButton");
        when(shutter.getContentDescription()).thenAnswer(call -> description.get());
        doAnswer(call -> { description.set(call.getArgument(0)); return null; })
                .when(shutter).setContentDescription(any());
        when(shutter.post(any())).thenAnswer(call -> { posts.add(call.getArgument(0)); return true; });
        Object switcher = wire(bottom, "modeSwitcher");
        picker = (HorizontalPicker) wire(switcher, "modePickerView");
        doAnswer(call -> { selected = call.getArgument(0); return null; })
                .when(picker).setOnItemSelectedListener(any());
        ui = new CameraUIViewImpl(fragment);
        ui.setCameraUIEventsListener(new CameraUIController(fragment));
        flush();
        assertEquals("Record video", description.get());
    }

    @After public void close() {
        if (records != null) records.close();
        if (logging != null) logging.close();
        if (utilities != null) utilities.close();
        if (morphs != null) morphs.close();
        if (injector != null) injector.close();
        if (preferences != null) preferences.close();
        if (app != null) app.close();
    }

    private Object wire(Object owner, String name) throws Exception {
        Field field = owner.getClass().getField(name);
        field.setAccessible(true);
        Object value = mock(field.getType(), RETURNS_DEEP_STUBS);
        field.set(owner, value);
        return value;
    }

    private void flush() { while (!posts.isEmpty()) posts.remove().run(); }

    @Test public void landscapeRecordingCallbackStillPublishesAccessibleStopAndRecordLabels() throws Exception {
        CameraLayout holder = (CameraLayout) wire(fragment.cameraFragmentBinding, "textureHolder");
        when(holder.isLandscapeLayout()).thenReturn(true);
        ui.setShutterRecording(true);
        flush();
        assertEquals("Stop recording", shutter.getContentDescription());
        ui.setShutterRecording(false);
        flush();
        assertEquals("Record video", shutter.getContentDescription());
        verify(capture, never()).VideoStart();
    }

    @Test public void genuinePhotoCommitRestoresLabelWithoutPressingShutter() {
        selected.onItemSelected(0);
        flush();
        assertEquals(CameraMode.PHOTO.ordinal(), saved.get());
        assertEquals(CameraMode.PHOTO, settings.selectedMode);
        assertEquals("Take photo", shutter.getContentDescription());
        verify(capture).restartCamera();
        verify(capture, never()).VideoStart();
        verify(capture, never()).takePicture();
    }

    @Test public void allStillModeStatesAndRefreshRestorePhotoLabel() {
        for (CameraMode mode : new CameraMode[]{CameraMode.PHOTO, CameraMode.MOTION, CameraMode.NIGHT}) {
            saved.set(mode.ordinal());
            settings.selectedMode = mode;
            ui.initModeState(mode);
            assertEquals("Take photo", description.get());
            shutter.setContentDescription("Record video");
            ui.refresh(true);
            flush();
            assertEquals("Take photo", description.get());
        }
    }

    @Test public void queuedOldVideoLabelCannotOverwriteRenderedPhotoDuringCacheLag() {
        ui.setShutterRecording(false);
        ui.initModeState(CameraMode.PHOTO);
        assertEquals(CameraMode.VIDEO, settings.selectedMode);
        flush();
        assertEquals("Take photo", description.get());
    }

    @Test public void queuedPhotoRecordingCallbackCannotOverwriteNewVideoDuringCacheLag() {
        saved.set(CameraMode.PHOTO.ordinal());
        settings.selectedMode = CameraMode.PHOTO;
        ui.initModeState(CameraMode.PHOTO);
        ui.setShutterRecording(false);
        ui.initModeState(CameraMode.VIDEO);
        assertEquals("Record video", description.get());
        flush();
        assertEquals("Record video", description.get());
        settings.selectedMode = CameraMode.VIDEO;
        saved.set(CameraMode.VIDEO.ordinal());
        ui.refresh(true);
        flush();
        assertEquals("Record video", description.get());
    }

    @Test public void callbacksInPhotoCannotLabelItAsVideoOrStopRecording() {
        selected.onItemSelected(0);
        clearInvocations(shutter);
        ui.setShutterRecording(false);
        flush();
        assertEquals("Take photo", description.get());
        ui.setShutterRecording(true);
        flush();
        assertEquals("Take photo", description.get());
        verify(shutter, never()).setActivated(anyBoolean());
        verify(shutter, never()).setClickable(anyBoolean());
    }

    @Test public void videoRecordingAndStoppedLabelsKeepLatestGenerationAndControls() {
        ui.setShutterRecording(false);
        ui.setShutterRecording(true);
        posts.remove().run();
        assertEquals("Record video", description.get());
        posts.remove().run();
        assertEquals("Stop recording", description.get());
        verify(shutter).setActivated(false);
        verify(shutter, atLeastOnce()).setClickable(true);
        ui.setShutterRecording(false);
        flush();
        assertEquals("Record video", description.get());
    }

    @Test public void activeVideoRefreshRetainsStopLabel() {
        capture.mIsRecordingVideo = true;
        ui.refresh(true);
        flush();
        assertEquals("Stop recording", description.get());
        capture.mIsRecordingVideo = false;
        ui.refresh(true);
        flush();
        assertEquals("Record video", description.get());
    }

    @Test public void ownedPhotoRejectionKeepsVideoLabelAndSavedMode() {
        when(capture.hasOwnedVideoAttempt()).thenReturn(true);
        selected.onItemSelected(0);
        flush();
        assertEquals(CameraMode.VIDEO.ordinal(), saved.get());
        assertEquals("Record video", description.get());
        verify(picker, atLeastOnce()).setSelectedItem(1);
        verify(capture, never()).restartCamera();
    }

    @Test public void secondControllerGuardRestoresVideoLabelAfterStagedPhoto() {
        when(capture.hasOwnedVideoAttempt()).thenReturn(false, true);
        selected.onItemSelected(0);
        flush();
        assertEquals(CameraMode.VIDEO.ordinal(), saved.get());
        assertEquals("Record video", description.get());
        verify(capture, never()).restartCamera();
    }

    @Test public void existingUnlimitedAndRawVideoRecordingLabelsRemainUnchanged() {
        for (CameraMode mode : new CameraMode[]{CameraMode.UNLIMITED, CameraMode.RAWVIDEO}) {
            saved.set(mode.ordinal());
            settings.selectedMode = mode;
            ui.initModeState(mode);
            flush();
            assertEquals("Record video", description.get());
            ui.setShutterRecording(true);
            flush();
            assertEquals("Stop recording", description.get());
        }
    }

    private void reinitializePicker() throws Exception {
        Method init = CameraUIViewImpl.class.getDeclaredMethod("initModeSwitcher");
        init.setAccessible(true);
        init.invoke(ui);
    }

    @Test public void absentLegacyLayoutIsNotMigratedAndSavedNightBackendIsPreserved() throws Exception {
        saved.set(CameraMode.NIGHT.ordinal());
        settings.selectedMode = CameraMode.NIGHT;
        AtomicReference<String> quick = new AtomicReference<>();
        preferences.when(PreferenceKeys::getQuickModes).thenAnswer(call -> quick.get());
        preferences.when(() -> PreferenceKeys.setQuickModes(anyString())).thenAnswer(call -> {
            quick.set(call.getArgument(0)); return null;
        });
        reinitializePicker();
        assertNull(quick.get());
        preferences.verify(() -> PreferenceKeys.setQuickModes(anyString()), never());
        assertEquals(4, saved.get());
        assertEquals(CameraMode.NIGHT, settings.selectedMode);
        verify(picker, atLeastOnce()).setSelectedItem(0);
        verify(picker, atLeastOnce()).setSaveEnabled(false);
        verify(capture, never()).restartCamera();
        assertFalse(ui.quickModes().modes().contains(CameraMode.MOTION));
    }

    @Test public void invalidLayoutIsReportedAndNotSilentlyOverwritten() throws Exception {
        preferences.clearInvocations();
        preferences.when(PreferenceKeys::getQuickModes).thenReturn("v1:PHOTO,VIDEO,MORE");
        reinitializePicker();
        assertEquals("v1:PHOTO,VIDEO", ui.quickModes().save());
        app.verify(() -> PhotonCamera.showToast(R.string.mode_management_invalid));
        preferences.verify(() -> PreferenceKeys.setQuickModes(anyString()), never());
        assertEquals(5, saved.get());
        verify(capture, never()).restartCamera();
    }

    @Test public void wrongPreferenceTypeIsReportedWithoutOverwritingStoredData() throws Exception {
        preferences.clearInvocations();
        preferences.when(PreferenceKeys::getQuickModes).thenThrow(new ClassCastException("not a string"));
        reinitializePicker();
        app.verify(() -> PhotonCamera.showToast(R.string.mode_management_invalid));
        preferences.verify(() -> PreferenceKeys.setQuickModes(anyString()), never());
        assertEquals(5, saved.get());
    }

    @Test public void migrationDoesNotWriteLayoutDuringRecorderOwnership() throws Exception {
        preferences.clearInvocations();
        when(capture.hasOwnedVideoAttempt()).thenReturn(true);
        reinitializePicker();
        preferences.verify(() -> PreferenceKeys.setQuickModes(anyString()), never());
        assertEquals(5, saved.get());
        verify(capture, never()).restartCamera();
    }
}
