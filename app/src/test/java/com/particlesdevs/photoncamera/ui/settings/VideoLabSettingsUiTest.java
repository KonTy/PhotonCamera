package com.particlesdevs.photoncamera.ui.settings;

import android.content.Context;
import androidx.preference.EditTextPreference;
import androidx.preference.ListPreference;
import androidx.preference.Preference;
import androidx.preference.SwitchPreferenceCompat;

import com.particlesdevs.photoncamera.R;
import com.particlesdevs.photoncamera.app.PhotonCamera;
import com.particlesdevs.photoncamera.processing.encoder.VideoCodecSupport;
import com.particlesdevs.photoncamera.settings.PreferenceKeys;
import com.particlesdevs.photoncamera.settings.SettingsManager;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

public class VideoLabSettingsUiTest {
    private MockedStatic<PhotonCamera> app;
    private MockedStatic<PreferenceKeys> prefs;
    private MockedStatic<VideoCodecSupport> support;
    private SettingsActivity.SettingsFragment fragment;
    private SettingsManager manager;
    private final Map<String, Preference> fields = new HashMap<>();
    private final AtomicReference<String> fps = new AtomicReference<>("30");
    private final AtomicReference<String> bitrate = new AtomicReference<>("50");
    private EditTextPreference fpsEdit, bitrateEdit, hdrSession, sdrSession;
    private ListPreference fpsCommon, bitrateCommon, presets;
    private Preference normalBitrate;

    private String key(int id) { return "resource-" + id; }

    @Before public void setup() throws Exception {
        app = mockStatic(PhotonCamera.class);
        prefs = mockStatic(PreferenceKeys.class);
        support = mockStatic(VideoCodecSupport.class);
        support.when(VideoCodecSupport::hasHevcEncoder).thenReturn(true);
        support.when(VideoCodecSupport::isHdrVideoSupported).thenReturn(true);
        prefs.when(PreferenceKeys::isVideoLab).thenReturn(true);
        prefs.when(PreferenceKeys::isVideoHevc).thenReturn(true);
        prefs.when(PreferenceKeys::getVideoResolution).thenReturn("7680x4320");
        prefs.when(PreferenceKeys::getVideoLabFps).thenAnswer(call -> fps.get());
        prefs.when(PreferenceKeys::getVideoLabBitrate).thenAnswer(call -> bitrate.get());
        prefs.when(PreferenceKeys::getVideoLabColor).thenReturn("sdr8");
        prefs.when(PreferenceKeys::getVideoSdrSessionType).thenReturn("0");
        prefs.when(PreferenceKeys::getVideoHdrSessionType).thenReturn("0");
        prefs.when(PreferenceKeys::getVideoLabPresetValue)
                .thenAnswer(call -> "7680x4320|" + fps.get() + "|" + bitrate.get() + "|sdr8|false");
        Context context = mock(Context.class);
        when(context.getString(anyInt())).thenAnswer(call -> key(call.getArgument(0)));
        manager = mock(SettingsManager.class);
        fragment = mock(SettingsActivity.SettingsFragment.class, CALLS_REAL_METHODS);
        Field contextField = SettingsActivity.SettingsFragment.class.getDeclaredField("mContext");
        contextField.setAccessible(true);
        contextField.set(fragment, context);
        Field managerField = SettingsActivity.SettingsFragment.class.getDeclaredField("mSettingsManager");
        managerField.setAccessible(true);
        managerField.set(fragment, manager);
        doAnswer(call -> fields.get(call.getArgument(0))).when(fragment).findPreference(anyString());
        fpsEdit = mock(EditTextPreference.class);
        bitrateEdit = mock(EditTextPreference.class);
        fields.put(key(R.string.pref_video_lab_fps_key), fpsEdit);
        fields.put(key(R.string.pref_video_lab_bitrate_key), bitrateEdit);
        hdrSession = mock(EditTextPreference.class);
        sdrSession = mock(EditTextPreference.class);
        fields.put(key(R.string.pref_video_hdr_session_type_key), hdrSession);
        fields.put(key(R.string.pref_video_sdr_session_type_key), sdrSession);
        fields.put(key(R.string.pref_video_lab_key), mock(SwitchPreferenceCompat.class));
        fields.put(key(R.string.pref_video_hevc_key), mock(SwitchPreferenceCompat.class));
        fields.put(key(R.string.pref_video_lab_record_only_hdr_key), mock(SwitchPreferenceCompat.class));
        normalBitrate = mock(Preference.class);
        fields.put(key(R.string.pref_video_bitrate_key), normalBitrate);
        fpsCommon = list("pref_video_lab_fps_common", "24", "30", "50", "60", "90", "100", "120", "240", "500");
        bitrateCommon = list("pref_video_lab_bitrate_common", "50", "100", "130", "160", "200", "250",
                "300", "400", "500", "600", "800");
        presets = list("pref_video_lab_preset", "7680x4320|30|50|sdr8|false",
                "7680x4320|500|50|sdr8|false");
    }

    @After public void close() {
        support.close();
        prefs.close();
        app.close();
    }

    private ListPreference list(String key, String... values) {
        ListPreference field = mock(ListPreference.class);
        when(field.findIndexOfValue(anyString())).thenAnswer(call ->
                Arrays.asList(values).indexOf(call.getArgument(0)));
        when(field.getEntry()).thenReturn("trial");
        fields.put(key, field);
        return field;
    }

