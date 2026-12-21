package com.particlesdevs.photoncamera.settings;

import android.content.Context;
import android.content.SharedPreferences;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.particlesdevs.photoncamera.api.CameraMode;
import java.util.EnumMap;
import java.util.Map;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
public class SavedCameraModeStoreTest {
    private SharedPreferences preferences;
    private SavedCameraModeStore store;

    @Before public void setup() {
        preferences = RuntimeEnvironment.getApplication()
                .getSharedPreferences("saved-mode-test", Context.MODE_PRIVATE);
        preferences.edit().clear().commit();
        store = new SavedCameraModeStore(preferences);
    }

    @Test public void compatibleVideoLensKeepsExposureWithoutOverwritingTheRecipe() {
        SavedCameraMode original = store.save("Tripod", CameraMode.VIDEO, "2", 1,
                new SavedCameraMode.Manual(0, 8403361, 0, .25, 0),
                Map.of(SavedCameraMode.Setting.VIDEO_RESOLUTION, "7680x4320"));
        SavedCameraMode tele = original.videoOnLens("4", 3);
        assertEquals("4", tele.cameraId());
        assertEquals(3, tele.zoom(), 0);
        assertEquals(-1, tele.manual().focusDiopters(), 0);
        assertEquals(0, tele.manual().iso(), 0);
        assertEquals(8333333, SavedCameraModeManualRestore.videoExposure((long)tele.manual().exposureNs(), 60));
        assertEquals(10000000, SavedCameraModeManualRestore.videoExposure(10000000, 60));
        assertEquals(0, SavedCameraModeManualRestore.videoExposure(0, 60));
        assertEquals(original, store.find(original.id()));
    }

    @Test public void restartRetainsManualInfinityAndAutoChoicesWithoutChangingActiveSettings() {
        preferences.edit().putString("active-camera", "3").putBoolean("existing-setting", true).commit();
        Map<SavedCameraMode.Setting, String> settings = new EnumMap<>(SavedCameraMode.Setting.class);
        settings.put(SavedCameraMode.Setting.VIDEO_CODEC, "hevc");
        settings.put(SavedCameraMode.Setting.VIDEO_FPS, "30");
        settings.put(SavedCameraMode.Setting.INTERVAL_SECONDS, "5");
        SavedCameraMode mode = store.save("  Night sky  ", CameraMode.NIGHT, "2", 1.5,
                new SavedCameraMode.Manual(400, 1_000_000_000, 0, 0, 0), settings);
        settings.put(SavedCameraMode.Setting.VIDEO_FPS, "60");
        SavedCameraMode loaded = new SavedCameraModeStore(preferences).list().get(0);
        assertEquals(mode, loaded);
        assertEquals("Night sky", loaded.name());
        assertEquals("30", loaded.settings().get(SavedCameraMode.Setting.VIDEO_FPS));
        assertEquals(0, loaded.manual().focusDiopters(), 0);
        assertEquals(0, loaded.manual().whiteBalanceKelvin(), 0);
        assertEquals("3", preferences.getString("active-camera", null));
        assertTrue(preferences.getBoolean("existing-setting", false));
        assertThrows(UnsupportedOperationException.class,
                () -> loaded.settings().put(SavedCameraMode.Setting.VIDEO_FPS, "60"));
    }

    @Test public void concertPresetCannotReplaceBuiltInVideoMemory() {
        SavedCameraMode video = store.save("Video", CameraMode.VIDEO, "2", 1,
                new SavedCameraMode.Manual(0,0,0,-1,0), Map.of(SavedCameraMode.Setting.AF_AREA,"zone"));
        SavedCameraMode concert = store.save("Concert", CameraMode.VIDEO, "2", 1,
                new SavedCameraMode.Manual(0,8403361,0,.25,4000), Map.of(SavedCameraMode.Setting.AF_AREA,"wide"));
        store.remember("built-in:video", video);
        store.remember("saved:" + concert.id(), concert);
        assertEquals(video, new SavedCameraModeStore(preferences).remembered("built-in:video", "2"));
        assertEquals(concert, store.find(concert.id()));
    }

