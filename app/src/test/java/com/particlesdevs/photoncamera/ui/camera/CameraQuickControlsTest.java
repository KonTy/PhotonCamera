package com.particlesdevs.photoncamera.ui.camera;

import android.app.Application;
import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.XmlResourceParser;
import android.graphics.Rect;
import android.graphics.drawable.InsetDrawable;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CaptureRequest;
import android.hardware.camera2.CaptureResult;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.media.MediaRecorder;
import android.os.Build;
import android.util.Range;
import android.util.Size;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.CheckBox;
import androidx.preference.PreferenceManager;
import androidx.preference.PreferenceScreen;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.api.CameraEventsListener;
import com.particlesdevs.photoncamera.api.Settings;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.capture.SuperSteadyCaptureSpec;
import com.particlesdevs.photoncamera.capture.TimelapseCaptureSpec;
import com.particlesdevs.photoncamera.databinding.LayoutMainViewfinderBinding;
import com.particlesdevs.photoncamera.databinding.CameraFragmentBinding;
import com.particlesdevs.photoncamera.databinding.LayoutMainTopbarBinding;
import com.particlesdevs.photoncamera.processing.encoder.HeicSupport;
import com.particlesdevs.photoncamera.processing.encoder.VideoCodecSupport;
import com.particlesdevs.photoncamera.processing.encoder.VideoLab;
import com.particlesdevs.photoncamera.processing.encoder.VideoModeSupport;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.settings.PreferenceKeys.Key;
import com.particlesdevs.photoncamera.settings.SettingsManager;
import com.particlesdevs.photoncamera.ui.camera.views.modeswitcher.wefika.horizontalpicker.HorizontalPicker;
import com.particlesdevs.photoncamera.ui.camera.viewmodel.SettingsBarEntryProvider;
import com.particlesdevs.photoncamera.ui.camera.views.FpsButton;
import com.particlesdevs.photoncamera.ui.camera.views.settingsbar.SettingsBarLayout;
import com.particlesdevs.photoncamera.ui.settings.custompreferences.ManagedSwitchPreference;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.shadows.ShadowDialog;

