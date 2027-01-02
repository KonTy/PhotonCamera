package com.particlesdevs.photoncamera.settings;

import android.content.SharedPreferences;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.processing.encoder.VideoLab;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.MockedStatic;
import org.w3c.dom.NodeList;

import java.lang.reflect.Field;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.xml.parsers.DocumentBuilderFactory;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

public class VideoLabPresetTest {
    private MockedStatic<PhotonCamera> app;
    private Object previous;
    private final Map<PreferenceKeys.Key, String> oldKeys = new HashMap<>();
    private final Map<String, String> stored = new LinkedHashMap<>();
    private final Map<String, String> pending = new LinkedHashMap<>();
    private SharedPreferences.Editor editor;
    private int commits;

    @Before public void setup() throws Exception {
        app = mockStatic(PhotonCamera.class);
        app.when(() -> PhotonCamera.getStringStatic(anyInt())).thenAnswer(call -> "key-" + call.getArgument(0));
        Field singleton = PreferenceKeys.class.getDeclaredField("preferenceKeys");
        singleton.setAccessible(true);
        previous = singleton.get(null);
        Field keyValue = PreferenceKeys.Key.class.getDeclaredField("mValue");
        keyValue.setAccessible(true);
        for (PreferenceKeys.Key key : PreferenceKeys.Key.values()) {
            oldKeys.put(key, key.mValue);
            keyValue.set(key, key.name());
            stored.put(key.name(), "protected-original-" + key.name());
        }
        stored.remove(PreferenceKeys.Key.KEY_VIDEO_LAB.name());
        stored.remove(PreferenceKeys.Key.KEY_VIDEO_LAB_RECORD_ONLY_HDR.name());
        stored.remove(PreferenceKeys.Key.KEY_VIDEO_LAB_SLOW_MOTION.name());
        stored.remove(PreferenceKeys.Key.KEY_VIDEO_LAB_REGULAR_SLOW_MOTION.name());
        SettingsManager manager = mock(SettingsManager.class);
        SharedPreferences prefs = mock(SharedPreferences.class);
        android.content.Context context = mock(android.content.Context.class);
        when(manager.getContext()).thenReturn(context);
        when(context.getSharedPreferences(anyString(), anyInt())).thenReturn(prefs);
        editor = mock(SharedPreferences.Editor.class, RETURNS_SELF);
        when(manager.getDefaultPreferences()).thenReturn(prefs);
        when(prefs.edit()).thenReturn(editor);
        when(editor.putString(anyString(), anyString())).thenAnswer(call -> {
            pending.put(call.getArgument(0), call.getArgument(1));
            return editor;
        });
        doAnswer(call -> {
            stored.putAll(pending);
            pending.clear();
            commits++;
            return null;
        }).when(editor).apply();
        when(manager.getString(anyString(), any(PreferenceKeys.Key.class), anyString()))
                .thenAnswer(call -> stored.getOrDefault(
                        ((PreferenceKeys.Key) call.getArgument(1)).mValue, call.getArgument(2)));
        when(manager.getBoolean(anyString(), any(PreferenceKeys.Key.class), anyBoolean()))
                .thenAnswer(call -> stored.containsKey(((PreferenceKeys.Key) call.getArgument(1)).mValue)
                        ? "1".equals(stored.get(((PreferenceKeys.Key) call.getArgument(1)).mValue))
                        : call.getArgument(2));
        when(manager.getBoolean(anyString(), any(PreferenceKeys.Key.class)))
                .thenAnswer(call -> "1".equals(stored.get(((PreferenceKeys.Key) call.getArgument(1)).mValue)));
        PreferenceKeys.initialise(manager);
    }

    @After public void restore() throws Exception {
        Field singleton = PreferenceKeys.class.getDeclaredField("preferenceKeys");
        singleton.setAccessible(true);
        singleton.set(null, previous);
        Field keyValue = PreferenceKeys.Key.class.getDeclaredField("mValue");
        keyValue.setAccessible(true);
        for (Map.Entry<PreferenceKeys.Key, String> entry : oldKeys.entrySet()) {
            keyValue.set(entry.getKey(), entry.getValue());
        }
        app.close();
    }

