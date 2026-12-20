package com.particlesdevs.photoncamera.settings;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class SavedCameraModePreferencesTest {
    private MockedStatic<PhotonCamera> application;
    private SharedPreferences active, saved;
    private String resolution, route, policy;

    @Before public void setup() {
        application = mockStatic(PhotonCamera.class);
        application.when(() -> PhotonCamera.getStringStatic(anyInt())).thenAnswer(call ->
                RuntimeEnvironment.getApplication().getString(call.getArgument(0)));
        active = RuntimeEnvironment.getApplication().getSharedPreferences("recall-active", Context.MODE_PRIVATE);
        saved = RuntimeEnvironment.getApplication().getSharedPreferences("recall-backup", Context.MODE_PRIVATE);
        resolution = PreferenceKeys.Key.KEY_PHOTO_RESOLUTION.mValue;
        route = PreferenceKeys.Key.CAMERA_ID.mValue;
        policy = PreferenceKeys.Key.KEY_SAVE_PER_LENS_SETTINGS.mValue;
        active.edit().putString(resolution, "native").putString(route, "0")
                .putString(policy, "1").putString("unrelated", "keep").commit();
    }

    @After public void close() { application.close(); }

    @Test public void recallAcceptsCameraResolutionIdsAndAllSteadyModes() {
        for (String id : new String[]{"max:6560x4928", "maxraw:16320x12256", "native@16:9", "4096x3072@16:9"})
            SavedCameraModePreferences.validate(SavedCameraMode.Setting.PHOTO_RESOLUTION, id);
        for (String id : new String[]{"max:native", "broken", "max:0x4928", "1x2@garbage"})
            assertThrows(IllegalArgumentException.class, () ->
                    SavedCameraModePreferences.validate(SavedCameraMode.Setting.PHOTO_RESOLUTION, id));
        for (int i = 0; i <= PreferenceKeys.STABILIZATION_OPTICAL; i++)
            SavedCameraModePreferences.validate(SavedCameraMode.Setting.EIS, Integer.toString(i));
        assertThrows(IllegalArgumentException.class, () ->
                SavedCameraModePreferences.validate(SavedCameraMode.Setting.EIS, "6"));
    }

    private Map<String, String> recipe() {
        Map<String, String> values = new LinkedHashMap<>();
        values.put(resolution, "4096x3072");
        values.put(route, "3");
        values.put(PreferenceKeys.Key.KEY_VIDEO_BITRATE.mValue, "98");
        return values;
    }

    @Test public void freshOwnerRecoversInterruptedRecallWithoutChangingUnrelatedData() {
        SavedCameraModePreferences first = new SavedCameraModePreferences(active, saved);
        first.preserve(recipe());
        active.edit().putString(route, "3").commit();
        first.stage(recipe());
        assertEquals("0", active.getString(policy, null));
        assertEquals("4096x3072", active.getString(resolution, null));
        SavedCameraModePreferences recovered = new SavedCameraModePreferences(active, saved);
        assertTrue(recovered.recover());
        assertEquals("native", active.getString(resolution, null));
        assertEquals("0", active.getString(route, null));
        assertEquals("1", active.getString(policy, null));
        assertFalse(active.contains(PreferenceKeys.Key.KEY_VIDEO_BITRATE.mValue));
        assertEquals("keep", active.getString("unrelated", null));
        assertFalse(recovered.recover());
    }

    @Test public void acceptedRecipeRestoresPolicyButCanRollbackIfSessionCompletionFails() {
        SavedCameraModePreferences transaction = new SavedCameraModePreferences(active, saved);
        transaction.stage(recipe());
        transaction.restoreLensPolicy();
        transaction.accept();
        assertEquals("4096x3072", active.getString(resolution, null));
        assertEquals("1", active.getString(policy, null));
        transaction.rollback();
        assertEquals("native", active.getString(resolution, null));
        assertEquals("0", active.getString(route, null));
        assertFalse(new SavedCameraModePreferences(active, saved).recover());
    }

    @Test public void unsupportedStoredTypeIsRejectedBeforeBackupOrMutation() {
        active.edit().putInt(resolution, 123).commit();
        Map<String, ?> before = active.getAll();
        SavedCameraModePreferences transaction = new SavedCameraModePreferences(active, saved);
        assertThrows(IllegalArgumentException.class, () -> transaction.stage(recipe()));
        assertEquals(before, active.getAll());
        assertTrue(saved.getAll().isEmpty());
    }
}