import java.util.Map;
import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import org.xmlpull.v1.XmlPullParser;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class CameraQuickControlsTest {
    private MockedStatic<PhotonCamera> app;
    private MockedStatic<HeicSupport> heic;
    private MockedStatic<VideoCodecSupport> codecs;
    private Object previousPreferences;
    private CameraCharacteristics previousCharacteristics;
    private String previousFingerprint;
    private String previousModel;
    private Context context;
    private SharedPreferences prefs;
    private CaptureController camera;
    private CameraFragment fragment;
    private CameraUIViewImpl owner;
    private CameraQuickSettings settings;
    private Settings cache;
    private LayoutMainViewfinderBinding binding;
    private LayoutMainTopbarBinding sharedTopbar;
    private SettingsBarLayout sharedBar;

    @Before public void setup() {
        context = new ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.Theme_Photon_BaseApp);
        previousFingerprint = Build.FINGERPRINT;
        previousModel = Build.MODEL;
        ReflectionHelpers.setStaticField(Build.class, "MODEL", "PMA110");
        app = mockStatic(PhotonCamera.class);
        app.when(PhotonCamera::getAppContext).thenReturn(context);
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
        codecs.when(() -> VideoCodecSupport.clampVideoResolution(any())).thenCallRealMethod();
        codecs.when(() -> VideoCodecSupport.isEightKOutput(anyString())).thenCallRealMethod();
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
                .thenReturn(new Range[]{new Range<>(10, 30), new Range<>(24, 24),
                        new Range<>(30, 30), new Range<>(60, 60)});
        when(chars.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES)).thenReturn(new int[]{0, 1});
        CaptureController.mCameraCharacteristics = chars;
        camera = mock(CaptureController.class);
        when(camera.getVideoModeCharacteristics()).thenReturn(chars);
        when(camera.isDirectVideoCameraRoute()).thenReturn(true);
        when(camera.getPreviewRequestLock()).thenReturn(new Object());
        when(camera.canEditCaptureConfiguration()).thenReturn(true);
        when(camera.getCaptureFormat()).thenReturn(CaptureController.RAW_FORMAT);
        when(camera.getConfiguredRawSize()).thenReturn(new Size(4096, 3072));
        doAnswer(call -> {
            cache.selectedMode = CameraMode.valueOf(PreferenceKeys.getCameraModeOrdinal());
            return null;
        }).when(camera).restartCamera();
        fragment = mock(CameraFragment.class);
        when(fragment.requireContext()).thenReturn(context);
        when(fragment.getString(anyInt())).thenAnswer(call -> context.getString(call.getArgument(0)));
        fragment.captureController = camera;
        owner = mock(CameraUIViewImpl.class, CALLS_REAL_METHODS);
        ReflectionHelpers.setField(owner, "cameraFragment", fragment);
        ReflectionHelpers.setField(owner, "mModePicker", new HorizontalPicker(context));
        ReflectionHelpers.setField(owner, "mLastPhotoMode", CameraMode.PHOTO);
        ReflectionHelpers.setField(owner, "mLastVideoMode", CameraMode.VIDEO);
        ReflectionHelpers.setField(owner, "mQuickModes",
                QuickModeOrder.load(null, CameraMode.PHOTO));
        doNothing().when(owner).initModeState(any());
        owner.setCameraUIEventsListener(new CameraUIController(fragment));
        when(fragment.getCameraUIView()).thenReturn(owner);
        settings = new CameraQuickSettings(fragment, owner);
        binding = LayoutMainViewfinderBinding.inflate(LayoutInflater.from(context));
        binding.captureQuickControls.bind(settings, () -> binding.captureQuickControls.setVisibility(View.GONE));
    }

    @After public void restore() {
        ConflictConfirm.setHandler(null);
        if (ShadowDialog.getLatestDialog() != null) ShadowDialog.getLatestDialog().dismiss();
        ReflectionHelpers.setStaticField(Build.class, "FINGERPRINT", previousFingerprint);
        ReflectionHelpers.setStaticField(Build.class, "MODEL", previousModel);
        CaptureController.mCameraCharacteristics = previousCharacteristics;
        ReflectionHelpers.setStaticField(PreferenceKeys.class, "preferenceKeys", previousPreferences);
        codecs.close();
        heic.close();
        app.close();
    }

    private void set(Key key, String value) { prefs.edit().putString(key.mValue, value).apply(); }
    private void mode(CameraMode mode) { set(Key.CAMERA_MODE, Integer.toString(mode.ordinal())); cache.selectedMode = mode; }

    private void verifiedRear4k() {
        ReflectionHelpers.setStaticField(Build.class, "FINGERPRINT",
                "OPPO/CPH2841IN/OP627CL1:16/BP2A.250605.015/B.R4T2.29f5fc9-54e8c2-574b37:user/release-keys");
        when(camera.getVideoModeCameraId()).thenReturn("2");
        mode(CameraMode.VIDEO);
        set(Key.KEY_VIDEO_LAB, "0");
        set(Key.KEY_VIDEO_HDR, "0");
        set(Key.KEY_VIDEO_RESOLUTION, "3840x2160");
        set(Key.KEY_FPS_PREVIEW, "2");
        set(Key.KEY_VIDEO_BITRATE, "50");
        set(Key.KEY_VIDEO_SDR_SESSION_TYPE, "32772");
        set(Key.KEY_VIDEO_HDR_SESSION_TYPE, "32772");
    }

    @Test public void hyperlapseQuickControlRetainsAndAppliesSpeedPresets() {
        mode(CameraMode.VIDEO);
        set(Key.KEY_HYPERLAPSE, "1");
        set(Key.KEY_HYPERLAPSE_SPEED, "8");

        CameraQuickSettings.Entry speed = settings.entry(
                CameraQuickSettings.Field.HYPERLAPSE_SPEED);
        assertEquals("8", speed.value);
        assertEquals(7, speed.choices.size());
        assertTrue(settings.select(
                CameraQuickSettings.Field.HYPERLAPSE_SPEED, "16"));
        assertEquals(16, PreferenceKeys.getHyperlapseSpeed());
        assertTrue(settings.entries().stream().anyMatch(entry ->
                entry.field == CameraQuickSettings.Field.HYPERLAPSE_SPEED));
        assertFalse(settings.entries().stream().anyMatch(entry ->
                entry.field == CameraQuickSettings.Field.SCREEN_OFF));
    }

    @Test public void superSteadyQuickControlUsesOneExactHikeRunPreset() {
        mode(CameraMode.VIDEO);
        set(Key.KEY_SUPER_STEADY, "1");
        StreamConfigurationMap map = CaptureController.mCameraCharacteristics.get(
                CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        when(map.getOutputSizes(MediaRecorder.class)).thenReturn(new Size[]{
                new Size(3840, 2160), new Size(1920, 1080), new Size(1280, 720)});
        set(Key.KEY_SUPER_STEADY_PRESET,
                SuperSteadyCaptureSpec.HIKE_RUN_PRESET);

        CameraQuickSettings.Entry preset = settings.entry(
                CameraQuickSettings.Field.SUPER_STEADY_PRESET);
        assertEquals(SuperSteadyCaptureSpec.HIKE_RUN_PRESET, preset.value);
        assertEquals(1, preset.choices.size());
        assertTrue(settings.select(
                CameraQuickSettings.Field.SUPER_STEADY_PRESET,
                SuperSteadyCaptureSpec.HIKE_RUN_PRESET));
        assertTrue(settings.entries().stream().anyMatch(
                entry -> entry.field == CameraQuickSettings.Field.SUPER_STEADY_PRESET));
        assertFalse(settings.entries().stream().anyMatch(
                entry -> entry.field == CameraQuickSettings.Field.SCREEN_OFF));
    }

    @Test public void superSteadyPresetStaysAvailableWhenItsSourceIsNotListed() {
        mode(CameraMode.VIDEO);
        ReflectionHelpers.setStaticField(Build.class, "FINGERPRINT",
                "OPPO/CPH2841IN/OP627CL1:16/BP2A.250605.015/"
                        + "B.R4T2.29f5fc9-54e8c2-574b37:user/release-keys");
        when(camera.getVideoModeCameraId()).thenReturn("3");
        codecs.when(() -> VideoCodecSupport.advertisesQuickVideoFormat(anyInt(), anyInt(), anyInt(),
                anyInt(), anyBoolean(), anyBoolean(), anyBoolean())).thenReturn(false);
        set(Key.KEY_SUPER_STEADY, "1");
        assertTrue(settings.entry(CameraQuickSettings.Field.SUPER_STEADY_PRESET).choices.get(0).enabled);
    }

    @Test public void actualFnEnablesMeasuredUnadvertised4k60ThroughExactRegularSession() {
        verifiedRear4k();
        bindSharedPresentation();
        binding.captureQuickControls.show();
        tile(CameraQuickSettings.Field.FPS);
        option("3");
        assertTrue(PreferenceKeys.isVideoLab());
        assertEquals("60", PreferenceKeys.getVideoLabFps());
        assertEquals("50", PreferenceKeys.getVideoLabBitrate());
        assertEquals("sdr8", PreferenceKeys.getVideoLabColor());
        assertEquals("3840x2160", PreferenceKeys.getVideoResolution());
        assertEquals("0", PreferenceKeys.getVideoSdrSessionType());
        assertEquals("0", PreferenceKeys.getVideoHdrSessionType());
        assertEquals(2, PreferenceKeys.getFpsMode());
        assertEquals(context.getString(R.string.video_lab_fps_badge, "60"),
                sharedTopbar.fpsToggleButton.getText().toString());
        VideoLab.Request request = new VideoLab.Request(PreferenceKeys.getVideoResolution(),
                PreferenceKeys.getVideoLabFps(), PreferenceKeys.getVideoLabBitrate(),
                PreferenceKeys.getVideoLabColor(), PreferenceKeys.isVideoHevc());
        assertEquals(60, request.fps);
        assertEquals(50_000_000, request.bitrate);
        verify(camera, never()).applyFpsRange();
    }

    @Test public void actualFnPromotesMeasuredRearRatesWithoutChangingSavedIndices() {
        bindSharedPresentation();
        for (String[] choice : new String[][]{
                {"2", "3840x2160", "8", "25"},
                {"3", "1920x1080", "4", "50"},
                {"5", "1280x720", "8", "25"}}) {
            verifiedRear4k();
            when(camera.getVideoModeCameraId()).thenReturn(choice[0]);
            set(Key.KEY_VIDEO_RESOLUTION, choice[1]);
            binding.captureQuickControls.show();
            tile(CameraQuickSettings.Field.FPS);
            option(choice[2]);
            assertTrue(PreferenceKeys.isVideoLab());
            assertEquals(choice[3], PreferenceKeys.getVideoLabFps());
            assertEquals(choice[1], PreferenceKeys.getVideoResolution());
            assertEquals("50", PreferenceKeys.getVideoLabBitrate());
            assertEquals("sdr8", PreferenceKeys.getVideoLabColor());
            assertEquals("0", PreferenceKeys.getVideoSdrSessionType());
            assertEquals("0", PreferenceKeys.getVideoHdrSessionType());
            assertEquals(2, PreferenceKeys.getFpsMode());
            VideoLab.Request request = new VideoLab.Request(PreferenceKeys.getVideoResolution(),
                    PreferenceKeys.getVideoLabFps(), PreferenceKeys.getVideoLabBitrate(),
                    PreferenceKeys.getVideoLabColor(), PreferenceKeys.isVideoHevc());
            assertEquals(Integer.parseInt(choice[3]), request.fps);
            assertEquals(50_000_000, request.bitrate);
        }
        verify(camera, never()).applyFpsRange();
    }

    @Test public void actualFnPromotesAllMeasuredLowerRateColorsWithoutChangingSavedIndices() {
        for (String cameraId : new String[]{"2", "3", "4", "5"}) {
            for (String resolution : new String[]{"1280x720", "1920x1080", "3840x2160"}) {
                for (String[] rate : new String[][]{{"8", "25"}, {"4", "50"}}) {
                    for (String color : new String[]{"sdr10", "hlg10", "hdr10"}) {
                        verifiedRear4k();
                        when(camera.getVideoModeCameraId()).thenReturn(cameraId);
                        set(Key.KEY_VIDEO_RESOLUTION, resolution);
                        assertTrue(settings.select(CameraQuickSettings.Field.FPS, rate[0]));
                        assertTrue(settings.select(CameraQuickSettings.Field.COLOR, color));
                        assertTrue(PreferenceKeys.isVideoLab());
                        assertEquals(resolution, PreferenceKeys.getVideoResolution());
                        assertEquals(rate[1], PreferenceKeys.getVideoLabFps());
                        assertEquals(color, PreferenceKeys.getVideoLabColor());
                        assertEquals("50", PreferenceKeys.getVideoLabBitrate());
                        assertEquals("0", PreferenceKeys.getVideoSdrSessionType());
                        assertEquals("0", PreferenceKeys.getVideoHdrSessionType());
                        assertEquals(2, PreferenceKeys.getFpsMode());
                        VideoLab.Request request = new VideoLab.Request(resolution,
                                PreferenceKeys.getVideoLabFps(), PreferenceKeys.getVideoLabBitrate(),
                                PreferenceKeys.getVideoLabColor(), PreferenceKeys.isVideoHevc(),
                                PreferenceKeys.isVideoLabRecordOnlyHdr(),
                                PreferenceKeys.isVideoLabSlowMotion(),
                                PreferenceKeys.isVideoLabRegularSlowMotion());
                        assertEquals(Integer.parseInt(rate[1]), request.fps);
                        assertEquals(50_000_000, request.bitrate);
                        assertFalse(request.slowMotion);
                        assertFalse(request.regularSlowMotion);
                        assertFalse(request.recordOnly);
                    }
                }
            }
        }
        verify(camera, never()).applyFpsRange();
    }

    @Test public void normalFnMeasuredRateClearsInactiveSlowMotionFlags() {
        verifiedRear4k();
        set(Key.KEY_VIDEO_LAB_SLOW_MOTION, "1");
        set(Key.KEY_VIDEO_LAB_REGULAR_SLOW_MOTION, "1");
        assertTrue(settings.select(CameraQuickSettings.Field.FPS, "8"));
        assertFalse(PreferenceKeys.isVideoLabSlowMotion());
        assertFalse(PreferenceKeys.isVideoLabRegularSlowMotion());
        assertTrue(settings.select(CameraQuickSettings.Field.COLOR, "hdr10"));
        VideoLab.Request request = new VideoLab.Request(PreferenceKeys.getVideoResolution(),
                PreferenceKeys.getVideoLabFps(), PreferenceKeys.getVideoLabBitrate(),
                PreferenceKeys.getVideoLabColor(), PreferenceKeys.isVideoHevc(),
                PreferenceKeys.isVideoLabRecordOnlyHdr(), PreferenceKeys.isVideoLabSlowMotion(),
                PreferenceKeys.isVideoLabRegularSlowMotion());
        assertEquals(25, request.fps);
        assertFalse(request.slowMotion);
        assertFalse(request.regularSlowMotion);
    }

    @Test public void crashingHighSpeedRatesAreExplainedAndUnlistedOrdinaryOnesAreTried() {
        List<String> asked = new ArrayList<>();
        ConflictConfirm.setHandler((m, l, y) -> asked.add(m));
        verifiedRear4k();
        assertTrue(settings.select(CameraQuickSettings.Field.FPS, "8"));
        Map<String, ?> before = prefs.getAll();
        assertFalse(settings.select(CameraQuickSettings.Field.FPS, "90"));
        assertEquals(before, prefs.getAll());
        assertTrue(asked.toString(), asked.isEmpty());
        assertTrue(settings.select(CameraQuickSettings.Field.OUTPUT, "avc"));
        assertFalse(PreferenceKeys.isVideoLab());
        assertFalse(PreferenceKeys.isVideoHevc());
        assertEquals("25", Integer.toString(VideoModeSupport.fpsForMode(PreferenceKeys.getFpsMode())));
    }

    @Test public void unlisted4k60IsTriedWhateverTheRouteFirmwareOrCodec() {
        List<String> asked = new ArrayList<>();
        ConflictConfirm.setHandler((m, l, y) -> asked.add(m));
        for (String variant : new String[]{"lens", "route", "codec", "firmware"}) {
            verifiedRear4k();
            set(Key.KEY_VIDEO_HEVC, "codec".equals(variant) ? "0" : "1");
            when(camera.getVideoModeCameraId()).thenReturn("lens".equals(variant) ? "1" : "2");
            when(camera.isDirectVideoCameraRoute()).thenReturn(!"route".equals(variant));
            if ("firmware".equals(variant))
                ReflectionHelpers.setStaticField(Build.class, "FINGERPRINT", "different-firmware");
            assertTrue(variant, settings.select(CameraQuickSettings.Field.FPS, "3"));
            assertEquals(variant, "3840x2160", PreferenceKeys.getVideoResolution());
            assertEquals(variant, "60", PreferenceKeys.isVideoLab() ? PreferenceKeys.getVideoLabFps()
                    : Integer.toString(VideoModeSupport.fpsForMode(PreferenceKeys.getFpsMode())));
        }
        assertTrue(asked.toString(), asked.isEmpty());
    }

    @Test public void verifiedHdrSelectionUsesTestedSessionDespiteMissingAdvertisement() {
        verifiedRear4k();
        when(camera.getVideoModeCameraId()).thenReturn("3"); // non-main PQ delivers 60, main PQ falls short
        set(Key.KEY_FPS_PREVIEW, "3");
        assertTrue(settings.select(CameraQuickSettings.Field.COLOR, "hdr10"));
        assertTrue(PreferenceKeys.isVideoLab());
        assertEquals("hdr10", PreferenceKeys.getVideoLabColor());
        assertEquals("60", PreferenceKeys.getVideoLabFps());
        assertEquals("50", PreferenceKeys.getVideoLabBitrate());
        assertEquals("0", PreferenceKeys.getVideoHdrSessionType());
        assertFalse(PreferenceKeys.isVideoLabRecordOnlyHdr());
    }

    @Test public void main4k60PqThatFailedBeforeAsksAndThenKeepsThePick() {
        verifiedRear4k();
        PreferenceKeys.setCameraID("2");
        set(Key.KEY_FPS_PREVIEW,"3");
        List<Runnable> approvals = new ArrayList<>();
        ConflictConfirm.setHandler((message,label,action) -> {
            assertTrue(message.contains("failed when it was tested"));
            approvals.add(action);
        });
        Map<String, ?> before = prefs.getAll();
        assertFalse(settings.select(CameraQuickSettings.Field.COLOR, "hdr10"));
        assertEquals(before, prefs.getAll());
        assertEquals(1, approvals.size());
        approvals.get(0).run();
        assertFalse(PreferenceKeys.isVideoApv());
        assertEquals("hdr10",PreferenceKeys.getVideoLabColor());
        assertEquals("3840x2160",PreferenceKeys.getVideoResolution());
        assertEquals("60",PreferenceKeys.getVideoLabFps());
    }

    @Test public void eightKHdrPickStaysEightKOnTheLogicalCameraToo() {
        ConflictConfirm.setHandler((message, label, action) -> action.run());
        for (boolean direct : new boolean[]{true, false}) for (String color : new String[]{"hlg10", "hdr10"}) {
            verifiedRear4k();
            when(camera.isDirectVideoCameraRoute()).thenReturn(direct);
            settings.select(CameraQuickSettings.Field.RESOLUTION, "7680x4320");
            settings.select(CameraQuickSettings.Field.COLOR, color);
            assertEquals("7680x4320", PreferenceKeys.getVideoResolution());
            assertEquals(color, PreferenceKeys.getVideoLabColor());
            assertEquals("30", PreferenceKeys.getVideoLabFps());
            assertTrue(PreferenceKeys.isVideoLab());
            verifiedRear4k();
            when(camera.isDirectVideoCameraRoute()).thenReturn(direct);
            settings.select(CameraQuickSettings.Field.COLOR, color);
            settings.select(CameraQuickSettings.Field.RESOLUTION, "7680x4320");
            assertEquals("7680x4320", PreferenceKeys.getVideoResolution());
            assertEquals(color, PreferenceKeys.getVideoLabColor());
        }
    }

    @Test public void failedMeasuredModeSelectionRollsBackRouteAndExactRequestTogether() {
        verifiedRear4k();
        Map<String, ?> before = prefs.getAll();
        doThrow(new IllegalStateException("synthetic presentation failure"))
                .doNothing().when(owner).refreshCaptureSettings();
        assertFalse(settings.select(CameraQuickSettings.Field.FPS, "3"));
        assertEquals(before, prefs.getAll());
        assertFalse(PreferenceKeys.isVideoLab());
        verify(camera, never()).applyFpsRange();
    }




    @Test public void actualFnPromotesMeasured8k30Main10SdrWithoutExtrapolatingHdrOrRate() {
        ConflictConfirm.setHandler((m, l, y) -> { });
        bindSharedPresentation();
        for (String cameraId : new String[]{"2", "3", "4", "5"}) {
            verifiedRear4k();
            when(camera.getVideoModeCameraId()).thenReturn(cameraId);
            binding.captureQuickControls.show();
            tile(CameraQuickSettings.Field.RESOLUTION);
            option("7680x4320");
            tile(CameraQuickSettings.Field.COLOR);
            option("sdr10");
            assertTrue(PreferenceKeys.isVideoLab());
            assertEquals("sdr10", PreferenceKeys.getVideoLabColor());
            assertTrue(settings.entry(CameraQuickSettings.Field.COLOR).detail.startsWith(
                    context.getString(R.string.quick_recorder_only_hdr_available)));
            assertEquals("30", PreferenceKeys.getVideoLabFps());
            assertEquals("50", PreferenceKeys.getVideoLabBitrate());
            assertEquals("0", PreferenceKeys.getVideoSdrSessionType());
            assertEquals(2, PreferenceKeys.getFpsMode());
            Map<String, ?> before = prefs.getAll();
            assertFalse(settings.select(CameraQuickSettings.Field.COLOR, "hlg10"));
            assertFalse(settings.select(CameraQuickSettings.Field.FPS, "90"));
            assertEquals(before, prefs.getAll());
            assertTrue(settings.select(CameraQuickSettings.Field.FPS, "25"));
            assertEquals("7680x4320", PreferenceKeys.getVideoResolution());
        }
        ReflectionHelpers.setStaticField(Build.class, "FINGERPRINT", "different-firmware");
        assertFalse(settings.entry(CameraQuickSettings.Field.COLOR).detail.contains(
                context.getString(R.string.quick_recorder_only_hdr_available)));
    }

    @Test public void actualFnPromotesMeasured8kMain10HigherRatesWithoutExtrapolatingHdr() {
        ConflictConfirm.setHandler((m, l, y) -> { });
        bindSharedPresentation();
        for (String cameraId : new String[]{"2", "3", "4", "5"}) {
            for (String fps : new String[]{"50", "60"}) {
                if ("4".equals(cameraId) || ("2".equals(cameraId) && "50".equals(fps))) continue;
                verifiedRear4k();
                when(camera.getVideoModeCameraId()).thenReturn(cameraId);
                binding.captureQuickControls.show();
                tile(CameraQuickSettings.Field.RESOLUTION);
                option("7680x4320");
                tile(CameraQuickSettings.Field.COLOR);
                option("sdr10");
                tile(CameraQuickSettings.Field.FPS);
                option(fps);
                assertTrue(PreferenceKeys.isVideoLab());
                assertEquals("7680x4320", PreferenceKeys.getVideoResolution());
                assertEquals(fps, PreferenceKeys.getVideoLabFps());
                assertEquals("50", PreferenceKeys.getVideoLabBitrate());
                assertEquals("sdr10", PreferenceKeys.getVideoLabColor());
                assertEquals("0", PreferenceKeys.getVideoSdrSessionType());
                assertEquals("0", PreferenceKeys.getVideoHdrSessionType());
                assertEquals(2, PreferenceKeys.getFpsMode());
                Map<String, ?> before = prefs.getAll();
                assertFalse(settings.select(CameraQuickSettings.Field.COLOR, "hlg10"));
                assertFalse(settings.select(CameraQuickSettings.Field.COLOR, "hdr10"));
                assertFalse(settings.select(CameraQuickSettings.Field.FPS, "90"));
                assertEquals(before, prefs.getAll());
            }
        }
    }











    @Test public void retainedHdr60TimingFailuresRequireConfirmationWithoutRemovingPassingHdr50() {
        ConflictConfirm.setHandler((message, label, yes) -> { });
        for (String cameraId : new String[]{"2", "3", "4", "5"}) {
            for (String color : new String[]{"hlg10", "hdr10"}) {
                verifiedRear4k();
                when(camera.getVideoModeCameraId()).thenReturn(cameraId);
                set(Key.KEY_VIDEO_RESOLUTION, "7680x4320");
                set(Key.KEY_VIDEO_LAB, "1");
                set(Key.KEY_VIDEO_LAB_FPS, "30");
                set(Key.KEY_VIDEO_LAB_COLOR, color);
                set(Key.KEY_VIDEO_LAB_RECORD_ONLY_HDR, "1");
                CameraQuickSettings.Entry rates = settings.entry(CameraQuickSettings.Field.FPS);
                assertTrue(rates.choices.stream().anyMatch(c -> c.value.equals("60") && c.enabled && c.conflict));
                assertEquals("3".equals(cameraId) || "5".equals(cameraId),
                        rates.choices.stream().anyMatch(c -> c.value.equals("50") && c.enabled && !c.conflict));
                Map<String, ?> before = prefs.getAll();
                assertFalse(settings.select(CameraQuickSettings.Field.FPS, "60"));
                assertEquals(before, prefs.getAll());
            }
        }
    }




    @Test public void measuredApvRequiresConsentAndKeepsExactSixtyFpsAtRecall() {
        verifiedRear4k();
        PreferenceKeys.setCameraID("2");
        set(Key.KEY_VIDEO_RESOLUTION,"7680x4320");
        set(Key.KEY_FPS_PREVIEW,"3");
        var option = settings.apvChoices().stream().filter(t -> t.color().equals("hdr10")).findFirst().orElseThrow();
        List<Runnable> yes = new ArrayList<>();
        ConflictConfirm.setHandler((msg,label,action) -> {
            assertTrue(msg.contains("preview pauses"));
            yes.add(action);
        });
        Map<String,?> before = prefs.getAll();
        settings.selectApv(option);
        assertEquals(before, prefs.getAll());
        yes.get(0).run();
        assertTrue(PreferenceKeys.isVideoApv());
        assertTrue(PreferenceKeys.isVideoLabRecordOnlyHdr());
        assertEquals("60", PreferenceKeys.getVideoLabFps());
        assertEquals("60", settings.entry(CameraQuickSettings.Field.FPS).value);
        assertEquals("hdr10", PreferenceKeys.getVideoLabColor());
        assertEquals(200, PreferenceKeys.getVideoBitrateMbps());
        verify(camera).restartCamera();
    }

    @Test public void actualRecorderOnlyStartNeverPutsAModalOverStop() throws Exception {
        Activity activity = mock(Activity.class);
        fragment.activity = activity;
        when(fragment.getView()).thenReturn(new View(context));
        doAnswer(call -> {
            ((Runnable) call.getArgument(0)).run();
            return null;
        }).when(activity).runOnUiThread(any());
        when(camera.isRecorderOnlyEightKRecording()).thenReturn(true);
        CameraEventsListener events = recordingEvents();
        android.app.Dialog previous = ShadowDialog.getLatestDialog();
        events.onVideoRecordingStarted();
        events.onVideoRecordingStarted();
        shadowOf(android.os.Looper.getMainLooper()).idle();
        assertSame(previous, ShadowDialog.getLatestDialog());
        verify(camera, never()).VideoStart();
    }

    @Test public void queuedStartWarningRechecksLiveRecordingAndFragmentView() throws Exception {
        Activity activity = mock(Activity.class);
        fragment.activity = activity;
        when(fragment.getView()).thenReturn(new View(context));
        List<Runnable> queue = new ArrayList<>();
        doAnswer(call -> {
            queue.add(call.getArgument(0));
            return null;
        }).when(activity).runOnUiThread(any());
        android.app.Dialog previous = ShadowDialog.getLatestDialog();
        CameraEventsListener events = recordingEvents();
        when(camera.isRecorderOnlyEightKRecording()).thenReturn(true);
        events.onVideoRecordingStarted();
        when(camera.isRecorderOnlyEightKRecording()).thenReturn(false);
        queue.remove(0).run();
        assertSame(previous, ShadowDialog.getLatestDialog());
        events.onVideoRecordingStarted();
        when(camera.isRecorderOnlyEightKRecording()).thenReturn(true);
        when(fragment.getView()).thenReturn(null);
        queue.remove(0).run();
        assertSame(previous, ShadowDialog.getLatestDialog());
    }

    @Test public void screenOffControlPersistsAndOwnsTheRecorderOnlyRequest() {
        mode(CameraMode.VIDEO);
        Application application = RuntimeEnvironment.getApplication();
        shadowOf(application).grantPermissions(
                android.Manifest.permission.CAMERA,
                android.Manifest.permission.RECORD_AUDIO,
                android.Manifest.permission.POST_NOTIFICATIONS);
        shadowOf(application.getSystemService(android.app.NotificationManager.class))
                .setNotificationsEnabled(true);

        CameraQuickSettings.Entry entry =
                settings.entry(CameraQuickSettings.Field.SCREEN_OFF);
        assertEquals("0", entry.value);
        assertTrue(entry.choices.stream()
                .filter(choice -> "1".equals(choice.value)).findFirst().get().enabled);
        assertTrue(settings.select(CameraQuickSettings.Field.SCREEN_OFF, "1"));
        assertTrue(PreferenceKeys.isVideoScreenOffRecording());
        verify(camera).setScreenOffRecordingRequested(true);

        assertTrue(settings.select(CameraQuickSettings.Field.SCREEN_OFF, "0"));
        assertFalse(PreferenceKeys.isVideoScreenOffRecording());
        verify(camera).setScreenOffRecordingRequested(false);
    }

    @Test public void rawOnlyPhotoCanRecallWithDormantColorChoice() {
        mode(CameraMode.PHOTO);
        set(Key.KEY_SAVE_RAW, "2");
        assertEquals("jpeg2", settings.entry(CameraQuickSettings.Field.OUTPUT).value);
        assertFalse(settings.savedModeRestoreProblems(CameraMode.PHOTO).stream()
                .anyMatch(value -> value.contains(context.getString(R.string.quick_color))));
        assertEquals(2, PreferenceKeys.isSaveRaw());
    }

    @Test public void savedModeRecallReportsEveryUnavailableVideoSetting() {
        mode(CameraMode.VIDEO);
        set(Key.KEY_VIDEO_HEVC, "1");
        set(Key.KEY_EIS_PHOTO, "1");
        set(Key.KEY_VIDEO_OIS, "1");
        CameraCharacteristics chars = camera.getVideoModeCharacteristics();
        when(chars.get(CameraCharacteristics.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES))
                .thenReturn(new int[]{CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE_OFF});
        when(chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION))
                .thenReturn(new int[]{CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_OFF});
        codecs.when(() -> VideoCodecSupport.advertisesQuickVideoFormat(anyInt(), anyInt(), anyInt(),
                anyInt(), anyBoolean(), anyBoolean(), anyBoolean())).thenReturn(false);

        // Missing advertisement alone is no reason to doubt a saved mode.
        assertTrue(settings.savedModeRestoreProblems(CameraMode.VIDEO).isEmpty());
        set(Key.KEY_VIDEO_LAB_FPS, "120");
        List<String> problems = settings.savedModeRestoreProblems(CameraMode.VIDEO);

        assertTrue(problems.stream().anyMatch(value -> value.contains(
                context.getString(R.string.quick_output))));
        // Stabilization differs by lens and is adjusted silently, never a restore error.
        assertFalse(problems.stream().anyMatch(value -> value.contains(
                context.getString(R.string.quick_stabilization))));
        assertTrue(problems.stream().anyMatch(value -> value.contains(
                context.getString(R.string.quick_bitrate))));
    }

    @Test public void savedModeRecallReportsOnlyApplicableIntervalAndConfiguredPhotoSize() {
        mode(CameraMode.PHOTO);
        set(Key.KEY_EIS_PHOTO, "1");
        set(Key.KEY_VIDEO_OIS, "1");
        set(Key.KEY_INTERVAL_CAPTURE_COUNT, "8");
        set(Key.KEY_INTERVAL_CAPTURE_PERIOD, "15");
        set(Key.KEY_PHOTO_RESOLUTION, "1024x768");
        when(camera.getConfiguredRawSize()).thenReturn(new Size(4096, 3072));

        List<String> unsupported = settings.savedModeRestoreProblems(CameraMode.PHOTO);

        assertTrue(unsupported.stream().anyMatch(value -> value.contains("1024x768")
                && value.contains("4096x3072")));
        assertFalse(unsupported.stream().anyMatch(value -> value.contains(
                context.getString(R.string.quick_stabilization))));
        assertFalse(unsupported.stream().anyMatch(value -> value.contains(
                context.getString(R.string.quick_interval_count))));
        when(camera.getIntervalCaptureUnavailableReason())
                .thenReturn(R.string.interval_capture_unavailable);
        assertTrue(settings.savedModeRestoreProblems(CameraMode.PHOTO).stream()
                .anyMatch(value -> value.contains(context.getString(R.string.quick_interval_count))
                        && value.contains("8 @ 15s")));
    }

    private CameraEventsListener recordingEvents() throws Exception {
        Class<?> type = Class.forName(CameraFragment.class.getName() + "$CameraEventsListenerImpl");
        Constructor<?> constructor = type.getDeclaredConstructor(CameraFragment.class);
        constructor.setAccessible(true);
        return (CameraEventsListener) constructor.newInstance(fragment);
    }

    @Test public void ordinary240UsesHighSpeedTableAndPersistsExactRateWithoutLab() {
        ReflectionHelpers.setStaticField(Build.class, "MODEL", "HFR-capable fixture");
        ConflictConfirm.setHandler((m, l, y) -> { });
        mode(CameraMode.VIDEO);
        set(Key.KEY_VIDEO_LAB, "0");
        CameraCharacteristics chars = camera.getVideoModeCharacteristics();
        StreamConfigurationMap map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        when(chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)).thenReturn(new int[]{
                CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO});
        when(map.getHighSpeedVideoSizes()).thenReturn(new Size[]{new Size(1920, 1080)});
        when(map.getHighSpeedVideoFpsRangesFor(new Size(1920, 1080)))
                .thenReturn(new Range[]{new Range<>(120, 120), new Range<>(240, 240)});
        assertTrue(settings.select(CameraQuickSettings.Field.FPS, "7"));
        assertEquals(7, PreferenceKeys.getFpsMode());
        assertFalse(PreferenceKeys.isVideoLab());
        assertTrue(settings.configurationLabel(null).contains("240 fps"));
        verify(camera).applyFpsRange();
        assertFalse(settings.select(CameraQuickSettings.Field.RESOLUTION, "3840x2160"));
        assertEquals("1920x1080", PreferenceKeys.getVideoResolution());
        when(camera.isDirectVideoCameraRoute()).thenReturn(false);
        assertTrue(settings.entry(CameraQuickSettings.Field.FPS).choices.stream()
                .filter(choice -> choice.value.equals("7")).findFirst().get().conflict);
    }

    @Test public void unavailableHighRateLeavesPreferencesAndCameraUntouched() {
        ConflictConfirm.setHandler((m, l, y) -> { });
        mode(CameraMode.VIDEO);
        set(Key.KEY_VIDEO_LAB, "0");
        Map<String, ?> before = prefs.getAll();
        assertFalse(settings.select(CameraQuickSettings.Field.FPS, "7"));
        assertEquals(before, prefs.getAll());
        verify(camera, never()).applyFpsRange();
        verify(camera, never()).restartCamera();
    }

    @Test public void ordinary4k100PersistsOnlyWhenExactRouteIsAdvertised() {
        ReflectionHelpers.setStaticField(Build.class, "MODEL", "HFR-capable fixture");
        ConflictConfirm.setHandler((m, l, y) -> { });
        mode(CameraMode.VIDEO);
        set(Key.KEY_VIDEO_LAB, "0");
        set(Key.KEY_VIDEO_RESOLUTION, "3840x2160");
        CameraCharacteristics chars = camera.getVideoModeCharacteristics();
        StreamConfigurationMap map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        when(map.getOutputSizes(MediaRecorder.class)).thenReturn(new Size[]{new Size(3840, 2160)});
        when(map.getOutputMinFrameDuration(MediaRecorder.class, new Size(3840, 2160)))
                .thenReturn(10_000_000L);
        Map<String, ?> before = prefs.getAll();
        assertFalse(settings.select(CameraQuickSettings.Field.FPS, "9"));
        assertEquals(before, prefs.getAll());
        when(chars.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES))
                .thenReturn(new Range[]{new Range<>(100, 100)});
        assertTrue(settings.select(CameraQuickSettings.Field.FPS, "9"));
        assertEquals(9, PreferenceKeys.getFpsMode());
        assertFalse(PreferenceKeys.isVideoLab());
        assertEquals("3840x2160", PreferenceKeys.getVideoResolution());
        assertTrue(settings.configurationLabel(null).contains("100 fps"));
        verify(camera).applyFpsRange();
    }

    @Test public void photoShowsAutoPreviewWithoutErasingSavedHighSpeedVideoSelection() {
        mode(CameraMode.PHOTO);
        set(Key.KEY_VIDEO_LAB, "0");
        set(Key.KEY_FPS_PREVIEW, "7");
        bindSharedPresentation();
        assertEquals("0", settings.entry(CameraQuickSettings.Field.FPS).value);
        assertTrue(settings.configurationLabel(null).contains("Auto fps"));
        ReflectionHelpers.callInstanceMethod(owner, "syncFpsButton",
                ReflectionHelpers.ClassParameter.from(CameraMode.class, CameraMode.PHOTO));
        assertEquals("", sharedTopbar.fpsToggleButton.getText().toString());
        assertEquals(7, PreferenceKeys.getFpsMode());
        mode(CameraMode.VIDEO);
        assertTrue(settings.configurationLabel(null).contains("240 fps"));
    }

    @Test public void subjectControlsKeepDefaultsAndRequireExplicitTapWithHonestEyeFallback() {
        assertFalse(PreferenceKeys.isTappedSubjectFocus());
        assertEquals(com.particlesdevs.photoncamera.control.SubjectFocusPolicy.Target.AUTO_EYE,
                PreferenceKeys.getSubjectFocusTarget());
        assertEquals(com.particlesdevs.photoncamera.control.SubjectFocusPolicy.Response.NORMAL,
                PreferenceKeys.getSubjectFocusResponse());
        binding.captureQuickControls.show();
        tile(CameraQuickSettings.Field.SUBJECT);
        assertTrue(settings.entry(CameraQuickSettings.Field.SUBJECT).detail.contains("Tap"));
        option("FACE");
        assertTrue(PreferenceKeys.isTappedSubjectFocus());
        assertEquals(com.particlesdevs.photoncamera.control.SubjectFocusPolicy.Target.FACE,
                PreferenceKeys.getSubjectFocusTarget());
        tile(CameraQuickSettings.Field.RESPONSE);
        option("FAST");
        assertEquals(com.particlesdevs.photoncamera.control.SubjectFocusPolicy.Response.FAST,
                PreferenceKeys.getSubjectFocusResponse());
        tile(CameraQuickSettings.Field.SUBJECT);
        assertTrue(settings.entry(CameraQuickSettings.Field.SUBJECT).choices.get(4).label.contains("fallback"));
        option("OFF");
        assertFalse(PreferenceKeys.isTappedSubjectFocus());
        verify(camera,times(3)).applySubjectFocusConfiguration();
        verify(camera,never()).trySelectSubjectFocus(anyFloat(),anyFloat(),any(),anyBoolean());
        verify(camera,never()).restartCamera();
        verify(camera,never()).applyFocusConfiguration(anyBoolean());
    }

    @Test public void subjectControlsOfferExplicitOptInAutomaticFaceAndEyeAcquisition() {
        CameraQuickSettings.Entry subject = settings.entry(CameraQuickSettings.Field.SUBJECT);
        assertEquals(List.of("OFF","BODY","AUTO_BODY","FACE","EYE","AUTO_FACE","AUTO_EYE"),
                subject.choices.stream().map(choice -> choice.value).toList());
        assertTrue(settings.select(CameraQuickSettings.Field.SUBJECT,"AUTO_FACE"));
        assertTrue(PreferenceKeys.isTappedSubjectFocus());
        assertEquals(com.particlesdevs.photoncamera.control.SubjectFocusPolicy.Target.AUTO_FACE,
                PreferenceKeys.getSubjectFocusTarget());
        assertTrue(subject.detail.toLowerCase(java.util.Locale.ROOT).contains("auto"));
        assertTrue(subject.detail.toLowerCase(java.util.Locale.ROOT).contains("identity"));
    }

    @Test public void unsupportedSubjectRouteExplainsWhyButCanAlwaysTurnTrackingOff() {
        set(Key.KEY_TAPPED_SUBJECT_FOCUS,"1");
        when(camera.getSubjectFocusUnavailableReason()).thenReturn(R.string.subject_focus_controls_geometry);
        CameraQuickSettings.Entry subject = settings.entry(CameraQuickSettings.Field.SUBJECT);
        assertTrue(subject.choices.get(0).enabled);
        assertFalse(subject.choices.get(1).enabled);
        assertFalse(subject.choices.get(2).enabled);
        assertFalse(subject.choices.get(3).enabled);
        assertFalse(subject.choices.get(4).enabled);
        assertTrue(subject.detail.contains("EIS"));
        assertFalse(settings.select(CameraQuickSettings.Field.SUBJECT,"EYE"));
        assertFalse(settings.select(CameraQuickSettings.Field.RESPONSE,"FAST"));
        assertTrue(settings.select(CameraQuickSettings.Field.SUBJECT,"OFF"));
        assertFalse(PreferenceKeys.isTappedSubjectFocus());
    }

    @Test public void rejectedSubjectApplicationRollsBackNewKeysAndKeepsManualReleaseSettings() {
        Map<String,?> before = prefs.getAll();
        doThrow(new IllegalStateException("owned route changed")).when(camera).applySubjectFocusConfiguration();
        assertFalse(settings.select(CameraQuickSettings.Field.SUBJECT,"FACE"));
        assertEquals(before,prefs.getAll());
        assertFalse(PreferenceKeys.isTappedSubjectFocus());
    }

    @Test public void smallAndWideZonesUseExistingPreferencesAndRetainFocusMode() {
        String previousAf = prefs.getString(Key.KEY_AF_MODE.mValue, null);
        for (String policy : new String[]{"spot", "zone", "wide"}) {
            binding.captureQuickControls.show();
            tile(CameraQuickSettings.Field.AF_AREA);
            option(policy);
            assertEquals(policy, PreferenceKeys.getAfRegionPolicy());
            assertEquals(previousAf, prefs.getString(Key.KEY_AF_MODE.mValue, null));
        }
        verify(camera, times(3)).applyFocusConfiguration(false);
        verify(camera, never()).applyFocusConfiguration(true);
        assertTrue(settings.entry(CameraQuickSettings.Field.FOCUS).detail.contains("lens speed"));
        assertTrue(settings.entry(CameraQuickSettings.Field.RESPONSE).detail.contains("not lens motor speed"));
    }

    @Test public void zonesWithoutLensRegionSupportRejectBeforePreferenceMutation() {
        ConflictConfirm.setHandler((message, label, yes) -> { });
        when(CaptureController.mCameraCharacteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF))
                .thenReturn(0);
        Map<String, ?> before = prefs.getAll();
        assertFalse(settings.select(CameraQuickSettings.Field.AF_AREA, "spot"));
        assertFalse(settings.select(CameraQuickSettings.Field.AF_AREA, "wide"));
        assertEquals(before, prefs.getAll());
        verify(camera, never()).applyFocusConfiguration(anyBoolean());
    }

    @Test public void singleRegionLensOffersZoneAndOneSpotWithoutMulti() {
        when(CaptureController.mCameraCharacteristics.get(CameraCharacteristics.CONTROL_MAX_REGIONS_AF))
                .thenReturn(1);
        var choices = settings.entry(CameraQuickSettings.Field.AF_AREA).choices;
        assertEquals(1, choices.stream().filter(c -> c.value.startsWith("spot")).count());
        assertFalse(choices.stream().anyMatch(c -> c.value.equals("regions")));
        assertTrue(settings.select(CameraQuickSettings.Field.AF_AREA, "zone"));
        assertEquals("zone", PreferenceKeys.getAfRegionPolicy());
        verify(camera).applyFocusConfiguration(false);
    }

    @Test public void committedModeSurvivesPreferencesRecreationAndStartupDefaults() {
        for (CameraMode mode : new CameraMode[]{CameraMode.VIDEO, CameraMode.PHOTO,
                CameraMode.NIGHT, CameraMode.RAWVIDEO}) {
            assertTrue(owner.selectMoreMode(mode));
            assertEquals(mode.ordinal(), PreferenceKeys.getCameraModeOrdinal());
            SettingsManager reopened = new SettingsManager(context);
            PreferenceKeys.initialise(reopened);
            PreferenceKeys.setDefaults(context);
            assertEquals(mode.ordinal(), PreferenceKeys.getCameraModeOrdinal());
            assertEquals(Integer.toString(mode.ordinal()),
                    reopened.getDefaultPreferences().getString(Key.CAMERA_MODE.mValue, null));
        }
        verify(camera, never()).VideoStart();
        verify(camera, never()).takePicture();
    }

    @Test public void trackingTilesAreNotOfferedForRawNightOrUnlimited() {
        for (CameraMode mode : new CameraMode[]{CameraMode.RAWVIDEO,CameraMode.NIGHT,CameraMode.UNLIMITED}) {
            mode(mode);
            assertTrue(settings.entries().stream().noneMatch(entry ->
                    entry.field == CameraQuickSettings.Field.SUBJECT || entry.field == CameraQuickSettings.Field.RESPONSE));
        }
    }

    @Test public void nightAstroControlIsExplicitAndDefaultsOffWithoutChangingMode() {
        mode(CameraMode.NIGHT);
        assertFalse(PreferenceKeys.isAstrophotographyEnabled());
        CameraQuickSettings.Entry astro = settings.entry(CameraQuickSettings.Field.ASTRO);
        assertEquals("OFF",astro.value);
        assertTrue(astro.detail.toLowerCase(java.util.Locale.ROOT).contains("tripod"));
        assertTrue(settings.select(CameraQuickSettings.Field.ASTRO,"ON"));
        assertTrue(PreferenceKeys.isAstrophotographyEnabled());
        assertEquals(CameraMode.NIGHT, PhotonCamera.getSettings().selectedMode);
        assertTrue(settings.select(CameraQuickSettings.Field.ASTRO,"OFF"));
        assertFalse(PreferenceKeys.isAstrophotographyEnabled());
    }

    @Test public void intervalControlsDefaultOffWithoutPersistingOrChangingTheRoute() {
        Map<String, ?> before = prefs.getAll();
        assertEquals(1, PreferenceKeys.getIntervalCaptureCount());
        assertEquals(30_000L, PreferenceKeys.getIntervalCapturePeriodMillis());
        assertEquals("1", settings.entry(CameraQuickSettings.Field.SEQUENCE).value);
        assertTrue(settings.entry(CameraQuickSettings.Field.INTERVAL).choices.stream().noneMatch(choice -> choice.enabled));
        assertEquals(before, prefs.getAll());
        for (CameraMode mode : new CameraMode[]{CameraMode.VIDEO, CameraMode.RAWVIDEO,
                CameraMode.MOTION, CameraMode.UNLIMITED}) {
            mode(mode);
            assertTrue(settings.entries().stream().noneMatch(entry ->
                    entry.field == CameraQuickSettings.Field.SEQUENCE || entry.field == CameraQuickSettings.Field.INTERVAL));
        }
        verify(camera, never()).restartCamera();
        verify(camera, never()).applyFocusConfiguration(anyBoolean());
    }

    @Test public void intervalChoicesPersistOnlyExplicitCountAndPeriod() {
        Map<String, ?> before = new java.util.HashMap<>(prefs.getAll());
        assertTrue(settings.select(CameraQuickSettings.Field.SEQUENCE, "30"));
        assertTrue(settings.select(CameraQuickSettings.Field.INTERVAL, "60"));
        assertEquals(30, PreferenceKeys.getIntervalCaptureCount());
        assertEquals(60_000L, PreferenceKeys.getIntervalCapturePeriodMillis());
        Map<String, Object> expected = new java.util.HashMap<>(before);
        expected.put(Key.KEY_INTERVAL_CAPTURE_COUNT.mValue, "30");
        expected.put(Key.KEY_INTERVAL_CAPTURE_PERIOD.mValue, "60");
        assertEquals(expected, prefs.getAll());
        verify(camera, never()).restartCamera();
        verify(camera, never()).applyFocusConfiguration(anyBoolean());
        verify(camera, never()).applyVideoStabilization();
    }

    @Test public void actualIntervalTileOffersTwoShotsWithoutTestOnlyPreferenceInjection() {
        mode(CameraMode.PHOTO);
        bindSharedPresentation();
        binding.captureQuickControls.show();
        tile(CameraQuickSettings.Field.SEQUENCE);
        option("2");
        assertEquals(2, PreferenceKeys.getIntervalCaptureCount());
        assertEquals("2", settings.entry(CameraQuickSettings.Field.SEQUENCE).value);
        tile(CameraQuickSettings.Field.SEQUENCE);
        option("1");
        assertEquals(1, PreferenceKeys.getIntervalCaptureCount());
        verify(camera, never()).takePicture();
        verify(camera, never()).restartCamera();
        verify(camera, never()).applyFocusConfiguration(anyBoolean());
    }

    @Test public void movieOutputPersistsAndTheShutterStartsAndStopsAnOwnedTimelapse()
            throws Exception {
        mode(CameraMode.PHOTO);
        set(Key.KEY_INTERVAL_CAPTURE_COUNT, "2");
        set(Key.KEY_INTERVAL_CAPTURE_PERIOD, "5");
        set(Key.KEY_TIMELAPSE_MOVIE, "0");
        when(camera.getTimelapseCaptureState()).thenReturn(
                new com.particlesdevs.photoncamera.capture.TimelapseCaptureSession.State(
                        false, false, 0, 0));

        CameraQuickSettings.Entry entry =
                settings.entry(CameraQuickSettings.Field.TIMELAPSE);
        assertEquals("0", entry.value);
        assertTrue(entry.choices.stream()
                .filter(choice -> "1".equals(choice.value)).findFirst().get().enabled);
        assertTrue(settings.select(CameraQuickSettings.Field.TIMELAPSE, "1"));
        assertTrue(PreferenceKeys.isTimelapseMovie());

        CameraFragment fragment = mock(CameraFragment.class);
        fragment.captureController = camera;
        CameraUIController controller = new CameraUIController(fragment);
        View shutter = new View(context);
        shutter.setId(com.particlesdevs.photoncamera.R.id.shutter_button);
        ReflectionHelpers.setField(controller, "shutterButton", shutter);
        ReflectionHelpers.callInstanceMethod(controller, "onTimerFinished");
        org.mockito.ArgumentCaptor<TimelapseCaptureSpec> spec =
                org.mockito.ArgumentCaptor.forClass(TimelapseCaptureSpec.class);
        verify(camera).startTimelapseCapture(spec.capture());
        assertEquals(TimelapseCaptureSpec.Variant.NORMAL, spec.getValue().variant());
        assertEquals(2, spec.getValue().frameCount());
        assertEquals(5_000, spec.getValue().intervalMillis());

        when(camera.hasIntervalCapture()).thenReturn(true);
        when(camera.isIntervalCaptureActive()).thenReturn(true);
        when(camera.getTimelapseCaptureState()).thenReturn(
                new com.particlesdevs.photoncamera.capture.TimelapseCaptureSession.State(
                        true, false, 1, 2));
        controller.onClick(shutter);
        verify(camera).stopTimelapseCapture();
        verify(camera, never()).stopIntervalCapture();
    }

    @Test public void unsupportedVideoRateCannotBecomeATimelapseMovieChoice() {
        mode(CameraMode.PHOTO);
        set(Key.KEY_INTERVAL_CAPTURE_COUNT, "2");
        set(Key.KEY_VIDEO_LAB_FPS, "240");
        assertFalse(settings.entry(CameraQuickSettings.Field.TIMELAPSE).choices.stream()
                .filter(choice -> "1".equals(choice.value)).findFirst().get().enabled);
        assertFalse(settings.select(CameraQuickSettings.Field.TIMELAPSE, "1"));
        assertFalse(PreferenceKeys.isTimelapseMovie());
    }

    @Test public void singleFrameSequenceClearsMovieAndSavedRecallRejectsContradictions() {
        mode(CameraMode.PHOTO);
        set(Key.KEY_INTERVAL_CAPTURE_COUNT, "2");
        assertTrue(settings.select(CameraQuickSettings.Field.TIMELAPSE, "1"));
        assertTrue(settings.select(CameraQuickSettings.Field.SEQUENCE, "1"));
        assertFalse(PreferenceKeys.isTimelapseMovie());

        set(Key.KEY_TIMELAPSE_MOVIE, "1");
        assertTrue(settings.savedModeRestoreProblems(CameraMode.PHOTO).stream()
                .anyMatch(value -> value.contains(
                        context.getString(R.string.quick_timelapse_movie))));
    }

    @Test public void unavailableIntervalRouteExplainsWhyWithoutChangingOtherSettings() {
        when(camera.getIntervalCaptureUnavailableReason()).thenReturn(R.string.interval_capture_unavailable);
        Map<String, ?> before = prefs.getAll();
        CameraQuickSettings.Entry entry = settings.entry(CameraQuickSettings.Field.SEQUENCE);
        assertTrue(entry.choices.get(0).enabled);
        assertTrue(entry.choices.stream().skip(1).noneMatch(choice -> choice.enabled));
        assertTrue(entry.detail.contains("RAW"));
        assertFalse(settings.select(CameraQuickSettings.Field.SEQUENCE, "10"));
        assertEquals(before, prefs.getAll());
        verify(camera, never()).restartCamera();
    }

    @Test public void activeIntervalShutterStopsAndPauseDoesNotStartAnotherCapture() {
        when(camera.hasIntervalCapture()).thenReturn(true);
        when(camera.isIntervalCaptureActive()).thenReturn(true);
        CameraFragment fragment = mock(CameraFragment.class);
        fragment.captureController = camera;
        CameraUIController controller = new CameraUIController(fragment);
        View shutter = new View(context);
        shutter.setId(R.id.shutter_button);
        controller.onClick(shutter);
        assertFalse(controller.onCameraModeChanged(CameraMode.VIDEO));
        controller.onPause();
        verify(camera, times(2)).stopIntervalCapture();
        verify(camera, never()).takePicture();
        verify(camera, never()).restartCamera();
    }

    @Test public void malformedIntervalPreferencesRemainAnExplicitUnavailableControl() {
        set(Key.KEY_INTERVAL_CAPTURE_COUNT, "301");
        assertThrows(IllegalArgumentException.class, PreferenceKeys::getIntervalCaptureCount);
        assertFalse(settings.select(CameraQuickSettings.Field.SEQUENCE, "10"));
        set(Key.KEY_INTERVAL_CAPTURE_COUNT, "30");
        set(Key.KEY_INTERVAL_CAPTURE_PERIOD, "9223372036854775807");
        assertThrows(IllegalArgumentException.class, PreferenceKeys::getIntervalCapturePeriodMillis);
        assertFalse(settings.select(CameraQuickSettings.Field.INTERVAL, "60"));
        verify(camera, never()).restartCamera();
    }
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

    private void bindSharedPresentation() {
        CameraFragment fragment = ReflectionHelpers.getField(owner, "cameraFragment");
        CameraFragmentBinding full = mock(CameraFragmentBinding.class);
        sharedTopbar = LayoutMainTopbarBinding.inflate(LayoutInflater.from(context));
        sharedBar = new SettingsBarLayout(context, null);
        ReflectionHelpers.setField(full, "layoutTopbar", sharedTopbar);
        ReflectionHelpers.setField(full, "settingsBar", sharedBar);
        fragment.cameraFragmentBinding = full;
        SettingsBarEntryProvider provider = new SettingsBarEntryProvider();
        provider.createEntries();
        provider.addEntries(sharedBar);
        ReflectionHelpers.setField(fragment, "settingsBarEntryProvider", provider);
        doCallRealMethod().when(fragment).refreshCaptureSettingsEntries();
        ReflectionHelpers.setField(owner, "mQuickSettings", settings);
        ReflectionHelpers.setField(owner, "mQuickControls", binding.captureQuickControls);
        ReflectionHelpers.setField(owner, "mConfigurationHud", binding.captureConfigurationHud);
        owner.refreshCaptureSettings();
        clearInvocations(camera, owner);
    }

    private void assertNormalFpsIcon(int drawable) {
        FpsButton button = sharedTopbar.fpsToggleButton;
        assertTrue(button.isEnabled());
        assertEquals("", button.getText().toString());
        assertTrue(button.getBackground() instanceof InsetDrawable);
        assertEquals(drawable, shadowOf(((InsetDrawable) button.getBackground()).getDrawable())
                .getCreatedFromResId());
    }

    private void assertLegacySelection(int row, int selected, int summary) {
        View entry = sharedBar.findViewById(row);
        assertNotNull(entry);
        assertTrue(entry.findViewById(selected).isSelected());
        assertEquals(context.getString(summary),
                ((TextView) entry.findViewById(android.R.id.summary)).getText().toString());
    }

    private void assertPresentationDidNotReconfigureCapture() {
        verify(camera, never()).restartCamera();
        verify(camera, never()).beginPreviewModeChange();
        verify(camera, never()).VideoStart();
        verify(camera, never()).callUnlimitedStart();
        verify(owner, never()).refresh(anyBoolean());
        verify(owner, never()).initModeState(any());
        verify(owner, never()).activateShutterButton(anyBoolean());
        verify(owner, never()).lockUIForBurst(anyBoolean());
    }

    @Test public void fnNormalFpsRefreshesRealBadgeAndLegacySelectionInBothDirections() {
        mode(CameraMode.VIDEO);
        set(Key.KEY_VIDEO_LAB, "0");
        set(Key.KEY_VIDEO_HDR, "0");
        set(Key.KEY_FPS_PREVIEW, "1");
        bindSharedPresentation();
        sharedBar.setChildVisibility(R.id.timer_entry_layout, View.GONE);
        sharedBar.setChildVisibility(R.id.saveraw_entry_layout, View.GONE);
        binding.captureQuickControls.show();
        tile(CameraQuickSettings.Field.FPS);
        option("3");
        assertNormalFpsIcon(R.drawable.fps60_select_24px);
        assertLegacySelection(R.id.fps_entry_layout, R.id.fps60_button, R.string.fps_60);
        assertTrue(binding.captureConfigurationHud.getText().toString().contains("60 fps"));
        option("1");
        assertNormalFpsIcon(R.drawable.fps24_select_24px);
        assertLegacySelection(R.id.fps_entry_layout, R.id.fps24_button, R.string.fps_24);
        assertFalse(sharedBar.findViewById(R.id.fps60_button).isSelected());
        assertEquals(View.GONE, sharedBar.findViewById(R.id.timer_entry_layout).getVisibility());
        assertEquals(View.GONE, sharedBar.findViewById(R.id.saveraw_entry_layout).getVisibility());
        verify(camera, times(2)).applyFpsRange();
        assertPresentationDidNotReconfigureCapture();
    }

    @Test public void fnLabEntryFpsChangeAndAvcExitRefreshRealBadgeAndRowVisibility() {
        mode(CameraMode.VIDEO);
        set(Key.KEY_VIDEO_LAB, "0");
        set(Key.KEY_VIDEO_HDR, "0");
        set(Key.KEY_FPS_PREVIEW, "3");
        set(Key.KEY_VIDEO_BITRATE, "50");
        bindSharedPresentation();
        binding.captureQuickControls.show();
        tile(CameraQuickSettings.Field.COLOR);
        option("sdr10");
        assertTrue(PreferenceKeys.isVideoLab());
        assertTrue(PreferenceKeys.isVideoHevc());
        assertFalse(sharedTopbar.fpsToggleButton.isEnabled());
        assertEquals(context.getString(R.string.video_lab_fps_badge, "60"),
                sharedTopbar.fpsToggleButton.getText().toString());
        assertEquals(View.GONE, sharedBar.findViewById(R.id.fps_entry_layout).getVisibility());
        tile(CameraQuickSettings.Field.FPS);
        option("30");
        assertEquals(context.getString(R.string.video_lab_fps_badge, "30"),
                sharedTopbar.fpsToggleButton.getText().toString());
        assertEquals(context.getString(R.string.video_lab_fps_settings_indicator, "30"),
                sharedTopbar.fpsToggleButton.getContentDescription().toString());
        assertTrue(binding.captureConfigurationHud.getText().toString().contains("30 fps"));
        tile(CameraQuickSettings.Field.COLOR);
        option("sdr8");
        tile(CameraQuickSettings.Field.OUTPUT);
        option("avc");
        assertFalse(PreferenceKeys.isVideoLab());
        assertFalse(PreferenceKeys.isVideoHevc());
        assertEquals(2, PreferenceKeys.getFpsMode());
        assertNormalFpsIcon(R.drawable.fps30_select_24px);
        assertEquals(View.VISIBLE, sharedBar.findViewById(R.id.fps_entry_layout).getVisibility());
        assertLegacySelection(R.id.fps_entry_layout, R.id.fps30_button, R.string.fps_30);
        verify(camera, never()).applyFpsRange();
        assertPresentationDidNotReconfigureCapture();
    }

    @Test public void failedFnFpsApplicationRestoresRealSharedPresentationAndPreferences() {
        mode(CameraMode.VIDEO);
        set(Key.KEY_VIDEO_LAB, "0");
        set(Key.KEY_VIDEO_HDR, "0");
        set(Key.KEY_FPS_PREVIEW, "1");
        bindSharedPresentation();
        Map<String, ?> before = prefs.getAll();
        doAnswer(call -> {
            owner.refreshCaptureSettings();
            assertNormalFpsIcon(R.drawable.fps60_select_24px);
            throw new IllegalStateException("synthetic application failure after presentation");
        }).when(camera).applyFpsRange();
        assertFalse(settings.select(CameraQuickSettings.Field.FPS, "3"));
        assertEquals(before, prefs.getAll());
        assertNormalFpsIcon(R.drawable.fps24_select_24px);
        assertLegacySelection(R.id.fps_entry_layout, R.id.fps24_button, R.string.fps_24);
        assertTrue(binding.captureConfigurationHud.getText().toString().contains("24 fps"));
        assertPresentationDidNotReconfigureCapture();
    }

    @Test public void failedFnLabEntryRollsBackActualBadgeAndLegacyRowAfterPartialRefresh() {
        mode(CameraMode.VIDEO);
        set(Key.KEY_VIDEO_LAB, "0");
        set(Key.KEY_VIDEO_HDR, "0");
        set(Key.KEY_FPS_PREVIEW, "1");
        set(Key.KEY_VIDEO_BITRATE, "50");
        bindSharedPresentation();
        Map<String, ?> before = prefs.getAll();
        java.util.concurrent.atomic.AtomicInteger refreshes = new java.util.concurrent.atomic.AtomicInteger();
        doAnswer(call -> {
            call.callRealMethod();
            if (refreshes.getAndIncrement() == 0) {
                assertFalse(sharedTopbar.fpsToggleButton.isEnabled());
                assertEquals(context.getString(R.string.video_lab_fps_badge, "24"),
                        sharedTopbar.fpsToggleButton.getText().toString());
                assertEquals(View.GONE, sharedBar.findViewById(R.id.fps_entry_layout).getVisibility());
                throw new IllegalStateException("synthetic failure after Lab presentation");
            }
            return null;
        }).when(owner).refreshCaptureSettings();
        assertFalse(settings.select(CameraQuickSettings.Field.COLOR, "sdr10"));
        assertEquals(2, refreshes.get());
        assertEquals(before, prefs.getAll());
        assertNormalFpsIcon(R.drawable.fps24_select_24px);
        assertEquals(View.VISIBLE, sharedBar.findViewById(R.id.fps_entry_layout).getVisibility());
        assertLegacySelection(R.id.fps_entry_layout, R.id.fps24_button, R.string.fps_24);
        assertPresentationDidNotReconfigureCapture();
    }

    @Test public void fnOutputBracketMeteringAndEisRefreshSharedRowsWithoutModeReset() {
        mode(CameraMode.NIGHT);
        set(Key.KEY_SAVE_HEIC, "0");
        set(Key.KEY_SAVE_RAW, "0");
        set(Key.KEY_BRACKETING_MODE, "0");
        bindSharedPresentation();
        sharedBar.setChildVisibility(R.id.fps_entry_layout, View.GONE);
        sharedBar.setChildVisibility(R.id.eis_entry_layout, View.GONE);
        assertTrue(settings.select(CameraQuickSettings.Field.OUTPUT, "heic1"));
        assertLegacySelection(R.id.saveraw_entry_layout, R.id.raw_on_button, R.string.raw_plus_heic);
        assertTrue(settings.select(CameraQuickSettings.Field.OUTPUT, "jpeg0"));
        assertLegacySelection(R.id.saveraw_entry_layout, R.id.raw_off_button, R.string.jpg_only);
        assertTrue(settings.select(CameraQuickSettings.Field.BRACKET, "2"));
        assertLegacySelection(R.id.bracketing_entry_layout, R.id.bracketing_high_button, R.string.bracketing_high);
        assertTrue(settings.select(CameraQuickSettings.Field.BRACKET, "0"));
        assertLegacySelection(R.id.bracketing_entry_layout, R.id.bracketing_off_button, R.string.bracketing_off);
        assertTrue(settings.select(CameraQuickSettings.Field.METERING, "2"));
        assertLegacySelection(R.id.ae_metering_std_entry_layout, R.id.ae_metering_std_spot_button, R.string.ae_metering_spot);
        assertEquals(View.GONE, sharedBar.findViewById(R.id.fps_entry_layout).getVisibility());
        assertEquals(View.GONE, sharedBar.findViewById(R.id.eis_entry_layout).getVisibility());
        assertPresentationDidNotReconfigureCapture();
        mode(CameraMode.VIDEO);
        set(Key.KEY_VIDEO_LAB, "0");
        set(Key.KEY_EIS_PHOTO, "0");
        set(Key.KEY_VIDEO_OIS, "0");
        when(camera.hasConfirmedOpticalStabilization()).thenReturn(true);
        assertTrue(settings.select(CameraQuickSettings.Field.STABILIZATION, "1"));
        assertTrue(PreferenceKeys.isVideoOisOn());
        assertLegacySelection(R.id.eis_entry_layout, R.id.eis_on_button, R.string.eis_standard);
        doAnswer(call -> {
            owner.refreshCaptureSettings();
            throw new IllegalStateException("synthetic EIS application failure");
        }).when(camera).restartCamera();
        Map<String, ?> before = prefs.getAll();
        assertFalse(settings.select(CameraQuickSettings.Field.STABILIZATION, "0"));
        assertEquals(before, prefs.getAll());
        assertLegacySelection(R.id.eis_entry_layout, R.id.eis_on_button, R.string.eis_standard);
        verify(camera, times(2)).restartCamera();
        verify(owner, never()).initModeState(any());
    }

    @Test public void actualTwoRowPhotoTilesDispatchFocusAreaFormatAndResolution() {
        binding.captureQuickControls.show();
        assertEquals(9, ((LinearLayout) binding.captureQuickControls.getChildAt(2)).getChildCount());
        assertEquals(8, ((LinearLayout) binding.captureQuickControls.getChildAt(3)).getChildCount());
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

    @Test public void measuredFullHeightOverridesOnlyTheAdvertisedFramePeriod() {
        verifiedRear4k();
        PreferenceKeys.setCameraID("2");
        set(Key.KEY_VIDEO_LAB, "1");
        set(Key.KEY_VIDEO_LAB_COLOR,"sdr10");
        set(Key.KEY_VIDEO_LAB_FPS,"60");
        set(Key.KEY_VIDEO_BITRATE,"200");
        StreamConfigurationMap map = CaptureController.mCameraCharacteristics.get(
                CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        Size full = new Size(4080,3064);
        when(map.getOutputSizes(MediaRecorder.class)).thenReturn(new Size[]{full,new Size(3840,2160)});
        when(map.getOutputMinFrameDuration(MediaRecorder.class,full)).thenReturn(33333333L);
        assertTrue(settings.select(CameraQuickSettings.Field.ASPECT,"full"));
        assertEquals("4080x3064", PreferenceKeys.getVideoResolution());
        assertEquals("60", PreferenceKeys.getVideoLabFps());
        assertEquals("sdr10",PreferenceKeys.getVideoLabColor());
        assertTrue(settings.select(CameraQuickSettings.Field.ASPECT,"wide"));
        assertEquals("3840x2160",PreferenceKeys.getVideoResolution());
        assertEquals(200,PreferenceKeys.getVideoBitrateMbps());
        assertEquals("60",PreferenceKeys.getVideoLabFps());
    }

    @Test public void aspectRoundTripRestoresWideRateAndSizeThroughFullHeight() {
        normalEightK();
        set(Key.KEY_FPS_PREVIEW, "3");
        when(camera.getVideoModeCameraId()).thenReturn("2");
        StreamConfigurationMap map = CaptureController.mCameraCharacteristics.get(
                CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
        Size full = new Size(4080, 3064);
        when(map.getOutputSizes(MediaRecorder.class)).thenReturn(new Size[]{full, new Size(3840,2160)});
        when(map.getOutputMinFrameDuration(MediaRecorder.class, full)).thenReturn(33333333L);
        assertTrue(settings.select(CameraQuickSettings.Field.ASPECT, "full"));
        assertEquals("4080x3064", PreferenceKeys.getVideoResolution());
        assertEquals("60", PreferenceKeys.isVideoLab() ? PreferenceKeys.getVideoLabFps()
                : Integer.toString(VideoModeSupport.fpsForMode(PreferenceKeys.getFpsMode())));
        assertTrue(settings.select(CameraQuickSettings.Field.ASPECT, "wide"));
        assertEquals("7680x4320", PreferenceKeys.getVideoResolution());
        assertEquals(3, PreferenceKeys.getFpsMode());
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
        assertTrue(binding.captureQuickControls.findViewWithTag("2").isEnabled());
        assertTrue(binding.captureQuickControls.findViewWithTag("4").isEnabled());
        option("2");
        assertEquals(2, PreferenceKeys.getFpsMode());
        verify(camera).applyFpsRange();
        verify(camera, never()).VideoStart();
    }

    @Test public void photoAspectSelectionUsesRestartWithoutRewritingOtherSettings() {
        set(Key.KEY_WIDE169, "0");
        Map<String, ?> before = new java.util.HashMap<>(prefs.getAll());
        binding.captureQuickControls.show();
        tile(CameraQuickSettings.Field.RESOLUTION);
        option("native@16:9");
        assertTrue(PreferenceKeys.isAspect169On());
        assertEquals("native@16:9", PreferenceKeys.getPhotoResolution());
        assertTrue(cache.aspect169);
        verify(camera).beginPreviewModeChange();
        verify(camera).restartCamera();
        Map<String, ?> after = new java.util.HashMap<>(prefs.getAll());
        before.remove(Key.KEY_WIDE169.mValue);
        after.remove(Key.KEY_WIDE169.mValue);
        before.remove(Key.KEY_PHOTO_RESOLUTION.mValue);
        after.remove(Key.KEY_PHOTO_RESOLUTION.mValue);
        assertEquals(before, after);
        verify(camera, never()).VideoStart();
        verify(camera, never()).callUnlimitedStart();
    }

    @Test public void actualNormalEightKFnAutoCorrectsWrongCodecHdrSessionAndOutOfRangeBitrate() {
        normalEightK();
        set(Key.KEY_VIDEO_APV, "0");
        set(Key.KEY_VIDEO_HEVC, "1");
        set(Key.KEY_FPS_PREVIEW, "2");
        for (String[] c : new String[][]{{"29", "30"}, {"201", "200"}, {"50", "50"}}) {
            set(Key.KEY_VIDEO_BITRATE, c[0]);
            set(Key.KEY_FPS_PREVIEW, "2");
            assertTrue(settings.select(CameraQuickSettings.Field.FPS, "3"));
            assertEquals(c[1], prefs.getString(Key.KEY_VIDEO_BITRATE.mValue, null));
        }
        set(Key.KEY_VIDEO_HEVC, "0");
        set(Key.KEY_FPS_PREVIEW, "2");
        assertTrue(settings.select(CameraQuickSettings.Field.FPS, "3"));
        assertEquals("1", prefs.getString(Key.KEY_VIDEO_HEVC.mValue, null));
        set(Key.KEY_VIDEO_SDR_SESSION_TYPE, "1");
        set(Key.KEY_FPS_PREVIEW, "2");
        assertTrue(settings.select(CameraQuickSettings.Field.FPS, "3"));
        assertEquals("0", prefs.getString(Key.KEY_VIDEO_SDR_SESSION_TYPE.mValue, null));
        // HDR moves to the exact recorder instead of being dropped.
        set(Key.KEY_VIDEO_HDR, "1");
        set(Key.KEY_FPS_PREVIEW, "2");
        assertTrue(settings.select(CameraQuickSettings.Field.FPS, "3"));
        assertEquals("0", prefs.getString(Key.KEY_VIDEO_HDR.mValue, null));
        assertTrue(PreferenceKeys.isVideoLab());
        assertTrue(com.particlesdevs.photoncamera.processing.encoder.VideoRules.hdr(PreferenceKeys.getVideoLabColor()));
        verify(camera, never()).VideoStart();
        verify(camera, never()).callUnlimitedStart();
    }

    @Test public void eightKApvKeepsApvAtSixtyWithoutAsking() {
        normalEightK();
        set(Key.KEY_VIDEO_APV, "1");
        set(Key.KEY_FPS_PREVIEW, "2");
        java.util.List<String> asked = new java.util.ArrayList<>();
        ConflictConfirm.setHandler((m, l, y) -> asked.add(m));
        try {
            settings.select(CameraQuickSettings.Field.FPS, "3");
        } finally {
            ConflictConfirm.setHandler(null);
        }
        assertEquals(0, asked.size());
        assertEquals("3", prefs.getString(Key.KEY_FPS_PREVIEW.mValue, null));
        assertEquals("1", prefs.getString(Key.KEY_VIDEO_APV.mValue, null));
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
        assertArrayEquals(new CharSequence[]{
                        context.getString(R.string.mode_rawvideo),
                        context.getString(R.string.mode_photo),
                        context.getString(R.string.mode_video),
                        context.getString(R.string.saved_mode_more)},
                picker.getValues());
        Map<String, Object> migrated = new HashMap<>(before);
        migrated.put(Key.KEY_QUICK_MODES.mValue,
                "v3:built-in:rawvideo,built-in:photo,built-in:video");
        assertEquals(migrated, prefs.getAll());
        owner.selectQuickMode(0);
        assertEquals(1, PreferenceKeys.getCameraModeOrdinal());
        owner.selectQuickMode(1);
        assertEquals(3, PreferenceKeys.getCameraModeOrdinal());
        owner.selectQuickMode(0);
        assertEquals(1, PreferenceKeys.getCameraModeOrdinal());
        binding.captureQuickControls.show();
        tile(CameraQuickSettings.Field.PIPELINE);
        assertTrue(binding.captureQuickControls.findViewById(R.id.quick_capture_encoded_video).performClick());
        assertEquals(5, PreferenceKeys.getCameraModeOrdinal());
        owner.selectQuickMode(0);
        assertEquals(1, PreferenceKeys.getCameraModeOrdinal());
        owner.selectQuickMode(2);
        assertEquals(CameraMode.VIDEO.ordinal(), PreferenceKeys.getCameraModeOrdinal());
        assertTrue(binding.captureQuickControls.findViewById(R.id.quick_pipeline_entry).performClick());
        assertTrue(binding.captureQuickControls.findViewById(R.id.quick_capture_raw_video).performClick());
        assertEquals(1, PreferenceKeys.getCameraModeOrdinal());
        assertEquals("v3:built-in:rawvideo,built-in:photo,built-in:video",
                PreferenceKeys.getQuickModes());
        tile(CameraQuickSettings.Field.OUTPUT);
        option("zip");
        assertEquals("zip", PreferenceKeys.getRawVideoContainer());
        verify(camera, never()).VideoStart();
        verify(camera, never()).callUnlimitedStart();
    }

    @Test public void nightIsReachableInMainFnAfterPermanentPhotoSelectionWithoutChangingOtherSettings() {
        set(Key.KEY_NIGHT_RETAINED_AREA, "83");
        ReflectionHelpers.callInstanceMethod(owner, "initModeSwitcher");
        HorizontalPicker picker = ReflectionHelpers.getField(owner, "mModePicker");
        Map<String, ?> before = new java.util.HashMap<>(prefs.getAll());
        assertArrayEquals(new CharSequence[]{
                        context.getString(R.string.mode_rawvideo),
                        context.getString(R.string.mode_photo),
                        context.getString(R.string.mode_video),
                        context.getString(R.string.saved_mode_more)},
                picker.getValues());
        binding.captureQuickControls.show();
        tile(CameraQuickSettings.Field.PIPELINE);
        option("NIGHT");
        assertEquals(CameraMode.NIGHT.ordinal(), PreferenceKeys.getCameraModeOrdinal());
        assertEquals(CameraMode.NIGHT, cache.selectedMode);
        assertEquals(context.getString(R.string.mode_night),
                ((android.widget.TextView) binding.captureQuickControls.findViewWithTag("NIGHT")).getText());
        owner.selectQuickMode(2);
        assertEquals(CameraMode.VIDEO.ordinal(), PreferenceKeys.getCameraModeOrdinal());
        owner.selectQuickMode(1);
        assertEquals(CameraMode.PHOTO.ordinal(), PreferenceKeys.getCameraModeOrdinal());
        binding.captureQuickControls.show();
        tile(CameraQuickSettings.Field.PIPELINE);
        option("NIGHT");
        assertEquals(CameraMode.NIGHT.ordinal(), PreferenceKeys.getCameraModeOrdinal());
        assertEquals(CameraMode.NIGHT, cache.selectedMode);
        Map<String, ?> after = new java.util.HashMap<>(prefs.getAll());
        // On first recall Night materializes the per-mode resolution and aspect defaults.
        assertEquals("native", after.remove(Key.KEY_PHOTO_RESOLUTION.mValue));
        assertEquals("0", after.remove(Key.KEY_WIDE169.mValue));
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

    @Test public void passiveContinuousFocusIsNotReportedAsALockedLens() {
        CaptureResult result = mock(CaptureResult.class);
        when(result.get(CaptureResult.CONTROL_AF_MODE))
                .thenReturn(CaptureResult.CONTROL_AF_MODE_CONTINUOUS_VIDEO);
        when(result.get(CaptureResult.CONTROL_AF_STATE))
                .thenReturn(CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED);
        assertTrue(settings.configurationLabel(result).contains("AF-C video FOCUS"));
        assertFalse(settings.configurationLabel(result).contains("LOCK"));
        when(result.get(CaptureResult.CONTROL_AF_STATE))
                .thenReturn(CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED);
        assertTrue(settings.configurationLabel(result).contains("AF-C video LOCK"));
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
