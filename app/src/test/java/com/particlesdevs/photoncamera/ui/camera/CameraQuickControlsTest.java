package com.particlesdevs.photoncamera.ui.camera;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.MediaRecorder;
import android.util.Range;
import android.util.Size;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.databinding.LayoutMainViewfinderBinding;
import com.particlesdevs.photoncamera.processing.encoder.HeicSupport;
import com.particlesdevs.photoncamera.processing.encoder.VideoCodecSupport;
import com.particlesdevs.photoncamera.processing.encoder.VideoLab;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.settings.PreferenceKeys.Key;
import com.particlesdevs.photoncamera.settings.SettingsManager;
import com.particlesdevs.photoncamera.ui.camera.views.modeswitcher.wefika.horizontalpicker.HorizontalPicker;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;

import java.util.Map;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class CameraQuickControlsTest {
    private MockedStatic<PhotonCamera> app;
    private MockedStatic<HeicSupport> heic;
    private MockedStatic<VideoCodecSupport> codecs;
    private Object previousPreferences;
    private CameraCharacteristics previousCharacteristics;
    private Context context;
    private SharedPreferences prefs;
    private CaptureController camera;
    private CameraUIViewImpl owner;
    private CameraQuickSettings settings;
    private Settings cache;
    private LayoutMainViewfinderBinding binding;

    @Before public void setup() {
        context = new ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_Photon_BaseApp);
        app = mockStatic(PhotonCamera.class);
        app.when(() -> PhotonCamera.getStringStatic(anyInt())).thenAnswer(call -> context.getString(call.getArgument(0)));
        previousPreferences = ReflectionHelpers.getStaticField(PreferenceKeys.class, "preferenceKeys");
        SettingsManager manager = new SettingsManager(context);
        prefs = manager.getDefaultPreferences();
        PreferenceKeys.initialise(manager);
        app.when(PhotonCamera::getSettingsManagerStatic).thenReturn(manager);
        cache = mock(Settings.class);
        app.when(PhotonCamera::getSettings).thenReturn(cache);
        set(Key.CAMERA_MODE, "3");
        set(Key.KEY_AF_MODE, "4");
        set(Key.KEY_VIDEO_RESOLUTION, "1920x1080");
        set(Key.KEY_VIDEO_HEVC, "1");
        set(Key.KEY_VIDEO_LAB, "1");
        set(Key.KEY_VIDEO_LAB_COLOR, "sdr8");
        set(Key.KEY_VIDEO_LAB_FPS, "60");
        set(Key.KEY_VIDEO_LAB_BITRATE, "50");
        set(Key.KEY_RAWVIDEO_CONTAINER, "mcraw");
        set(Key.KEY_QUICK_MODES, "v1:RAWVIDEO,PHOTO,VIDEO");
        cache.selectedMode = CameraMode.PHOTO;
        doAnswer(call -> {
            cache.fpsMode = PreferenceKeys.getFpsMode();
            cache.aspect169 = PreferenceKeys.isAspect169On();
            return null;
        }).when(cache).loadCache();
        heic = mockStatic(HeicSupport.class);
        heic.when(HeicSupport::isHeicEncodeSupported).thenReturn(true);
        codecs = mockStatic(VideoCodecSupport.class);
        codecs.when(() -> VideoCodecSupport.advertisesQuickVideoFormat(anyInt(), anyInt(), anyInt(),
                anyInt(), anyBoolean(), anyBoolean(), anyBoolean())).thenReturn(true);
        codecs.when(() -> VideoCodecSupport.isEightKOutput(anyString())).thenCallRealMethod();
        codecs.when(() -> VideoCodecSupport.matchesEightKSettings(anyBoolean(), anyBoolean(),
                anyInt(), anyInt(), anyInt())).thenCallRealMethod();
        previousCharacteristics = CaptureController.mCameraCharacteristics;
        CameraCharacteristics chars = mock(CameraCharacteristics.class);
        StreamConfigurationMap map = mock(StreamConfigurationMap.class);
        when(chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)).thenReturn(map);
        when(map.getOutputSizes(CaptureController.RAW_FORMAT)).thenReturn(
                new Size[]{new Size(4096, 3072), new Size(2048, 1536)});
        when(map.getOutputSizes(MediaRecorder.class)).thenReturn(
                new Size[]{new Size(1920, 1080), new Size(1280, 720)});
        when(chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)).thenReturn(new int[]{1, 3, 4});
        when(chars.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF)).thenReturn(3);
        when(chars.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AE)).thenReturn(1);
        when(chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES))
                .thenReturn(new Range[]{new Range<>(10, 30), new Range<>(60, 60)});
        when(chars.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)).thenReturn(new int[]{0, 1});
        CaptureController.mCameraCharacteristics = chars;
        camera = mock(CaptureController.class);
        when(camera.getPreviewRequestLock()).thenReturn(new Object());
        when(camera.canEditCaptureConfiguration()).thenReturn(true);
        when(camera.getCaptureFormat()).thenReturn(CaptureController.RAW_FORMAT);
        when(camera.getConfiguredRawSize()).thenReturn(new Size(4096, 3072));
        doAnswer(call -> {
            cache.selectedMode = CameraMode.valueOf(PreferenceKeys.getCameraModeOrdinal());
            return null;
        }).when(camera).restartCamera();
        CameraFragment fragment = mock(CameraFragment.class);
        when(fragment.requireContext()).thenReturn(context);
        when(fragment.getString(anyInt())).thenAnswer(call -> context.getString(call.getArgument(0)));
        fragment.captureController = camera;
        owner = mock(CameraUIViewImpl.class, CALLS_REAL_METHODS);
        ReflectionHelpers.setField(owner, "cameraFragment", fragment);
        ReflectionHelpers.setField(owner, "mModePicker", new HorizontalPicker(context));
        ReflectionHelpers.setField(owner, "mLastPhotoMode", CameraMode.PHOTO);
        ReflectionHelpers.setField(owner, "mLastVideoMode", CameraMode.VIDEO);
        doNothing().when(owner).initModeState(any());
        owner.setCameraUIEventsListener(new CameraUIController(fragment));
        when(fragment.getCameraUIView()).thenReturn(owner);
        settings = new CameraQuickSettings(fragment, owner);
        binding = LayoutMainViewfinderBinding.inflate(LayoutInflater.from(context));
        binding.captureQuickControls.bind(settings, () -> binding.captureQuickControls.setVisibility(View.GONE));
    }

    @After public void restore() {
        CaptureController.mCameraCharacteristics = previousCharacteristics;
        ReflectionHelpers.setStaticField(PreferenceKeys.class, "preferenceKeys", previousPreferences);
        codecs.close();
        heic.close();
        app.close();
    }

    private void set(Key key, String value) { prefs.edit().putString(key.mValue, value).apply(); }
    private void mode(CameraMode mode) { set(Key.CAMERA_MODE, Integer.toString(mode.ordinal())); cache.selectedMode = mode; }
    private void tile(CameraQuickSettings.Field field) {
        View tile = binding.captureQuickControls.findViewWithTag(field);
        assertNotNull(tile);
        assertTrue(tile.performClick());
    }
    private void option(String value) {
        View option = binding.captureQuickControls.findViewWithTag(value);
        assertNotNull(option);
        assertTrue(option.isEnabled());
        assertTrue(option.performClick());
    }

    @Test public void actualTwoRowPhotoTilesDispatchFocusAreaFormatAndResolution() {
        binding.captureQuickControls.show();
        assertEquals(5, ((LinearLayout) binding.captureQuickControls.getChildAt(2)).getChildCount());
        assertEquals(5, ((LinearLayout) binding.captureQuickControls.getChildAt(3)).getChildCount());
        tile(CameraQuickSettings.Field.FOCUS);
        option("1");
        assertEquals(1, PreferenceKeys.getAfMode());
        assertFalse(prefs.contains(Key.KEY_VIDEO_AF_MODE.mValue));
        verify(camera).applyFocusConfiguration(true);
        tile(CameraQuickSettings.Field.AF_AREA);
        option("center");
        assertEquals("center", PreferenceKeys.getAfRegionPolicy());
        verify(camera).applyFocusConfiguration(false);
        tile(CameraQuickSettings.Field.OUTPUT);
        option("jpeg1");
        assertEquals(1, PreferenceKeys.isSaveRaw());
        assertFalse(PreferenceKeys.isHeicSave());
        tile(CameraQuickSettings.Field.RESOLUTION);
        option("2048x1536");
        assertEquals("2048x1536", PreferenceKeys.getPhotoResolution());
        verify(camera).beginPreviewModeChange();
        verify(camera).restartCamera();
        verify(camera, never()).VideoStart();
        verify(camera, never()).callUnlimitedStart();
    }

    @Test public void videoLabFrameRateReachesActualBackendRequestAndConfiguredHudNotIdlePreview() {
        mode(CameraMode.VIDEO);
        binding.captureQuickControls.show();
        tile(CameraQuickSettings.Field.FPS);
        option("30");
        VideoLab.Request request = new VideoLab.Request(PreferenceKeys.getVideoResolution(),
                PreferenceKeys.getVideoLabFps(), PreferenceKeys.getVideoLabBitrate(),
                PreferenceKeys.getVideoLabColor(), PreferenceKeys.isVideoHevc());
        assertEquals(30, request.fps);
        assertEquals(new Size(1920, 1080), request.size);
        assertTrue(settings.configurationLabel(null).startsWith("CFG "));
        assertTrue(settings.configurationLabel(null).contains("30 fps"));
        verify(camera, never()).applyFpsRange();
        verify(camera, never()).VideoStart();
    }

    private void normalEightK() {
        mode(CameraMode.VIDEO);
        set(Key.KEY_VIDEO_LAB, "0");
        set(Key.KEY_VIDEO_HDR, "0");
        set(Key.KEY_VIDEO_RESOLUTION, "7680x4320");
        set(Key.KEY_VIDEO_BITRATE, "50");
        set(Key.KEY_VIDEO_SDR_SESSION_TYPE, "0");
        StreamConfigurationMap map = CaptureController.mCameraCharacteristics.get(
                CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        when(map.getOutputSizes(MediaRecorder.class)).thenReturn(
                new Size[]{new Size(1920, 1080), new Size(7680, 4320)});
    }

    @Test public void realFnChoicesRemainAccessibleAndDispatchAfterBothLandscapeDirections() {
        mode(CameraMode.RAWVIDEO);
        binding.captureQuickControls.show();
        for (int rotation : new int[]{1, 3, 0}) {
            android.content.res.Configuration config = new android.content.res.Configuration(context.getResources().getConfiguration());
            config.orientation = rotation == 0 ? android.content.res.Configuration.ORIENTATION_PORTRAIT
                    : android.content.res.Configuration.ORIENTATION_LANDSCAPE;
            context.getResources().updateConfiguration(config, null);
            int width = rotation == 0 ? 360 : 640, height = rotation == 0 ? 640 : 280;
            View root = binding.getRoot();
            root.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            root.layout(0, 0, width, height);
            tile(CameraQuickSettings.Field.PIPELINE);
            View encoded = binding.captureQuickControls.findViewById(R.id.quick_capture_encoded_video);
            assertEquals("Capture pipeline: encoded video", encoded.getContentDescription());
            assertTrue(encoded.isEnabled());
            assertTrue(encoded.performClick());
            assertEquals(CameraMode.VIDEO.ordinal(), PreferenceKeys.getCameraModeOrdinal());
            assertTrue(((View) binding.captureQuickControls.getParent()).getHeight() > 0);
            tile(CameraQuickSettings.Field.PIPELINE);
            View raw = binding.captureQuickControls.findViewById(R.id.quick_capture_raw_video);
            assertTrue(raw.performClick());
            assertEquals(CameraMode.RAWVIDEO.ordinal(), PreferenceKeys.getCameraModeOrdinal());
        }
        binding.captureQuickControls.setVisibility(View.GONE);
        assertEquals(View.GONE, ((View) binding.captureQuickControls.getParent()).getVisibility());
        verify(camera, never()).VideoStart();
        verify(camera, never()).callUnlimitedStart();
    }

    @Test public void actualNormalEightKFnValidatesProposedFixedThirtyRatherThanSavedAuto() {
        normalEightK();
        set(Key.KEY_FPS_PREVIEW, "0");
        binding.captureQuickControls.show();
        tile(CameraQuickSettings.Field.FPS);
        assertFalse(binding.captureQuickControls.findViewWithTag("0").isEnabled());
        assertFalse(binding.captureQuickControls.findViewWithTag("1").isEnabled());
        assertTrue(binding.captureQuickControls.findViewWithTag("2").isEnabled());
        assertFalse(binding.captureQuickControls.findViewWithTag("3").isEnabled());
        Map<String, ?> before = prefs.getAll();
        assertFalse(settings.select(CameraQuickSettings.Field.FPS, "0"));
        assertEquals(before, prefs.getAll());
        option("2");
        assertEquals(2, PreferenceKeys.getFpsMode());
        verify(camera).applyFpsRange();
        verify(camera, never()).VideoStart();
    }

    @Test public void fixedVideoAspectCannotRewriteSavedPhotoViewport() {
        mode(CameraMode.VIDEO);
        set(Key.KEY_WIDE169, "0");
        binding.captureQuickControls.show();
        tile(CameraQuickSettings.Field.ASPECT);
        assertFalse(binding.captureQuickControls.findViewWithTag("native").isEnabled());
        assertFalse(binding.captureQuickControls.findViewWithTag("wide").isEnabled());
        Map<String, ?> before = prefs.getAll();
        assertFalse(settings.select(CameraQuickSettings.Field.ASPECT, "wide"));
        assertEquals(before, prefs.getAll());
        assertFalse(PreferenceKeys.isAspect169On());
        verify(camera, never()).restartCamera();
        verify(camera, never()).beginPreviewModeChange();
    }

    @Test public void photoAspectSelectionUsesRestartWithoutRewritingOtherSettings() {
        set(Key.KEY_WIDE169, "0");
        Map<String, ?> before = new java.util.HashMap<>(prefs.getAll());
        binding.captureQuickControls.show();
        tile(CameraQuickSettings.Field.ASPECT);
        option("wide");
        assertTrue(PreferenceKeys.isAspect169On());
        assertTrue(cache.aspect169);
        verify(camera).beginPreviewModeChange();
        verify(camera).restartCamera();
        Map<String, ?> after = new java.util.HashMap<>(prefs.getAll());
        before.remove(Key.KEY_WIDE169.mValue);
        after.remove(Key.KEY_WIDE169.mValue);
        assertEquals(before, after);
        verify(camera, never()).VideoStart();
        verify(camera, never()).callUnlimitedStart();
    }

    @Test public void actualNormalEightKFnRejectsWrongCodecHdrSessionAndOutOfRangeBitrate() {
        normalEightK();
        set(Key.KEY_FPS_PREVIEW, "2");
        for (String invalidBitrate : new String[]{"29", "131"}) {
            set(Key.KEY_VIDEO_BITRATE, invalidBitrate);
            assertFalse(settings.select(CameraQuickSettings.Field.FPS, "2"));
            assertEquals(invalidBitrate, prefs.getString(Key.KEY_VIDEO_BITRATE.mValue, null));
        }
        for (String validBitrate : new String[]{"30", "130"}) {
            set(Key.KEY_VIDEO_BITRATE, validBitrate);
            assertTrue(settings.select(CameraQuickSettings.Field.FPS, "2"));
        }
        set(Key.KEY_VIDEO_BITRATE, "50");
        set(Key.KEY_VIDEO_HEVC, "0");
        assertFalse(settings.select(CameraQuickSettings.Field.FPS, "2"));
        set(Key.KEY_VIDEO_HEVC, "1");
        set(Key.KEY_VIDEO_HDR, "1");
        assertFalse(settings.select(CameraQuickSettings.Field.FPS, "2"));
        set(Key.KEY_VIDEO_HDR, "0");
        set(Key.KEY_VIDEO_SDR_SESSION_TYPE, "1");
        assertFalse(settings.select(CameraQuickSettings.Field.FPS, "2"));
        set(Key.KEY_VIDEO_SDR_SESSION_TYPE, "");
        camera.sessionType = 1;
        assertFalse(settings.select(CameraQuickSettings.Field.FPS, "2"));
        camera.sessionType = 0;
        assertTrue(settings.select(CameraQuickSettings.Field.FPS, "2"));
        verify(camera, never()).VideoStart();
        verify(camera, never()).callUnlimitedStart();
    }

    @Test public void rawOrdinalIsPreservedAndRestoredThroughVideoFnCaptureTile() {
        mode(CameraMode.RAWVIDEO);
        Map<String, ?> before = prefs.getAll();
        assertEquals("3", Integer.toString(PreferenceKeys.getVideoAfMode()));
        assertEquals("legacy", PreferenceKeys.getAfRegionPolicy());
        assertEquals("native", PreferenceKeys.getPhotoResolution());
        assertEquals(before, prefs.getAll());
        ReflectionHelpers.callInstanceMethod(owner, "initModeSwitcher");
        HorizontalPicker picker = ReflectionHelpers.getField(owner, "mModePicker");
        assertArrayEquals(new CharSequence[]{context.getString(R.string.mode_photo), context.getString(R.string.mode_video)},
                picker.getValues());
        assertEquals(before, prefs.getAll());
        owner.selectQuickMode(0);
        assertEquals(3, PreferenceKeys.getCameraModeOrdinal());
        owner.selectQuickMode(1);
        assertEquals(1, PreferenceKeys.getCameraModeOrdinal());
        binding.captureQuickControls.show();
        assertTrue(binding.captureQuickControls.findViewById(R.id.quick_capture_encoded_video).performClick());
        assertEquals(5, PreferenceKeys.getCameraModeOrdinal());
        owner.selectQuickMode(0);
        assertEquals(3, PreferenceKeys.getCameraModeOrdinal());
        owner.selectQuickMode(1);
        assertEquals(5, PreferenceKeys.getCameraModeOrdinal());
        assertTrue(binding.captureQuickControls.findViewById(R.id.quick_pipeline_entry).performClick());
        assertTrue(binding.captureQuickControls.findViewById(R.id.quick_capture_raw_video).performClick());
        assertEquals(1, PreferenceKeys.getCameraModeOrdinal());
        assertEquals("v1:RAWVIDEO,PHOTO,VIDEO", PreferenceKeys.getQuickModes());
        tile(CameraQuickSettings.Field.OUTPUT);
        option("zip");
        assertEquals("zip", PreferenceKeys.getRawVideoContainer());
        verify(camera, never()).VideoStart();
        verify(camera, never()).callUnlimitedStart();
    }

    @Test public void nightIsReachableInMainFnAndRestoredByPhotoFamilyWithoutChangingOtherSettings() {
        set(Key.KEY_NIGHT_RETAINED_AREA, "83");
        Map<String, ?> before = new java.util.HashMap<>(prefs.getAll());
        ReflectionHelpers.callInstanceMethod(owner, "initModeSwitcher");
        HorizontalPicker picker = ReflectionHelpers.getField(owner, "mModePicker");
        assertArrayEquals(new CharSequence[]{context.getString(R.string.mode_photo), context.getString(R.string.mode_video)},
                picker.getValues());
        binding.captureQuickControls.show();
        tile(CameraQuickSettings.Field.PIPELINE);
        option("NIGHT");
        assertEquals(CameraMode.NIGHT.ordinal(), PreferenceKeys.getCameraModeOrdinal());
        assertEquals(CameraMode.NIGHT, cache.selectedMode);
        assertEquals(0, picker.getSelectedItem());
        assertEquals(context.getString(R.string.mode_night),
                ((android.widget.TextView) binding.captureQuickControls.findViewWithTag("NIGHT")).getText());
        owner.selectQuickMode(1);
        assertEquals(CameraMode.VIDEO.ordinal(), PreferenceKeys.getCameraModeOrdinal());
        owner.selectQuickMode(0);
        assertEquals(CameraMode.NIGHT.ordinal(), PreferenceKeys.getCameraModeOrdinal());
        assertEquals(CameraMode.NIGHT, cache.selectedMode);
        Map<String, ?> after = new java.util.HashMap<>(prefs.getAll());
        before.remove(Key.CAMERA_MODE.mValue);
        after.remove(Key.CAMERA_MODE.mValue);
        assertEquals(before, after);
        verify(camera, never()).VideoStart();
        verify(camera, never()).callUnlimitedStart();
    }

    @Test public void unsupportedUnknownBusyOrFailedSelectionsCannotBecomeSavedSuccess() {
        mode(CameraMode.VIDEO);
        Map<String, ?> original = prefs.getAll();
        assertFalse(settings.select(CameraQuickSettings.Field.COLOR, "olog2"));
        assertEquals(original, prefs.getAll());
        when(camera.canEditCaptureConfiguration()).thenReturn(false);
        assertFalse(settings.select(CameraQuickSettings.Field.FPS, "30"));
        assertEquals(original, prefs.getAll());
        when(camera.canEditCaptureConfiguration()).thenReturn(true);
        doThrow(new IllegalStateException("retired owner")).when(camera).applyFocusConfiguration(true);
        assertFalse(settings.select(CameraQuickSettings.Field.FOCUS, "1"));
        assertEquals(original, prefs.getAll());
        codecs.when(() -> VideoCodecSupport.advertisesQuickVideoFormat(anyInt(), anyInt(), anyInt(),
                anyInt(), anyBoolean(), anyBoolean(), anyBoolean())).thenThrow(new IllegalStateException("unknown descriptor"));
        assertFalse(settings.select(CameraQuickSettings.Field.RESOLUTION, "1280x720"));
        assertEquals(original, prefs.getAll());
    }

    @Test public void qualifiedFocusAndApertureAppearSeparatelyFromConfiguredFrameRate() {
        CaptureResult result = mock(CaptureResult.class);
        when(result.get(CaptureResult.CONTROL_AF_MODE)).thenReturn(4);
        when(result.get(CaptureResult.CONTROL_AF_STATE)).thenReturn(1);
        when(result.get(CaptureResult.LENS_APERTURE)).thenReturn(1.8f);
        String label = settings.configurationLabel(result);
        assertTrue(label.startsWith("CFG "));
        assertTrue(label.contains("4096x3072 input"));
        assertTrue(label.contains("Auto fps"));
        assertTrue(label.contains("AF-C photo SCAN f/1.8"));
    }

    @Test public void openingSwitchingAndClosingFnNeverChangesPreviewOverlayBounds() {
        binding.viewfinderFrame.setAspectRatio(3, 4);
        layout();
        Rect frame = bounds(binding.viewfinderFrame), grid = bounds(binding.surfaceView);
        binding.captureQuickControls.show();
        layout();
        assertEquals(frame, bounds(binding.viewfinderFrame));
        assertEquals(grid, bounds(binding.surfaceView));
        tile(CameraQuickSettings.Field.FOCUS);
        layout();
        assertEquals(frame, bounds(binding.viewfinderFrame));
        binding.captureQuickControls.setVisibility(View.GONE);
        layout();
        assertEquals(frame, bounds(binding.viewfinderFrame));
        assertEquals(grid, bounds(binding.surfaceView));
    }

    private void layout() {
        View root = binding.getRoot();
        root.measure(View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY));
        root.layout(0, 0, 720, 1280);
    }

    private static Rect bounds(View view) {
        return new Rect(view.getLeft(), view.getTop(), view.getRight(), view.getBottom());
    }
}
