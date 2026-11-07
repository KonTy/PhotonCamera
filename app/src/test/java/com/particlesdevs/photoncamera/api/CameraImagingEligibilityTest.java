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
import com.particlesdevs.photoncamera.capture.ZoomController;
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
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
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

    @Test public void everyCachedSetPermutationUsesLogicalMainWithoutChangingRoutesOrCache() throws Exception {
        configureRearMetadata(6f);
        List<List<String>> orders = new ArrayList<>();
        permutations(new ArrayList<>(List.of("2", "3", "4", "5")), 0, orders);
        assertEquals(24, orders.size());
        for (List<String> order : orders) {
            Set<String> ids = new LinkedHashSet<>(order);
            Set<String> json = rearSavedLenses(order);
            Set<String> originalJson = new LinkedHashSet<>(json);
            cached(ids, json);

            CameraManager2 roster = new CameraManager2(cameras, settings);

            assertRearZooms(roster);
            assertArrayEquals(order.toArray(new String[0]), roster.getCameraIdList());
            assertEquals(originalJson, json);
            assertEquals(order, new ArrayList<>(ids));
            AuxButtonsViewModel buttons = new AuxButtonsViewModel();
            buttons.rebuildCameraLists(roster.getCameraLensDataMap());
            buttons.setActiveId("4");
            assertEquals("4", buttons.getAuxButtonsModel().getCurrentCameraId());
            assertEquals(List.of("3", "2", "4", "5"), buttons.getAuxButtonsModel()
                    .getBackCameras().stream().map(CameraLensData::getCameraId).toList());
        }
        verify(settings, never()).set(eq(scope), eq(ALL_CAMERA_IDS_KEY), any(Set.class));
        verify(settings, never()).set(eq(scope), eq(ALL_CAMERA_LENS_KEY), any(Set.class));
    }

    @Test public void depthRemovalCannotRebaseCachedTeleFirstRoster() throws Exception {
        configureRearMetadata(6f);
        List<String> order = List.of("6", "5", "4", "2", "3");
        Set<String> ids = new LinkedHashSet<>(order);
        Set<String> json = rearSavedLenses(order);
        Set<String> originalJson = new LinkedHashSet<>(json);
        cached(ids, json);

        CameraManager2 roster = new CameraManager2(cameras, settings);

        assertRearZooms(roster);
        assertFalse(roster.getCameraLensDataMap().containsKey("6"));
        assertEquals(order, new ArrayList<>(ids));
        assertEquals(originalJson, json);
        assertArrayEquals(new String[]{"5", "4", "2", "3"}, roster.getCameraIdList());
    }

    @Test public void freshTeleFirstAndLogicalMembersShareMetadataBasedReference() throws Exception {
        configureRearMetadata(6f);
        specific.specificSetting.cameraIDS = new String[]{"5", "4", "2", "3", "6"};
        CameraManager2 roster = new CameraManager2(cameras, settings);
        assertRearZooms(roster);

        List<LogicalCameraResolver.Member> members = LogicalCameraResolver.resolveMembers(context(), "0");
        assertEquals(List.of("3", "2", "4", "5"),
                members.stream().map(member -> member.physicalId).toList());
        for (LogicalCameraResolver.Member member : members) {
            assertEquals(roster.getCameraLensDataMap().get(member.physicalId).getZoomFactor(),
                    member.zoomFactor, 0.0001f);
        }
    }

    @Test public void unknownLogicalMainUsesExplicitWidestFallbackNotCachedOrder() throws Exception {
        configureRearMetadata(0f);
        cached(ids("5", "4", "2", "3"), rearSavedLenses(List.of("5", "4", "2", "3")));
        CameraManager2 roster = new CameraManager2(cameras, settings);
        Map<String, CameraLensData> lenses = roster.getCameraLensDataMap();
        assertEquals(1f, lenses.get("3").getZoomFactor(), 0f);
        assertEquals(24f / 13.2f, lenses.get("2").getZoomFactor(), 0.0001f);
        assertEquals(252f / 13.2f, lenses.get("5").getZoomFactor(), 0.0001f);
        assertEquals(Set.of("2", "3", "4", "5"), lenses.keySet());
    }

    @Test public void unavailableAndInvalidFocalMetadataRetainsUnknownLensAndCachedValue() {
        CameraLensData unknown = lens("9", 0f, 0f);
        unknown.setZoomFactor(3.5f);
        cached(ids("9"), Set.of(new Gson().toJson(unknown)));
        CameraManager2 roster = new CameraManager2(cameras, settings);
        assertEquals(3.5f, roster.getCameraLensDataMap().get("9").getZoomFactor(), 0f);
        assertArrayEquals(new String[]{"9"}, roster.getCameraIdList());
        logging.verify(() -> Log.w(eq("CameraManager2"),
                contains("No valid focal metadata")));
    }

    @Test public void sharedReferenceRejectsInvalidEquivalentsAndBreaksFocalTiesDeterministically() {
        CameraLensData invalid = lens("bad", 6f, Float.POSITIVE_INFINITY);
        CameraLensData wide = lens("3", 2.2f, 13.2f);
        CameraLensData main = lens("2", 6f, 24f);
        CameraLensData duplicate = lens("8", 6f, 24f);
        List<CameraLensData> lenses = List.of(invalid, duplicate, wide, main);
        assertSame(main, LogicalCameraResolver.findZoomReference(lenses, 6f));
        assertSame(main, LogicalCameraResolver.findZoomReference(lenses, 6.29f));
        assertSame(wide, LogicalCameraResolver.findZoomReference(lenses, 6.4f));
        assertSame(wide, LogicalCameraResolver.findZoomReference(lenses, Float.NaN));
        assertNull(LogicalCameraResolver.findZoomReference(List.of(invalid), 6f));
    }

    @Test public void recordedTeleFirstCacheIsRecomputedWithoutRewritingItsMainRelativeValues() throws Exception {
        configureRearMetadata(7.73f);
        String[] order = {"5", "2", "4", "3", "6"};
        float[] focals = {34.8f, 7.73f, 20.1f, 2.63f, 1.934f};
        float[] equivalents = {238.95264f, 24.359245f, 72.16509f, 14.447022f, 38.852676f};
        float[] zooms = {9.8095255f, 1f, 2.962534f, 0.5930817f, 1.5949869f};
        Set<String> json = new LinkedHashSet<>();
        for (int i = 0; i < order.length; i++) {
            CameraLensData lens = lens(order[i], focals[i], equivalents[i]);
            lens.setZoomFactor(zooms[i]);
            json.add(new Gson().toJson(lens));
        }
        Set<String> originalJson = new LinkedHashSet<>(json);
        cached(ids(order), json);

        CameraManager2 roster = new CameraManager2(cameras, settings);

        assertArrayEquals(new String[]{"5", "2", "4", "3"}, roster.getCameraIdList());
        for (int i = 0; i < 4; i++) {
            assertEquals(zooms[i], roster.getCameraLensDataMap().get(order[i]).getZoomFactor(), 0.00001f);
        }
        assertEquals(originalJson, json);
        verify(settings, never()).set(eq(scope), eq(ALL_CAMERA_LENS_KEY), any(Set.class));
        ZoomController zoom = new ZoomController();
        zoom.setLenses(roster.getCameraLensDataMap().values().stream()
                .map(lens -> new ZoomController.LensEntry(lens.getCameraId(), lens.getZoomFactor(), 10f))
                .toList());
        zoom.setActiveLens("5");
        assertEquals("5", zoom.getActiveLensId());
        assertEquals(1f, zoom.getDigitalZoom(), 0f);
        zoom.resetToActiveLensNative();
        assertEquals(zooms[0], zoom.getZoomRatio(), 0.00001f);
        assertEquals("2", zoom.setTargetZoom(1f, 0.5f, 0.5f, false));
    }

    private void configureRearMetadata(float logicalFocal) throws Exception {
        when(cameras.getCameraIdList()).thenReturn(new String[]{"0", "2", "3", "4", "5", "6"});
        CameraCharacteristics logical = characteristics(logicalFocal, IMAGING);
        when(logical.getPhysicalCameraIds()).thenReturn(ids("5", "6", "4", "2", "3"));
        doReturn(logical).when(cameras).getCameraCharacteristics("0");
        float[] focals = {6f, 2.2f, 10f, 28f, 1f};
        float[] widths = {9f, 6f, 5f, 4f, 8f};
        for (int i = 0; i < focals.length; i++) {
            CameraCharacteristics chars = characteristics(focals[i], i == 4 ? DEPTH : IMAGING);
            when(chars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE))
                    .thenReturn(new SizeF(widths[i], widths[i] * 0.75f));
            doReturn(chars).when(cameras).getCameraCharacteristics(Integer.toString(i + 2));
        }
    }

    private static Set<String> rearSavedLenses(List<String> order) {
        float[] focals = {6f, 2.2f, 10f, 28f, 1f};
        float[] equivalents = {24f, 13.2f, 72f, 252f, 4.5f};
        Set<String> json = new LinkedHashSet<>();
        for (String id : order) {
            int index = Integer.parseInt(id) - 2;
            CameraLensData lens = lens(id, focals[index], equivalents[index]);
            lens.setZoomFactor(equivalents[index] / 252f);
            json.add(new Gson().toJson(lens));
        }
        return json;
    }

    private static CameraLensData lens(String id, float focal, float equivalent) {
        CameraLensData lens = new CameraLensData(id);
        lens.setFacing(CameraCharacteristics.LENS_FACING_BACK);
        lens.setCameraFocalLength(focal);
        lens.setCamera35mmFocalLength(equivalent);
        return lens;
    }

    private static void assertRearZooms(CameraManager2 roster) {
        Map<String, CameraLensData> lenses = roster.getCameraLensDataMap();
        assertEquals(1f, lenses.get("2").getZoomFactor(), 0f);
        assertEquals(0.55f, lenses.get("3").getZoomFactor(), 0.0001f);
        assertEquals(3f, lenses.get("4").getZoomFactor(), 0.0001f);
        assertEquals(10.5f, lenses.get("5").getZoomFactor(), 0.0001f);
    }

    private static void permutations(List<String> values, int index, List<List<String>> result) {
        if (index == values.size()) {
            result.add(List.copyOf(values));
            return;
        }
        for (int i = index; i < values.size(); i++) {
            Collections.swap(values, index, i);
            permutations(values, index + 1, result);
            Collections.swap(values, index, i);
        }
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