    @Test public void presetIsOneValidatedEditAndPreservesAllUnrelatedPreferences() {
        stored.put("KEY_VIDEO_APV", "1");
        Map<String, String> before = new HashMap<>(stored);
        String value = "7680x4320|500|600|sdr8|false";
        PreferenceKeys.applyVideoLabPreset(value);
        assertEquals(value, PreferenceKeys.getVideoLabPresetValue());
        assertEquals(1, commits);
        assertEquals("0", stored.get("KEY_VIDEO_APV"));
        for (Map.Entry<String, String> entry : before.entrySet()) {
            if (!entry.getKey().equals("KEY_VIDEO_HEVC")
                    && !entry.getKey().equals("KEY_VIDEO_APV")
                    && !entry.getKey().equals("KEY_VIDEO_RESOLUTION")
                    && !entry.getKey().equals("KEY_VIDEO_LAB_FPS")
                    && !entry.getKey().equals("KEY_VIDEO_BITRATE")
                    && !entry.getKey().equals("KEY_VIDEO_LAB_COLOR")
                    && !entry.getKey().equals("KEY_VIDEO_SDR_SESSION_TYPE")
                    && !entry.getKey().equals("KEY_VIDEO_HDR_SESSION_TYPE")) {
                assertEquals(entry.getKey(), entry.getValue(), stored.get(entry.getKey()));
            }
        }
        assertEquals("0", stored.get("KEY_VIDEO_SDR_SESSION_TYPE"));
        assertEquals("0", stored.get("KEY_VIDEO_HDR_SESSION_TYPE"));
    }

    @Test public void invalidPresetCannotPartiallyEnableOrChangeSettings() {
        Map<String, String> before = new HashMap<>(stored);
        for (String value : new String[]{"custom", "7680x4320|1001|50|sdr8|false",
                "7680x4320|30|50|sdr8|true", "7680x4320|30|50|hdr10|maybe"}) {
            assertThrows(IllegalArgumentException.class, () -> PreferenceKeys.applyVideoLabPreset(value));
            assertEquals(before, stored);
        }
        assertEquals(0, commits);
        verifyNoInteractions(editor);
    }

    @Test public void manualEditsChangeCurrentCombinationAndLabOffRemainsNormal() {
        String value = "7680x4320|30|50|hlg10|true";
        PreferenceKeys.applyVideoLabPreset(value);
        assertEquals(value, PreferenceKeys.getVideoLabPresetValue());
        stored.put("KEY_VIDEO_LAB_FPS", "120");
        assertEquals("7680x4320|120|50|hlg10|true", PreferenceKeys.getVideoLabPresetValue());
        stored.put("KEY_VIDEO_BITRATE", "800");
        assertEquals("7680x4320|120|800|hlg10|true", PreferenceKeys.getVideoLabPresetValue());
        stored.put("KEY_VIDEO_LAB", "0");
        assertEquals("custom", PreferenceKeys.getVideoLabPresetValue());
        assertFalse(PreferenceKeys.isVideoLab());
    }

    @Test public void bothExperimentalSwitchesDefaultOff() {
        assertFalse(PreferenceKeys.isVideoLab());
        assertFalse(PreferenceKeys.isVideoLabRecordOnlyHdr());
        assertFalse(PreferenceKeys.isVideoLabSlowMotion());
        assertFalse(PreferenceKeys.isVideoLabRegularSlowMotion());
    }

    @Test public void regularSlowPresetSelectsOneRouteAndChsPresetClearsItAtomically() {
        String audio = stored.get("KEY_AUDIO_BITRATE");
        String fpsMode = stored.get("KEY_FPS_PREVIEW");
        String value = "1280x720|240|15|sdr8|true|slow_regular";
        PreferenceKeys.applyVideoLabPreset(value);
        assertEquals(value, PreferenceKeys.getVideoLabPresetValue());
        assertTrue(PreferenceKeys.isVideoLabRegularSlowMotion());
        assertTrue(PreferenceKeys.isVideoLabRecordOnlyHdr());
        assertFalse(PreferenceKeys.isVideoHevc());
        assertEquals(audio, stored.get("KEY_AUDIO_BITRATE"));
        assertEquals(fpsMode, stored.get("KEY_FPS_PREVIEW"));
        PreferenceKeys.applyVideoLabPreset("1280x720|240|15|sdr8|false|slow");
        assertFalse(PreferenceKeys.isVideoLabRegularSlowMotion());
        assertTrue(PreferenceKeys.isVideoLabSlowMotion());
        assertEquals(2, commits);
        Map<String, String> before = new HashMap<>(stored);
        assertThrows(IllegalArgumentException.class, () -> PreferenceKeys.applyVideoLabPreset(
                "1280x720|240|15|sdr8|false|slow_regular"));
        assertEquals(before, stored);
        assertEquals(2, commits);
    }