    @Test public void sameNamesHaveDistinctStableIdentitiesAndRemovalDoesNotEraseOtherModes() {
        SavedCameraMode first = save("Photo");
        SavedCameraMode second = save("Photo");
        assertNotEquals(first.id(), second.id());
        store.remove(first.id());
        assertEquals(java.util.List.of(second), new SavedCameraModeStore(preferences).list());
        assertThrows(IllegalArgumentException.class, () -> store.remove(first.id()));
    }

    @Test public void unpinningAfterRestartKeepsTheSnapshotAvailableForRepinning() {
        SavedCameraMode original = save("Tripod");
        store.pin(original.id(), true);
        SavedCameraModeStore restarted = new SavedCameraModeStore(preferences);
        assertTrue(restarted.find(original.id()).pinned());
        restarted.pin(original.id(), false);
        assertEquals(original, restarted.find(original.id()));
        assertEquals(1, restarted.list().size());
        restarted.pin(original.id(), true);
        assertTrue(store.find(original.id()).pinned());
        assertThrows(IllegalArgumentException.class, () -> restarted.pin("retired", true));
    }

    @Test public void renameAndMovePreserveStableIdentityAndPinnedDisplayOrderAcrossRestart() {
        SavedCameraMode first = save("First");
        SavedCameraMode second = save("Second");
        SavedCameraMode third = save("Third");
        store.pin(first.id(), true);
        store.pin(second.id(), true);
        store.pin(third.id(), true);

        SavedCameraMode renamed = store.rename(second.id(), "  Renamed  ");
        assertEquals(second.id(), renamed.id());
        assertEquals("Renamed", renamed.name());
        assertEquals(second.settings(), renamed.settings());
        store.move(second.id(), -1);
        SavedCameraModeStore restarted = new SavedCameraModeStore(preferences);
        assertEquals(java.util.List.of(second.id(), first.id(), third.id()),
                restarted.list().stream().map(SavedCameraMode::id).toList());
        assertEquals("Renamed", restarted.find(second.id()).name());
    }

    @Test public void explicitReorderRequiresEveryStableIdentityExactlyOnce() {
        SavedCameraMode first = save("First");
        SavedCameraMode second = save("Second");
        SavedCameraMode third = save("Third");
        store.reorder(java.util.List.of(third.id(), first.id(), second.id()));
        assertEquals(java.util.List.of(third.id(), first.id(), second.id()),
                store.list().stream().map(SavedCameraMode::id).toList());

        String original = preferences.getString("saved_camera_modes_v1", null);
        for (java.util.List<String> invalid : java.util.List.of(
                java.util.List.of(first.id(), second.id()),
                java.util.List.of(first.id(), first.id(), second.id()),
                java.util.List.of(first.id(), second.id(), "retired"))) {
            assertThrows(IllegalArgumentException.class, () -> store.reorder(invalid));
            assertEquals(original, preferences.getString("saved_camera_modes_v1", null));
        }
        assertThrows(IllegalArgumentException.class, () -> store.move(first.id(), 0));
        assertThrows(IllegalArgumentException.class, () -> store.move(third.id(), -1));
    }

    @Test public void concurrentActivityStoresCannotOverwriteEachOthersSnapshots() throws Exception {
        java.util.concurrent.ExecutorService workers = java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
            java.util.List<java.util.concurrent.Future<?>> writes = new java.util.ArrayList<>();
            for (int index = 0; index < 8; index++) {
                String name = "Mode " + index;
                writes.add(workers.submit(() -> {
                    start.await();
                    new SavedCameraModeStore(preferences).save(name, CameraMode.PHOTO, "2", 1,
                            new SavedCameraMode.Manual(0, 0, 0, -1, 0), Map.of());
                    return null;
                }));
            }
            start.countDown();
            for (java.util.concurrent.Future<?> write : writes)
                write.get(5, java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(8, store.list().size());
            assertEquals(8, store.list().stream().map(SavedCameraMode::name).distinct().count());
        } finally {
            workers.shutdownNow();
            assertTrue(workers.awaitTermination(5, java.util.concurrent.TimeUnit.SECONDS));
        }
    }

