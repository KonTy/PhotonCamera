package com.particlesdevs.photoncamera.pro;

import android.app.Application;
import android.content.Context;

import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.settings.SettingsManager;
import com.particlesdevs.photoncamera.util.Log;
import com.particlesdevs.photoncamera.util.SimpleStorageHelper;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.MockedStatic;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;

import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35, application = Application.class)
public class SpecificLoadingContractTest {
    private MockedStatic<PhotonCamera> app;
    private MockedStatic<SimpleStorageHelper> storage;
    private MockedStatic<Log> logging;
    private Context context;
    private SettingsManager settings;
    private Specific specific;
    private String scope;

    @Before public void setup() throws Exception {
        app = mockStatic(PhotonCamera.class);
        app.when(() -> PhotonCamera.getStringStatic(anyInt())).thenAnswer(
                call -> RuntimeEnvironment.getApplication().getString(call.getArgument(0)));
        storage = mockStatic(SimpleStorageHelper.class);
        logging = mockStatic(Log.class);
        context = RuntimeEnvironment.getApplication();
        scope = PreferenceKeys.Key.DEVICES_PREFERENCE_FILE_NAME.mValue;
        settings = mock(SettingsManager.class);
        when(settings.getBoolean(scope, "specific_exists", true)).thenReturn(true);
        specific = spy(new Specific(settings));
        doThrow(new IOException("missing fixture asset")).when(specific).loadAssets(any(), anyString());
    }

    @After public void close() {
        logging.close();
        storage.close();
        app.close();
    }

    @Test public void absentLoadedMarkerDoesNotReadStoredDualValue() {
        when(settings.getBoolean(scope, "specific_is_dual_session", false)).thenReturn(true);

        specific.loadSpecific(context);

        assertFalse(specific.specificSetting.isDualSessionSupported);
        assertTrue(specific.isLoaded);
        verify(settings, never()).getBoolean(eq(scope), eq("specific_is_dual_session"), anyBoolean());
        verify(settings).set(scope, "specific_is_dual_session", false);
        verify(settings, never()).set(scope, "specific_loaded", true);
    }

    @Test public void successfulLocalSourceSetsThePersistentMarkerAndEffectiveDual() throws Exception {
        storage.when(() -> SimpleStorageHelper.fileExistsByPath(context,
                "DCIM/PhotonCamera/Tuning/DeviceSpecific.txt")).thenReturn(true);
        doReturn(new ArrayList<>(Collections.singletonList("isDualSessionSupported=true\n")))
                .when(specific).loadLocal(context);

        specific.loadSpecific(context);

        assertTrue(specific.specificSetting.isDualSessionSupported);
        verify(settings).set(scope, "specific_loaded", true);
        verify(settings).set(scope, "specific_is_dual_session", true);
        verify(specific, never()).loadAssets(any(), anyString());
    }

    @Test public void emptyLocalSourceDoesNotBorrowStoredDualOrTryAsset() throws Exception {
        storage.when(() -> SimpleStorageHelper.fileExistsByPath(context,
                "DCIM/PhotonCamera/Tuning/DeviceSpecific.txt")).thenReturn(true);
        doReturn(new ArrayList<String>()).when(specific).loadLocal(context);

        specific.loadSpecific(context);

        assertFalse(specific.specificSetting.isDualSessionSupported);
        verify(settings, never()).set(scope, "specific_loaded", true);
        verify(settings).set(scope, "specific_is_dual_session", false);
        verify(settings, never()).getBoolean(eq(scope), eq("specific_is_dual_session"), anyBoolean());
        verify(specific, never()).loadAssets(any(), anyString());
    }

    @Test public void persistentLoadedMarkerSelectsStoredDualWithoutSourceIo() {
        when(settings.getBoolean(scope, "specific_loaded", false)).thenReturn(true);
        when(settings.getBoolean(scope, "specific_is_dual_session", false)).thenReturn(true);

        specific.loadSpecific(context);

        assertTrue(specific.specificSetting.isDualSessionSupported);
        verify(settings).getBoolean(scope, "specific_is_dual_session", false);
        verify(settings).set(scope, "specific_is_dual_session", true);
        storage.verifyNoInteractions();
    }

    @Test public void disabledSpecificsKeepDefaultWithoutConsultingStoredDual() {
        when(settings.getBoolean(scope, "specific_exists", true)).thenReturn(false);
        when(settings.getBoolean(scope, "specific_loaded", false)).thenReturn(true);

        specific.loadSpecific(context);

        assertFalse(specific.specificSetting.isDualSessionSupported);
        assertTrue(specific.isLoaded);
        verify(settings, never()).getBoolean(eq(scope), eq("specific_is_dual_session"), anyBoolean());
        verify(settings, never()).set(eq(scope), anyString(), anyBoolean());
        storage.verifyNoInteractions();
    }
}
