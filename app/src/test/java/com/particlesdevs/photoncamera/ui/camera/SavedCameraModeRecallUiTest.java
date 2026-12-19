package com.particlesdevs.photoncamera.ui.camera;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.ImageFormat;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.os.Build;
import android.util.Range;
import android.util.Size;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.capture.SuperSteadyCaptureSpec;
import com.particlesdevs.photoncamera.capture.ZoomController;
import com.particlesdevs.photoncamera.circularbarlib.api.ManualModeConsole;
import com.particlesdevs.photoncamera.circularbarlib.control.ManualParamModel;
import com.particlesdevs.photoncamera.manual.ParamController;
import com.particlesdevs.photoncamera.settings.*;
import com.particlesdevs.photoncamera.ui.camera.data.CameraLensData;
import com.particlesdevs.photoncamera.ui.camera.views.modeswitcher.wefika.horizontalpicker.HorizontalPicker;
import java.lang.reflect.Field;
import java.util.Collections;
import java.util.EnumMap;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class SavedCameraModeRecallUiTest {
    private MockedStatic<PhotonCamera> application;
    private MockedStatic<PreferenceKeys> keys;
    private SharedPreferences active, saved;
    private CameraUIViewImpl ui;
    private CaptureController camera;
    private ManualParamModel manual;
    private SavedCameraMode mode;
    private CameraCharacteristics previousCharacteristics;
    private String previousFingerprint;
    private boolean pending, applying;

    @Before public void setup() throws Exception {
        previousFingerprint = Build.FINGERPRINT;
        Context resources = RuntimeEnvironment.getApplication();
        active = resources.getSharedPreferences("ui-recall-active", Context.MODE_PRIVATE);
        saved = resources.getSharedPreferences("ui-recall-saved", Context.MODE_PRIVATE);
        application = mockStatic(PhotonCamera.class);
        application.when(() -> PhotonCamera.getStringStatic(anyInt())).thenAnswer(call ->
                resources.getString(call.getArgument(0)));
        SettingsManager manager = mock(SettingsManager.class);
        when(manager.getDefaultPreferences()).thenReturn(active);
        application.when(PhotonCamera::getSettingsManagerStatic).thenReturn(manager);
        Settings settings = mock(Settings.class);
        settings.selectedMode = CameraMode.NIGHT;
        settings.mCameraID = "3";
        application.when(PhotonCamera::getSettings).thenReturn(settings);
        active.edit().putString(PreferenceKeys.Key.CAMERA_ID.mValue, "3")
                .putString(PreferenceKeys.Key.CAMERA_MODE.mValue, "" + CameraMode.NIGHT.ordinal())
                .putString(PreferenceKeys.Key.KEY_PHOTO_RESOLUTION.mValue, "native")
                .putString(PreferenceKeys.Key.KEY_SAVE_PER_LENS_SETTINGS.mValue, "1").commit();
        keys = mockStatic(PreferenceKeys.class, call -> {
            switch (call.getMethod().getName()) {
                case "getCameraID": return active.getString(PreferenceKeys.Key.CAMERA_ID.mValue, "3");
                case "getCameraModeOrdinal": return CameraMode.NIGHT.ordinal();
                case "getPhotoResolution": return active.getString(PreferenceKeys.Key.KEY_PHOTO_RESOLUTION.mValue, "native");
                case "getVideoResolution": return "1920x1080";
                case "getVideoColorRange": return "limited";
                case "getVideoHdrTransfer": return "hlg";
                case "getAfRegionPolicy": return "small";
                case "getRawVideoContainer": return "mcraw";
                case "getVideoLabFps": return "30";
                case "getVideoLabBitrate": return "50";
                case "getVideoLabColor": return "sdr8";
                case "getVideoHdrSessionType": case "getVideoSdrSessionType": case "getVideoLogicalId": return "0";
                case "getVideoLogicalLenses": return "2,3";
                case "getIntervalCaptureCount": return 2;
                case "getIntervalCapturePeriodMillis": return 30_000L;
                case "getHyperlapseSpeed": return 8;
                case "getSuperSteadyPreset":
                    return com.particlesdevs.photoncamera.capture.SuperSteadyCaptureSpec
                            .HIKE_RUN_PRESET;
                case "getVideoBitrateMbps": return 30;
                default: return org.mockito.Answers.RETURNS_DEFAULTS.answer(call);
            }
        });
        manual = new ManualParamModel();
        manual.reset();
        ManualModeConsole console = mock(ManualModeConsole.class);
        when(console.getManualParamModel()).thenReturn(manual);
        camera = mock(CaptureController.class);
        when(camera.getManualModeConsole()).thenReturn(console);
        when(camera.getPreviewRequestLock()).thenReturn(new Object());
        when(camera.canEditCaptureConfiguration()).thenAnswer(call -> !pending || applying);
        when(camera.getParamController()).thenReturn(mock(ParamController.class));
        ZoomController zoom = new ZoomController();
        zoom.setLenses(Collections.singletonList(new ZoomController.LensEntry("3", 0.593f, 10)));
        zoom.setActiveLens("3");
        zoom.resetToActiveLensNative();
        set(camera, "zoomController", zoom);
        when(camera.getZoomRatio()).thenAnswer(call -> zoom.getZoomRatio());
        when(camera.isLensSwitchLocked()).thenAnswer(call -> zoom.isLensSwitchLocked());
        doAnswer(call -> { zoom.setLensSwitchLocked(call.getArgument(0)); return null; })
                .when(camera).setLensSwitchLocked(anyBoolean());
        doAnswer(call -> { zoom.setTargetZoom(call.getArgument(0), 0.5f, 0.5f, false); return null; })
                .when(camera).setZoom(anyFloat(), anyFloat(), anyFloat(), anyBoolean());
        when(camera.beginSavedModeRecall(anyString(), any())).thenAnswer(call -> { pending = true; return 11L; });
        when(camera.canApplySavedModeRecall(11)).thenAnswer(call -> pending);
        doAnswer(call -> {
            applying = true;
            try { ((Runnable) call.getArgument(1)).run(); }
            finally { applying = false; }
            return null;
        }).when(camera).applySavedModeRecall(eq(11L), any());
        when(camera.requestSavedModeRecallRebind(11)).thenReturn(true);
        when(camera.completeSavedModeRecall(11)).thenAnswer(call -> { pending = false; return true; });
        when(camera.cancelSavedModeRecall(11)).thenAnswer(call -> { pending = false; return true; });
        when(camera.getCaptureFormat()).thenReturn(ImageFormat.RAW_SENSOR);
        when(camera.getConfiguredRawSize()).thenReturn(new Size(1024, 768));
        CameraCharacteristics characteristics = mock(CameraCharacteristics.class);
        when(characteristics.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)).thenReturn(new int[]{
                CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR,
                CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_POST_PROCESSING});
        when(characteristics.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)).thenReturn(new Range<>(100, 8000));
        when(characteristics.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)).thenReturn(new Range<>(1000L, 60_000_000_000L));
        when(characteristics.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE)).thenReturn(5f);
        when(characteristics.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM)).thenReturn(10f);
        StreamConfigurationMap streams = mock(StreamConfigurationMap.class);
        when(streams.getOutputSizes(ImageFormat.RAW_SENSOR)).thenReturn(
                new Size[]{new Size(4096, 3072), new Size(1024, 768)});
        when(characteristics.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES))
                .thenReturn(new int[]{0, 1, 3, 4});
        when(characteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF)).thenReturn(1);
        when(characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)).thenReturn(streams);
        previousCharacteristics = CaptureController.mCameraCharacteristics;
        CaptureController.mCameraCharacteristics = characteristics;
        CameraManager androidCamera = mock(CameraManager.class);
        when(androidCamera.getCameraCharacteristics("3")).thenReturn(characteristics);
        Context context = mock(Context.class);
        when(context.getSystemService(CameraManager.class)).thenReturn(androidCamera);
        when(context.getResources()).thenReturn(resources.getResources());
        when(context.getString(anyInt())).thenAnswer(call -> resources.getString(call.getArgument(0)));
        CameraFragment fragment = mock(CameraFragment.class);
        fragment.captureController = camera;
        CameraLensData lens = new CameraLensData("3");
        lens.setZoomFactor(0.593f);
        fragment.mCameraLensDataMap = Collections.singletonMap("3", lens);
        when(fragment.requireContext()).thenReturn(context);
        when(fragment.getManualModeConsole()).thenReturn(console);
        when(fragment.getString(anyInt())).thenAnswer(call -> resources.getString(call.getArgument(0)));
        ui = mock(CameraUIViewImpl.class, CALLS_REAL_METHODS);
        set(ui, "cameraFragment", fragment);
        set(ui, "mModePicker", mock(HorizontalPicker.class));
        set(ui, "mQuickModes", QuickModeOrder.load("v1:PHOTO,VIDEO", CameraMode.NIGHT));
        set(ui, "uiEventsListener", mock(CameraUIEventsListener.class));
        set(ui, "mSavedModePreferences", new SavedCameraModePreferences(active, saved));
        SavedCameraModeStore store = new SavedCameraModeStore(saved);
        set(ui, "mSavedModes", store);
        doNothing().when(ui).initModeState(any());
        doNothing().when(ui).refreshCaptureSettings();
        manual.setCurrentISOValue(400);
        manual.setCurrentExposureValue(4_000_000_000L);
        manual.setCurrentFocusValue(0);
        manual.setCurrentWbValue(6400);
        SavedCameraMode captured = SavedCameraModeCapture.capture("Tripod", CameraMode.NIGHT, camera, manual);
        var values = new EnumMap<SavedCameraMode.Setting, String>(SavedCameraMode.Setting.class);
        values.putAll(captured.settings());
        values.put(SavedCameraMode.Setting.PHOTO_RESOLUTION, "1024x768");
        mode = new SavedCameraMode(captured.id(), captured.name(), captured.baseMode(), captured.cameraId(),
                captured.zoom(), captured.manual(), values, false);
        store.save(mode);
        manual.reset();
    }

    @After public void close() {
        ReflectionHelpers.setStaticField(
                Build.class, "FINGERPRINT", previousFingerprint);
        CaptureController.mCameraCharacteristics = previousCharacteristics;
        if (keys != null) keys.close();
        if (application != null) application.close();
    }

    @Test public void realUiStagesOnlyAfterRouteReadyAndReplaysOnlyAfterStructuralReady() {
        assertTrue(ui.selectSavedMode(mode.id()));
        verify(camera).beginSavedModePreviewCover();
        ui.onCaptureControllerReady();
        ui.refresh(false);
        assertEquals("native", active.getString(PreferenceKeys.Key.KEY_PHOTO_RESOLUTION.mValue, null));
        ui.onPreviewSessionReady();
        assertEquals("1024x768", active.getString(PreferenceKeys.Key.KEY_PHOTO_RESOLUTION.mValue, null));
        assertEquals(0, manual.getCurrentISOValue(), 0);
        verify(camera).requestSavedModeRecallRebind(11);
        verify(camera, never()).completeSavedModeRecall(anyLong());
        verify(camera, never()).finishSavedModePreviewCover();
        ui.onSavedModeRecallCancelled(999, "stale");
        ui.onPreviewSessionReady();
        assertEquals(400, manual.getCurrentISOValue(), 0);
        assertEquals(4_000_000_000L, manual.getCurrentExposureValue(), 0);
        assertEquals("saved:" + mode.id(), ui.activeModeIdentity());
        assertEquals("1", active.getString(PreferenceKeys.Key.KEY_SAVE_PER_LENS_SETTINGS.mValue, null));
        assertFalse(new SavedCameraModePreferences(active, saved).recover());
        verify(camera).completeSavedModeRecall(11);
        verify(camera).finishSavedModePreviewCover();
    }

    @Test public void deniedStructuralRebindRollsBackInsteadOfLeavingAnOwnedCaptureHang() {
        when(camera.requestSavedModeRecallRebind(11)).thenReturn(false);
        assertTrue(ui.selectSavedMode(mode.id()));
        ui.onPreviewSessionReady();
        assertEquals("native", active.getString(PreferenceKeys.Key.KEY_PHOTO_RESOLUTION.mValue, null));
        assertEquals(0, manual.getCurrentISOValue(), 0);
        assertFalse(pending);
        assertFalse(new SavedCameraModePreferences(active, saved).recover());
        verify(camera).cancelSavedModeRecall(11);
        verify(camera).finishSavedModePreviewCover();
        verify(camera, never()).completeSavedModeRecall(anyLong());
    }

    @Test public void namedSuperSteadySnapshotRestartsAndRecallsItsExactPreset()
            throws Exception {
        String preset = SuperSteadyCaptureSpec.HIKE_RUN_PRESET;
        active.edit()
                .putString(PreferenceKeys.Key.CAMERA_MODE.mValue,
                        Integer.toString(CameraMode.VIDEO.ordinal()))
                .putString(PreferenceKeys.Key.KEY_SUPER_STEADY.mValue, "1")
                .putString(PreferenceKeys.Key.KEY_SUPER_STEADY_PRESET.mValue, preset)
                .commit();
        keys.when(PreferenceKeys::getCameraModeOrdinal).thenAnswer(call ->
                Integer.parseInt(active.getString(
                        PreferenceKeys.Key.CAMERA_MODE.mValue,
                        Integer.toString(CameraMode.VIDEO.ordinal()))));
        keys.when(PreferenceKeys::isSuperSteady).thenAnswer(call ->
                "1".equals(active.getString(
                        PreferenceKeys.Key.KEY_SUPER_STEADY.mValue, "0")));
        keys.when(PreferenceKeys::getSuperSteadyPreset).thenAnswer(call ->
                active.getString(
                        PreferenceKeys.Key.KEY_SUPER_STEADY_PRESET.mValue, preset));
        CameraQuickSettings quick = mock(CameraQuickSettings.class);
        when(quick.savedModeRestoreProblems(CameraMode.VIDEO))
                .thenReturn(Collections.emptyList());
        set(ui, "mQuickSettings", quick);

        ui.saveCurrentMode("Hike run");

        SavedCameraModeStore restarted = new SavedCameraModeStore(saved);
        set(ui, "mSavedModes", restarted);
        SavedCameraMode named = restarted.list().stream()
                .filter(savedMode -> "Hike run".equals(savedMode.name()))
                .findFirst().orElseThrow();
        assertEquals(CameraMode.VIDEO, named.baseMode());
        assertEquals("1", named.settings().get(
                SavedCameraMode.Setting.SUPER_STEADY));
        assertEquals(preset, named.settings().get(
                SavedCameraMode.Setting.SUPER_STEADY_PRESET));
        active.edit().putString(
                PreferenceKeys.Key.KEY_SUPER_STEADY.mValue, "0").commit();

        assertTrue(ui.selectSavedMode(named.id()));
        verify(camera).restartCamera();
        assertEquals("0", active.getString(
                PreferenceKeys.Key.KEY_SUPER_STEADY.mValue, null));

        ui.onPreviewSessionReady();

        assertEquals("1", active.getString(
                PreferenceKeys.Key.KEY_SUPER_STEADY.mValue, null));
        assertEquals(preset, active.getString(
                PreferenceKeys.Key.KEY_SUPER_STEADY_PRESET.mValue, null));
        verify(camera).requestSavedModeRecallRebind(11);
        verify(camera, never()).completeSavedModeRecall(anyLong());

        ui.onPreviewSessionReady();

        verify(camera).requireSuperSteadyCaptureMode();
        verify(camera).completeSavedModeRecall(11);
        verify(quick).savedModeRestoreProblems(CameraMode.VIDEO);
        assertEquals("saved:" + named.id(), ui.activeModeIdentity());
        assertTrue(PreferenceKeys.isSuperSteady());
        assertEquals(preset, PreferenceKeys.getSuperSteadyPreset());
        assertFalse(pending);
        assertFalse(new SavedCameraModePreferences(active, saved).recover());
    }

    @Test public void namedSuperSteadyRejectedRebindRestoresOriginalRecipeAndJournal()
            throws Exception {
        String preset = SuperSteadyCaptureSpec.HIKE_RUN_PRESET;
        active.edit()
                .putString(PreferenceKeys.Key.CAMERA_MODE.mValue,
                        Integer.toString(CameraMode.VIDEO.ordinal()))
                .putString(PreferenceKeys.Key.KEY_SUPER_STEADY.mValue, "1")
                .putString(PreferenceKeys.Key.KEY_SUPER_STEADY_PRESET.mValue, preset)
                .commit();
        keys.when(PreferenceKeys::getCameraModeOrdinal).thenAnswer(call ->
                Integer.parseInt(active.getString(
                        PreferenceKeys.Key.CAMERA_MODE.mValue,
                        Integer.toString(CameraMode.VIDEO.ordinal()))));
        keys.when(PreferenceKeys::isSuperSteady).thenAnswer(call ->
                "1".equals(active.getString(
                        PreferenceKeys.Key.KEY_SUPER_STEADY.mValue, "0")));
        keys.when(PreferenceKeys::getSuperSteadyPreset).thenAnswer(call ->
                active.getString(
                        PreferenceKeys.Key.KEY_SUPER_STEADY_PRESET.mValue, preset));
        CameraQuickSettings quick = mock(CameraQuickSettings.class);
        when(quick.savedModeRestoreProblems(CameraMode.VIDEO))
                .thenReturn(Collections.emptyList());
        set(ui, "mQuickSettings", quick);

        ui.saveCurrentMode("Rejected hike run");

        SavedCameraModeStore store = ReflectionHelpers.getField(ui, "mSavedModes");
        SavedCameraMode named = store.list().stream()
                .filter(savedMode -> "Rejected hike run".equals(savedMode.name()))
                .findFirst().orElseThrow();
        assertEquals("1", named.settings().get(
                SavedCameraMode.Setting.SUPER_STEADY));
        assertEquals(preset, named.settings().get(
                SavedCameraMode.Setting.SUPER_STEADY_PRESET));
        active.edit()
                .putString(PreferenceKeys.Key.KEY_SUPER_STEADY.mValue, "0")
                .remove(PreferenceKeys.Key.KEY_SUPER_STEADY_PRESET.mValue)
                .commit();
        when(camera.requestSavedModeRecallRebind(11)).thenReturn(false);

        assertTrue(ui.selectSavedMode(named.id()));
        ui.onPreviewSessionReady();

        assertEquals("0", active.getString(
                PreferenceKeys.Key.KEY_SUPER_STEADY.mValue, null));
        assertFalse(active.contains(
                PreferenceKeys.Key.KEY_SUPER_STEADY_PRESET.mValue));
        assertFalse(pending);
        assertFalse(new SavedCameraModePreferences(active, saved).recover());
        assertEquals(named, store.find(named.id()));
        verify(camera).requestSavedModeRecallRebind(11);
        verify(camera).cancelSavedModeRecall(11);
        verify(camera, never()).requireSuperSteadyCaptureMode();
        verify(camera, never()).completeSavedModeRecall(anyLong());
        verify(quick, never()).savedModeRestoreProblems(CameraMode.VIDEO);
    }

    @Test public void guardedProviderRouteIsRefusedBeforeSavedRecallMutatesPreferences() {
        ReflectionHelpers.setStaticField(
                Build.class, "FINGERPRINT",
                "OPPO/CPH2841IN/OP627CL1:16/BP2A.250605.015/"
                        + "B.R4T2.29f5fc9-54e8c2-574b37:user/release-keys");
        SavedCameraMode guarded = new SavedCameraMode(
                java.util.UUID.randomUUID().toString(), "Guarded main",
                mode.baseMode(), "2", 1.0,
                mode.manual(), mode.settings(), false);
        SavedCameraModeStore store = ReflectionHelpers.getField(ui, "mSavedModes");
        store.save(guarded);
        java.util.Map<String, ?> before = active.getAll();

        assertFalse(ui.selectSavedMode(guarded.id()));

        assertEquals(before, active.getAll());
        assertFalse(pending);
        assertEquals(guarded, store.find(guarded.id()));
        verify(camera, never()).beginSavedModeRecall(anyString(), any());
        verify(camera, never()).requestSavedModeRecallRebind(anyLong());
        verify(camera, never()).restartCamera();
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field field = target instanceof CameraUIViewImpl
                ? CameraUIViewImpl.class.getDeclaredField(name) : CaptureController.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }
}