    @Test public void explicitSlowMotionPresetSelectsAvcAndOrdinaryPresetRemovesRetiming() {
        String audio = stored.get("KEY_AUDIO_BITRATE");
        String fpsMode = stored.get("KEY_FPS_PREVIEW");
        String value = "1280x720|240|15|sdr8|false|slow";
        PreferenceKeys.applyVideoLabPreset(value);
        assertEquals(value, PreferenceKeys.getVideoLabPresetValue());
        assertFalse(PreferenceKeys.isVideoHevc());
        assertTrue(PreferenceKeys.isVideoLabSlowMotion());
        assertEquals(audio, stored.get("KEY_AUDIO_BITRATE"));
        assertEquals(fpsMode, stored.get("KEY_FPS_PREVIEW"));
        PreferenceKeys.applyVideoLabPreset("3840x2160|30|50|sdr8|false");
        assertTrue(PreferenceKeys.isVideoHevc());
        assertFalse(PreferenceKeys.isVideoLabSlowMotion());
    }

    @Test public void allResourcePresetsAreLegalAndRoundTripExactly() throws Exception {
        NodeList arrays = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(Paths.get("src/main/res/values/arrays.xml").toFile()).getElementsByTagName("string-array");
        int entries = 0, values = 0;
        for (int i = 0; i < arrays.getLength(); i++) {
            org.w3c.dom.Element array = (org.w3c.dom.Element) arrays.item(i);
            if ("video_lab_preset_entries".equals(array.getAttribute("name"))) {
                entries = array.getElementsByTagName("item").getLength();
            }
            if (!"video_lab_preset_values".equals(array.getAttribute("name"))) continue;
            NodeList items = array.getElementsByTagName("item");
            values = items.getLength();
            for (int j = 0; j < items.getLength(); j++) {
                String value = items.item(j).getTextContent();
                if ("custom".equals(value)) continue;
                assertEquals(value, VideoLab.requirePreset(value).value());
                PreferenceKeys.applyVideoLabPreset(value);
                assertEquals(value, PreferenceKeys.getVideoLabPresetValue());
            }

        }
        assertEquals(entries, values);
        assertTrue(values > 8);
    }

    @Test public void encoderOnlySlowMotionPresetPreservesAudioAndNormalFpsIndices() {
        String audio = stored.get("KEY_AUDIO_BITRATE");
        String fpsMode = stored.get("KEY_FPS_PREVIEW");
        String value = "1280x720|240|15|sdr8|true|slow";
        PreferenceKeys.applyVideoLabPreset(value);
        assertEquals(value, PreferenceKeys.getVideoLabPresetValue());
        assertTrue(PreferenceKeys.isVideoLabRecordOnlyHdr());
        assertTrue(PreferenceKeys.isVideoLabSlowMotion());
        assertFalse(PreferenceKeys.isVideoHevc());
        assertEquals(audio, stored.get("KEY_AUDIO_BITRATE"));
        assertEquals(fpsMode, stored.get("KEY_FPS_PREVIEW"));
        PreferenceKeys.applyVideoLabPreset("3840x2160|30|50|sdr8|false");
        assertFalse(PreferenceKeys.isVideoLabRecordOnlyHdr());
        assertFalse(PreferenceKeys.isVideoLabSlowMotion());
    }

    @Test public void autoBitrateFollowsTheExactRateAndColorNotTheMenu() {
        PreferenceKeys.applyVideoLabPreset("3840x2160|60|50|hlg10|false");
        stored.put("KEY_VIDEO_BITRATE", "0");
        stored.put("KEY_VIDEO_HDR", "0");
        assertEquals(com.particlesdevs.photoncamera.processing.encoder.VideoCodecOptions
                .autoBitrateMbps(3840, 2160, 60, true, true), PreferenceKeys.getVideoBitrateMbps());
    }
}
