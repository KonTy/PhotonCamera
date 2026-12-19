package com.particlesdevs.photoncamera.api;

import android.app.Application;
import android.content.Context;
import android.graphics.SurfaceTexture;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.util.Size;
import android.util.SizeF;

import com.google.gson.Gson;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.pro.Specific;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.settings.SettingsManager;
import com.particlesdevs.photoncamera.ui.camera.data.CameraLensData;
import com.particlesdevs.photoncamera.ui.camera.viewmodel.AuxButtonsViewModel;
import com.particlesdevs.photoncamera.util.Log;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static com.particlesdevs.photoncamera.settings.PreferenceKeys.Key.*;
import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class CameraImagingEligibilityTest {
    private static final int DEPTH = CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_DEPTH_OUTPUT;
    private static final int IMAGING = CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE;
    private MockedStatic<PhotonCamera> app;
    private MockedStatic<Log> logging;
    private CameraManager cameras;
    private SettingsManager settings;
    private Specific specific;
    private String scope;

    @Before public void setup() throws Exception {
        app = mockStatic(PhotonCamera.class);
        app.when(() -> PhotonCamera.getStringStatic(anyInt())).thenAnswer(
                call -> RuntimeEnvironment.getApplication().getString(call.getArgument(0)));
        logging = mockStatic(Log.class);
        cameras = mock(CameraManager.class);
        settings = mock(SettingsManager.class);
        specific = new Specific(settings);
        specific.isLoaded = true;
        app.when(PhotonCamera::getSpecific).thenReturn(specific);
        scope = CAMERAS_PREFERENCE_FILE_NAME.mValue;
        LogicalCameraResolver.clearCache();
        when(cameras.getCameraCharacteristics(anyString()))
                .thenThrow(new IllegalArgumentException("synthetic unavailable camera"));
    }

    @After public void close() {
        LogicalCameraResolver.clearCache();
        logging.close();
        app.close();
    }

    @Test public void privatePreviewAdvertisementDoesNotMakeDepthOnlyAnImagingCamera() {
        CameraCharacteristics depth = characteristics(1f, DEPTH);
        StreamConfigurationMap streams = mock(StreamConfigurationMap.class);
        when(streams.getOutputSizes(SurfaceTexture.class))
                .thenReturn(new Size[]{new Size(1024, 768)});
        when(depth.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)).thenReturn(streams);

        assertTrue(CameraManager2.isDepthOnly(depth));
        verify(depth, never()).get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
    }

    @Test public void rgbDepthAuxiliaryAndUnknownCapabilitiesAreNotReclassified() {
        assertFalse(CameraManager2.isDepthOnly(characteristics(4f, DEPTH, IMAGING)));
        assertFalse(CameraManager2.isDepthOnly(characteristics(8f, IMAGING)));
        assertFalse(CameraManager2.isDepthOnly(characteristics(8f,
                CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW)));
        CameraCharacteristics unknown = mock(CameraCharacteristics.class);
        assertFalse(CameraManager2.isDepthOnly(unknown));
        assertFalse(CameraManager2.isDepthOnly(characteristics(8f)));
        assertFalse(CameraManager2.isDepthOnly(null));
    }

    @Test public void freshConfiguredRosterExcludesOnlyPositiveDepthOnlyEntries() throws Exception {
        specific.specificSetting.cameraIDS = new String[]{"0", "2", "6", "7"};
        doReturn(characteristics(4f, IMAGING, DEPTH)).when(cameras).getCameraCharacteristics("0");
        doReturn(characteristics(8f, IMAGING)).when(cameras).getCameraCharacteristics("2");
        doReturn(characteristics(1f, DEPTH)).when(cameras).getCameraCharacteristics("6");
        doReturn(characteristics(12f)).when(cameras).getCameraCharacteristics("7");

        CameraManager2 roster = new CameraManager2(cameras, settings);

        assertArrayEquals(new String[]{"0", "2", "7"}, roster.getCameraIdList());
        assertEquals(Set.of("0", "2", "7"), roster.getCameraLensDataMap().keySet());
    }

    @Test public void automaticScanCannotOfferDepthOnlyAsOrdinaryAuxiliary() throws Exception {
        doReturn(characteristics(4f, IMAGING)).when(cameras).getCameraCharacteristics("0");
        doReturn(characteristics(8f, IMAGING)).when(cameras).getCameraCharacteristics("2");
        doReturn(characteristics(1f, DEPTH)).when(cameras).getCameraCharacteristics("6");

        CameraManager2 roster = new CameraManager2(cameras, settings);

        assertEquals(List.of(0, 2), Arrays.stream(roster.getCameraIdList())
                .map(CameraManager2::physicalIdFrom).toList());
    }

    @Test public void staleSavedRosterIsFilteredWithoutMutatingOrRewritingEitherCache() throws Exception {
        Set<String> ids = ids("0", "2", "6");
        Set<String> json = savedLenses("0", "2", "6");
        Set<String> originalIds = new LinkedHashSet<>(ids);
        Set<String> originalJson = new LinkedHashSet<>(json);
        cached(ids, json);
        doReturn(characteristics(4f, IMAGING, DEPTH)).when(cameras).getCameraCharacteristics("0");
        doReturn(characteristics(8f, IMAGING)).when(cameras).getCameraCharacteristics("2");
        doReturn(characteristics(1f, DEPTH)).when(cameras).getCameraCharacteristics("6");

        CameraManager2 roster = new CameraManager2(cameras, settings);

        assertArrayEquals(new String[]{"0", "2"}, roster.getCameraIdList());
        assertEquals(Set.of("0", "2"), roster.getCameraLensDataMap().keySet());
        assertEquals(originalIds, ids);
        assertEquals(originalJson, json);
        AuxButtonsViewModel lenses = new AuxButtonsViewModel();
        lenses.rebuildCameraLists(roster.getCameraLensDataMap());
        lenses.setActiveId("6");
        assertEquals(List.of("0", "2"), lenses.getAuxButtonsModel().getBackCameras()
                .stream().map(CameraLensData::getCameraId).toList());
        assertEquals("6", lenses.getAuxButtonsModel().getCurrentCameraId());
        verify(settings).isSet(scope, ALL_CAMERA_IDS_KEY);
        verify(settings).getStringSet(scope, ALL_CAMERA_IDS_KEY, null);
        verify(settings).getStringSet(scope, ALL_CAMERA_LENS_KEY, null);
        verifyNoMoreInteractions(settings);
    }

    @Test public void cachedAndExplicitCompositeRoutesCheckBothEndsWithoutLosingImagingIsz() throws Exception {
        cached(ids("0-2", "0-6", "6-2", "0-2-v"), savedLenses("0-2", "0-6", "6-2", "0-2-v"));
        doReturn(characteristics(4f, IMAGING)).when(cameras).getCameraCharacteristics("0");
        doReturn(characteristics(8f, IMAGING, DEPTH)).when(cameras).getCameraCharacteristics("2");
        doReturn(characteristics(1f, DEPTH)).when(cameras).getCameraCharacteristics("6");

        CameraManager2 roster = new CameraManager2(cameras, settings);

        assertArrayEquals(new String[]{"0-2", "0-2-v"}, roster.getCameraIdList());
        assertTrue(roster.isDepthOnlyCamera("0-6"));
        assertTrue(roster.isDepthOnlyCamera("6-2"));
        assertFalse(roster.isDepthOnlyCamera("0-2-v"));
    }

    @Test public void unknownOrTemporarilyUnreachableCachedCameraIsNotSilentlyDropped() {
        cached(ids("9"), savedLenses("9"));

        CameraManager2 roster = new CameraManager2(cameras, settings);

        assertArrayEquals(new String[]{"9"}, roster.getCameraIdList());
        logging.verify(() -> Log.w(eq("CameraManager2"),
                contains("depth-only status unknown"), any(IllegalArgumentException.class)));
    }

    @Test public void positiveDepthClassificationSurvivesATemporarilyUnavailableProvider() throws Exception {
        cached(ids("6"), savedLenses("6"));
        doReturn(characteristics(1f, DEPTH)).when(cameras).getCameraCharacteristics("6");
        CameraManager2 roster = new CameraManager2(cameras, settings);
        doThrow(new IllegalArgumentException("synthetic provider unavailable"))
                .when(cameras).getCameraCharacteristics("6");

        assertTrue(roster.isDepthOnlyCamera("6"));
        assertEquals(0, roster.getCameraIdList().length);
        assertTrue(roster.getCameraLensDataMap().isEmpty());
    }

    @Test public void logicalMembersExcludeDepthOnlyButRetainRgbDepthAndOrdinaryAux() throws Exception {
        CameraCharacteristics logical = characteristics(4f, IMAGING);
        when(logical.getPhysicalCameraIds()).thenReturn(ids("2", "4", "6"));
        doReturn(logical).when(cameras).getCameraCharacteristics("0");
        doReturn(characteristics(4f, IMAGING, DEPTH)).when(cameras).getCameraCharacteristics("2");
        doReturn(characteristics(8f, IMAGING)).when(cameras).getCameraCharacteristics("4");
        doReturn(characteristics(1f, DEPTH)).when(cameras).getCameraCharacteristics("6");

        List<LogicalCameraResolver.Member> members = LogicalCameraResolver.resolveMembers(context(), "0");

        assertEquals(List.of("2", "4"),
                members.stream().map(member -> member.physicalId).toList());
    }

    @Test public void manualLogicalZoomEntriesCannotPromoteADepthOnlyDevice() throws Exception {
        doReturn(characteristics(1f, DEPTH)).when(cameras).getCameraCharacteristics("6");
        try (MockedStatic<PreferenceKeys> preferences = mockStatic(PreferenceKeys.class)) {
            preferences.when(PreferenceKeys::getVideoLogicalLenses).thenReturn("0.6,1,3");
            assertTrue(LogicalCameraResolver.resolveEffectiveMembers(context(), "6").isEmpty());
            preferences.verify(PreferenceKeys::getVideoLogicalLenses);
            preferences.verifyNoMoreInteractions();
        }
    }

    @Test public void depthOnlyLogicalDeviceCannotPromoteAdvertisedPhysicalMembers() throws Exception {
        CameraCharacteristics depth = characteristics(1f, DEPTH);
        when(depth.getPhysicalCameraIds()).thenReturn(ids("2"));
        doReturn(depth).when(cameras).getCameraCharacteristics("6");
        doReturn(characteristics(4f, IMAGING)).when(cameras).getCameraCharacteristics("2");

        assertFalse(LogicalCameraResolver.isLogicalCamera(context(), "6"));
        assertTrue(LogicalCameraResolver.resolveMembers(context(), "6").isEmpty());
    }

    private Context context() {
        Context context = mock(Context.class);
        when(context.getSystemService(Context.CAMERA_SERVICE)).thenReturn(cameras);
        return context;
    }

    private void cached(Set<String> ids, Set<String> json) {
        when(settings.isSet(scope, ALL_CAMERA_IDS_KEY)).thenReturn(true);
        when(settings.getStringSet(scope, ALL_CAMERA_IDS_KEY, null)).thenReturn(ids);
        when(settings.getStringSet(scope, ALL_CAMERA_LENS_KEY, null)).thenReturn(json);
    }

    private static CameraCharacteristics characteristics(float focal, int... capabilities) {
        CameraCharacteristics chars = mock(CameraCharacteristics.class);
        when(chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)).thenReturn(capabilities);
        when(chars.get(CameraCharacteristics.LENS_FACING)).thenReturn(CameraCharacteristics.LENS_FACING_BACK);
        when(chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)).thenReturn(new float[]{focal});
        when(chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)).thenReturn(new float[]{2f});
        when(chars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)).thenReturn(new SizeF(8f, 6f));
        when(chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE)).thenReturn(false);
        when(chars.getPhysicalCameraIds()).thenReturn(Set.of());
        return chars;
    }

    private static Set<String> ids(String... values) {
        return new LinkedHashSet<>(Arrays.asList(values));
    }

    private static Set<String> savedLenses(String... ids) {
        Set<String> json = new LinkedHashSet<>();
        Gson gson = new Gson();
        for (String id : ids) {
            CameraLensData lens = new CameraLensData(id);
            lens.setFacing(CameraCharacteristics.LENS_FACING_BACK);
            lens.setCamera35mmFocalLength(24f);
            json.add(gson.toJson(lens));
        }
        return json;
    }
}
