package com.particlesdevs.photoncamera.settings;

import android.app.Application;
import android.content.Context;
import android.hardware.camera2.params.ColorSpaceTransform;
import android.hardware.camera2.params.RggbChannelVector;
import android.util.Rational;
import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.capture.CaptureController;
import com.particlesdevs.photoncamera.circularbarlib.api.ManualModeConsole;
import com.particlesdevs.photoncamera.circularbarlib.control.ManualParamModel;
import com.particlesdevs.photoncamera.manual.ParamController;
import java.util.Map;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static com.particlesdevs.photoncamera.settings.SavedCameraMode.Setting;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class SavedCameraModeCaptureTest {
    private MockedStatic<PreferenceKeys> preferences;
    private MockedStatic<PhotonCamera> application;
    private CaptureController camera;
    private ManualParamModel manual;
    private ParamController parameters;

    @Before public void setup() {
        application = mockStatic(PhotonCamera.class);
        application.when(() -> PhotonCamera.getStringStatic(anyInt())).thenAnswer(call ->
                RuntimeEnvironment.getApplication().getString(call.getArgument(0)));
        preferences = mockStatic(PreferenceKeys.class);
        preferences.when(PreferenceKeys::getCameraModeOrdinal).thenReturn(CameraMode.NIGHT.ordinal());
        preferences.when(PreferenceKeys::getCameraID).thenReturn("3");
        preferences.when(PreferenceKeys::getPhotoResolution).thenReturn("native");
        preferences.when(PreferenceKeys::getVideoResolution).thenReturn("1920x1080");
        preferences.when(PreferenceKeys::isVideoHevc).thenReturn(true);
        preferences.when(PreferenceKeys::getVideoColorRange).thenReturn("limited");
        preferences.when(PreferenceKeys::getVideoBitrateMbps).thenReturn(30);
        preferences.when(PreferenceKeys::getVideoHdrTransfer).thenReturn("hlg");
        preferences.when(PreferenceKeys::getAfRegionPolicy).thenReturn("auto");
        preferences.when(PreferenceKeys::getIntervalCaptureCount).thenReturn(8);
        preferences.when(PreferenceKeys::getIntervalCapturePeriodMillis).thenReturn(15_000L);
        preferences.when(PreferenceKeys::getRawVideoContainer).thenReturn("mcraw");
        preferences.when(PreferenceKeys::getHyperlapseSpeed).thenReturn(8);
        preferences.when(PreferenceKeys::getSuperSteadyPreset).thenReturn(
                com.particlesdevs.photoncamera.capture.SuperSteadyCaptureSpec.HIKE_RUN_PRESET);
        preferences.when(PreferenceKeys::isVideoLab).thenReturn(true);
        preferences.when(PreferenceKeys::getVideoLabFps).thenReturn("50");
        preferences.when(PreferenceKeys::getVideoLabBitrate).thenReturn("98");
        preferences.when(PreferenceKeys::getVideoLabColor).thenReturn("hlg10");
        preferences.when(PreferenceKeys::getVideoHdrSessionType).thenReturn("");
        preferences.when(PreferenceKeys::getVideoSdrSessionType).thenReturn("0");
        preferences.when(PreferenceKeys::getVideoLogicalId).thenReturn("0");
        preferences.when(PreferenceKeys::getVideoLogicalLenses).thenReturn("2,3");
        camera = mock(CaptureController.class);
        when(camera.getPreviewRequestLock()).thenReturn(new Object());
        when(camera.canEditCaptureConfiguration()).thenReturn(true);
        when(camera.getZoomRatio()).thenReturn(0.593f);
        manual = new ManualParamModel();
        manual.reset();
        ManualModeConsole console = mock(ManualModeConsole.class);
        when(console.getManualParamModel()).thenReturn(manual);
        when(camera.getManualModeConsole()).thenReturn(console);
        parameters = mock(ParamController.class);
        when(camera.getParamController()).thenReturn(parameters);
    }

    @After public void teardown() {
        if (preferences != null) preferences.close();
        if (application != null) application.close();
    }

    @Test public void currentSnapshotPreservesFullLabAndSpotWbDataThroughTheRealStore() {
        manual.setCurrentISOValue(400);
        manual.setCurrentExposureValue(4_000_000_000L);
        manual.setCurrentFocusValue(0);
        manual.setCurrentWbValue(6400);
        parameters.isSpotWb = true;
        parameters.spotTintStr = "G+1.2";
        parameters.spotGains = new RggbChannelVector(2.23f, 1.01f, 1.07f, 1.83f);
        Rational[] matrix = new Rational[]{new Rational(1337, 1000), new Rational(-17, 23),
                Rational.ZERO, Rational.ZERO, new Rational(1, 1), Rational.ZERO,
                Rational.ZERO, new Rational(3, 7), new Rational(1, 1)};
        parameters.spotTransform = new ColorSpaceTransform(matrix);
        SavedCameraMode captured = SavedCameraModeCapture.capture("Tripod", CameraMode.NIGHT,
                camera, manual);
        SavedCameraModeStore store = new SavedCameraModeStore(RuntimeEnvironment.getApplication()
                .getSharedPreferences("saved-snapshot-test", Context.MODE_PRIVATE));
        store.save(captured);
        manual.reset();
        parameters.spotGains = null;
        parameters.spotTransform = null;
        assertEquals(captured, store.find(captured.id()));
        assertEquals("3", captured.cameraId());
        assertEquals(0.593f, captured.zoom(), 0);
        assertEquals(4_000_000_000L, captured.manual().exposureNs(), 0);
        assertEquals(0, captured.manual().focusDiopters(), 0);
        assertEquals("hevc", captured.settings().get(Setting.VIDEO_CODEC));
        assertEquals("50", captured.settings().get(Setting.VIDEO_LAB_FPS));
        assertEquals("98", captured.settings().get(Setting.VIDEO_LAB_BITRATE));
        assertEquals("hlg10", captured.settings().get(Setting.VIDEO_LAB_COLOR));
        assertEquals("15", captured.settings().get(Setting.INTERVAL_SECONDS));
        assertEquals("0", captured.settings().get(Setting.TIMELAPSE_MOVIE));
        assertEquals("0", captured.settings().get(Setting.ASTRO));
        assertEquals("0", captured.settings().get(Setting.HYPERLAPSE));
        assertEquals("8", captured.settings().get(Setting.HYPERLAPSE_SPEED));
        assertEquals("0", captured.settings().get(Setting.SUPER_STEADY));
        assertEquals(
                com.particlesdevs.photoncamera.capture.SuperSteadyCaptureSpec.HIKE_RUN_PRESET,
                captured.settings().get(Setting.SUPER_STEADY_PRESET));
        java.util.EnumMap<Setting, String> hyperlapse =
                new java.util.EnumMap<>(captured.settings());
        hyperlapse.put(Setting.HYPERLAPSE, "1");
        hyperlapse.put(Setting.HYPERLAPSE_SPEED, "16");
        SavedCameraMode savedHyperlapse = new SavedCameraMode(
                captured.id(), "Hyperlapse", captured.baseMode(), captured.cameraId(),
                captured.zoom(), captured.manual(), hyperlapse, false);
        Map<String, String> prepared = SavedCameraModePreferences.prepare(savedHyperlapse);
        assertEquals("1", prepared.get(PreferenceKeys.Key.KEY_HYPERLAPSE.mValue));
        assertEquals("16", prepared.get(PreferenceKeys.Key.KEY_HYPERLAPSE_SPEED.mValue));
        java.util.EnumMap<Setting, String> legacy =
                new java.util.EnumMap<>(captured.settings());
        legacy.remove(Setting.TIMELAPSE_MOVIE);
        legacy.remove(Setting.ASTRO);
        legacy.remove(Setting.HYPERLAPSE);
        legacy.remove(Setting.HYPERLAPSE_SPEED);
        legacy.remove(Setting.VIDEO_APV);
        for (String flag : new String[]{"0", "1"}) {
            if (flag.equals("1")) legacy.put(Setting.VIDEO_APV, flag);
            SavedCameraMode video = new SavedCameraMode(captured.id(), "Video", CameraMode.VIDEO,
                    captured.cameraId(), captured.zoom(), captured.manual(), legacy, false);
            assertEquals(flag, SavedCameraModePreferences.prepare(video).get(PreferenceKeys.Key.KEY_VIDEO_APV.mValue));
        }
        SavedCameraMode older = new SavedCameraMode(captured.id(), captured.name(),
                captured.baseMode(), captured.cameraId(), captured.zoom(),
                captured.manual(), legacy, captured.pinned());
        assertEquals("0", SavedCameraModePreferences.prepare(older).get(
                PreferenceKeys.Key.KEY_TIMELAPSE_MOVIE.mValue));
        assertEquals("0", SavedCameraModePreferences.prepare(older).get(
                PreferenceKeys.Key.KEY_ASTROPHOTOGRAPHY.mValue));
        assertEquals("0", SavedCameraModePreferences.prepare(older).get(
                PreferenceKeys.Key.KEY_HYPERLAPSE.mValue));
        assertEquals("8", SavedCameraModePreferences.prepare(older).get(
                PreferenceKeys.Key.KEY_HYPERLAPSE_SPEED.mValue));
        JsonArray gains = JsonParser.parseString(captured.settings().get(Setting.SPOT_WB_GAINS))
                .getAsJsonArray();
        assertArrayEquals(new float[]{2.23f, 1.01f, 1.07f, 1.83f},
                new float[]{gains.get(0).getAsFloat(), gains.get(1).getAsFloat(),
                        gains.get(2).getAsFloat(), gains.get(3).getAsFloat()}, 0);
        JsonArray savedMatrix = JsonParser.parseString(
                captured.settings().get(Setting.SPOT_WB_TRANSFORM)).getAsJsonArray();
        for (int index = 0; index < matrix.length; index++)
            assertEquals(matrix[index].toString(), savedMatrix.get(index).getAsString());
        verify(camera, never()).restartCamera();
        verify(camera, never()).setZoom(anyFloat(), anyFloat(), anyFloat());
    }

    @Test public void busyOrDisplacedManualConsoleCannotProduceASnapshot() {
        when(camera.canEditCaptureConfiguration()).thenReturn(false);
        assertThrows(IllegalStateException.class, () ->
                SavedCameraModeCapture.capture("Busy", CameraMode.NIGHT, camera, manual));
        preferences.verify(PreferenceKeys::getCameraID, never());
        when(camera.canEditCaptureConfiguration()).thenReturn(true);
        assertThrows(IllegalStateException.class, () ->
                SavedCameraModeCapture.capture("Stale", CameraMode.NIGHT, camera, new ManualParamModel()));
        verify(camera, never()).getParamController();
        verify(camera, never()).restartCamera();
    }
}