    private void refresh() throws Exception {
        Method method = SettingsActivity.SettingsFragment.class.getDeclaredMethod("applyVideoUi");
        method.setAccessible(true);
        method.invoke(fragment);
    }

    private Preference.OnPreferenceChangeListener listener(Preference field) {
        ArgumentCaptor<Preference.OnPreferenceChangeListener> captor =
                ArgumentCaptor.forClass(Preference.OnPreferenceChangeListener.class);
        verify(field, atLeastOnce()).setOnPreferenceChangeListener(captor.capture());
        return captor.getValue();
    }

    @Test public void customFpsValidationAndManualChangesRefreshActualFields() throws Exception {
        refresh();
        Preference.OnPreferenceChangeListener change = listener(fpsEdit);
        assertTrue(change.onPreferenceChange(fpsEdit, "500"));
        assertTrue(change.onPreferenceChange(fpsEdit, "1000"));
        assertFalse(change.onPreferenceChange(fpsEdit, "1001"));
        assertFalse(change.onPreferenceChange(fpsEdit, "500.5"));
        fps.set("500");
        refresh();
        verify(fpsEdit).setText("500");
        verify(fpsCommon).setValue("500");
        verify(presets).setValue("7680x4320|500|50|sdr8|false");
        bitrate.set("250");
        refresh();
        verify(bitrateEdit).setText("250");
        verify(bitrateCommon).setValue("250");
        verify(presets).setValue("custom");
        prefs.verify(() -> PreferenceKeys.setFpsMode(anyInt()), never());
    }

    @Test public void quickRequestsOnlyWriteTheirOwnLabField() throws Exception {
        refresh();
        assertTrue(listener(fpsCommon).onPreferenceChange(fpsCommon, "500"));
        assertTrue(listener(bitrateCommon).onPreferenceChange(bitrateCommon, "800"));
        assertFalse(listener(fpsCommon).onPreferenceChange(fpsCommon, "custom"));
        assertFalse(listener(fpsCommon).onPreferenceChange(fpsCommon, "auto"));
        verify(manager).set(SettingsManager.SCOPE_GLOBAL, PreferenceKeys.Key.KEY_VIDEO_LAB_FPS, "500");
        verify(manager).set(SettingsManager.SCOPE_GLOBAL, PreferenceKeys.Key.KEY_VIDEO_LAB_BITRATE, "800");
        verifyNoMoreInteractions(manager);
        prefs.verify(() -> PreferenceKeys.setFpsMode(anyInt()), never());
    }

    @Test public void explicitPresetSelectionDoesNotReapplyAfterManualEdit() throws Exception {
        refresh();
        String value = "7680x4320|500|50|sdr8|false";
        assertTrue(listener(presets).onPreferenceChange(presets, value));
        prefs.verify(() -> PreferenceKeys.applyVideoLabPreset(value));
        fps.set("90");
        refresh();
        verify(presets, atLeastOnce()).setValue("custom");
        prefs.verify(() -> PreferenceKeys.applyVideoLabPreset(anyString()), times(1));
        assertFalse(listener(presets).onPreferenceChange(presets, "custom"));
        prefs.verify(() -> PreferenceKeys.setFpsMode(anyInt()), never());
    }

    @Test public void labOffHidesLabFieldsAndRestoresNormalBitrateUi() throws Exception {
        prefs.when(PreferenceKeys::isVideoLab).thenReturn(false);
        prefs.when(PreferenceKeys::getVideoLabPresetValue).thenReturn("custom");
        refresh();
        verify(fpsEdit).setVisible(false);
        verify(bitrateEdit).setVisible(false);
        verify(fpsCommon).setVisible(false);
        verify(bitrateCommon).setVisible(false);
        verify(normalBitrate).setVisible(true);
        prefs.verify(() -> PreferenceKeys.setFpsMode(anyInt()), never());
        prefs.verify(() -> PreferenceKeys.applyVideoLabPreset(anyString()), never());
    }

    @Test public void sessionEditorsRefreshActualEditTextFieldsWithoutChangingSavedRequests() throws Exception {
        prefs.when(PreferenceKeys::getVideoHdrSessionType).thenReturn("-1");
        prefs.when(PreferenceKeys::getVideoSdrSessionType).thenReturn("");
        refresh();
        verify(hdrSession).setText("-1");
        verify(sdrSession).setText("");
        verify(hdrSession).setVisible(false);
        verifyNoInteractions(manager);
    }

    @Test public void hdrSessionEditorVisibilityTracksLabAndOrdinaryHdrWithoutCastFailure() throws Exception {
        prefs.when(PreferenceKeys::getVideoLabColor).thenReturn("hlg10");
        refresh();
        verify(hdrSession).setVisible(true);
        verify(sdrSession).setText("0");
        clearInvocations(hdrSession, sdrSession);
        prefs.when(PreferenceKeys::isVideoLab).thenReturn(false);
        prefs.when(PreferenceKeys::isVideoHdr).thenReturn(true);
        refresh();
        verify(hdrSession).setVisible(true);
        verify(hdrSession).setText("0");
        verify(sdrSession).setText("0");
        verifyNoInteractions(manager);
    }
}
