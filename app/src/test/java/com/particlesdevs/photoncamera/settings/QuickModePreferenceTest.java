package com.particlesdevs.photoncamera.settings;

import com.particlesdevs.photoncamera.api.CameraMode;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import java.lang.reflect.Field;
import java.nio.file.Paths;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;
import static org.junit.Assert.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

public class QuickModePreferenceTest {
    private MockedStatic<PhotonCamera> app;
    private Object previous;
    private SettingsManager manager;
    private final AtomicReference<String> stored = new AtomicReference<>();

    @Before public void setup() throws Exception {
        app = mockStatic(PhotonCamera.class);
        app.when(() -> PhotonCamera.getStringStatic(anyInt())).thenAnswer(call -> "resource-" + call.getArgument(0));
        Field singleton = PreferenceKeys.class.getDeclaredField("preferenceKeys");
        singleton.setAccessible(true);
        previous = singleton.get(null);
        manager = mock(SettingsManager.class);
        var context = mock(android.content.Context.class);
        when(context.getSharedPreferences(anyString(), anyInt()))
                .thenReturn(mock(android.content.SharedPreferences.class));
        when(manager.getContext()).thenReturn(context);
        when(manager.getString(PreferenceKeys.SCOPE_GLOBAL, PreferenceKeys.Key.KEY_QUICK_MODES, null))
                .thenAnswer(call -> stored.get());
        doAnswer(call -> { stored.set(call.getArgument(2)); return null; })
                .when(manager).set(eq(PreferenceKeys.SCOPE_GLOBAL),
                        eq(PreferenceKeys.Key.KEY_QUICK_MODES), anyString());
        PreferenceKeys.initialise(manager);
    }

    @After public void restore() throws Exception {
        Field singleton = PreferenceKeys.class.getDeclaredField("preferenceKeys");
        singleton.setAccessible(true);
        singleton.set(null, previous);
        app.close();
    }

    @Test public void absentLayoutAndRoundTripUseOnlyTheGlobalQuickModePreference() {
        assertNull(PreferenceKeys.getQuickModes());
        PreferenceKeys.setQuickModes("v1:VIDEO,NIGHT,PHOTO");
        assertEquals("v1:VIDEO,NIGHT,PHOTO", PreferenceKeys.getQuickModes());
        verify(manager).set(PreferenceKeys.SCOPE_GLOBAL, PreferenceKeys.Key.KEY_QUICK_MODES,
                "v1:VIDEO,NIGHT,PHOTO");
        verify(manager, never()).set(eq(PreferenceKeys.SCOPE_GLOBAL),
                eq(PreferenceKeys.Key.CAMERA_MODE), anyInt());
    }

    @Test public void emptyImagingRosterDoesNotReplaceDefaultsOrSeedPerLensPreferences() {
        clearInvocations(manager);
        PreferenceKeys.addIds(new String[0]);
        verifyNoInteractions(manager);
    }

    @Test public void quickLayoutIsExcludedFromPerLensCopies() throws Exception {
        Field common = PreferenceKeys.class.getDeclaredField("COMMON_KEYS");
        common.setAccessible(true);
        Set<?> keys = (Set<?>) common.get(null);
        assertTrue(keys.contains(PreferenceKeys.Key.KEY_QUICK_MODES.mValue));
    }

    @Test public void freshInstallDefaultIsPhotoWithoutChangingStoredOrdinalDomain() throws Exception {
        var xml = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(
                Paths.get("src/main/res/values/default_prefs.xml").toFile());
        var strings = xml.getElementsByTagName("string");
        String value = null;
        for (int i = 0; i < strings.getLength(); i++) {
            var node = strings.item(i);
            if ("pref_camera_mode_default".equals(node.getAttributes().getNamedItem("name").getNodeValue())) {
                value = node.getTextContent();
            }
        }
        assertEquals(Integer.toString(CameraMode.PHOTO.ordinal()), value);
        assertEquals(7, CameraMode.values().length);
        assertEquals(6, CameraMode.PANORAMA.ordinal());
    }
}