    @Test public void malformedOrIncompleteCollectionIsReportedAndNeverOverwritten() {
        save("Retain");
        String original = preferences.getString("saved_camera_modes_v1", null);
        JsonObject missingFocus = JsonParser.parseString(original).getAsJsonObject();
        missingFocus.getAsJsonArray("modes").get(0).getAsJsonObject()
                .getAsJsonObject("manual").remove("focus");
        for (String invalid : new String[]{"{", "{\"version\":2,\"modes\":[]}",
                missingFocus.toString(), original.replace("\"NIGHT\"", "\"UNKNOWN\"")}) {
            preferences.edit().putString("saved_camera_modes_v1", invalid).commit();
            assertThrows(IllegalArgumentException.class, store::list);
            assertThrows(IllegalArgumentException.class, () -> save("New"));
            assertEquals(invalid, preferences.getString("saved_camera_modes_v1", null));
        }
    }

    @Test public void invalidManualValuesAndNamesCannotBeSaved() {
        for (double invalid : new double[]{Double.NaN, Double.POSITIVE_INFINITY, -0.5}) {
            assertThrows(IllegalArgumentException.class,
                    () -> new SavedCameraMode.Manual(0, 0, 0, invalid, 0));
        }
        assertThrows(IllegalArgumentException.class, () -> save(" \n "));
        assertThrows(IllegalArgumentException.class, () -> save("\u2003\u00a0"));
        assertThrows(IllegalArgumentException.class, () -> save("\u0000Name"));
        assertTrue(store.list().isEmpty());
        assertEquals("Tripod", save("\u2003Tripod\u00a0").name());
    }

    @Test public void failedPersistenceCannotReturnACompletedSave() {
        SharedPreferences failing = mock(SharedPreferences.class);
        SharedPreferences.Editor editor = mock(SharedPreferences.Editor.class);
        when(failing.edit()).thenReturn(editor);
        when(editor.putString(anyString(), anyString())).thenReturn(editor);
        when(editor.commit()).thenReturn(false);
        SavedCameraModeStore rejected = new SavedCameraModeStore(failing);
        assertThrows(IllegalStateException.class, () -> rejected.save("Photo", CameraMode.PHOTO,
                "2", 1, new SavedCameraMode.Manual(0, 0, 0, -1, 0), Map.of()));
    }

    @Test public void failedRenameOrReorderDoesNotReportACompletedMutation() {
        SavedCameraMode mode = save("Original");
        String encoded = preferences.getString("saved_camera_modes_v1", null);
        SharedPreferences failing = mock(SharedPreferences.class);
        SharedPreferences.Editor editor = mock(SharedPreferences.Editor.class);
        when(failing.getString("saved_camera_modes_v1", null)).thenReturn(encoded);
        when(failing.edit()).thenReturn(editor);
        when(editor.putString(anyString(), anyString())).thenReturn(editor);
        when(editor.commit()).thenReturn(false);
        SavedCameraModeStore rejected = new SavedCameraModeStore(failing);

        assertThrows(IllegalStateException.class,
                () -> rejected.rename(mode.id(), "Changed"));
        assertThrows(IllegalStateException.class,
                () -> rejected.reorder(java.util.List.of(mode.id())));
        assertEquals("Original", store.find(mode.id()).name());
    }

    private SavedCameraMode save(String name) {
        return store.save(name, CameraMode.NIGHT, "2", 1,
                new SavedCameraMode.Manual(0, 0, 0, -1, 0), Map.of());
    }
}
