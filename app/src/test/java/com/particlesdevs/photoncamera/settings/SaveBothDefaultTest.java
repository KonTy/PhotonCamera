package com.particlesdevs.photoncamera.settings;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.*;

import org.junit.Test;

public class SaveBothDefaultTest {
    @Test public void stillRecordsMoveToRawAndJpeg() {
        assertEquals("{\"PHOTO_RESOLUTION\":\"native\",\"SAVE_RAW\":\"1\"}",
                SaveBothDefault.upgrade("{\"PHOTO_RESOLUTION\":\"native\",\"SAVE_RAW\":\"2\"}"));
        assertEquals("{\"SAVE_RAW\":\"1\"}", SaveBothDefault.upgrade("{\"SAVE_RAW\":\"0\"}"));
    }

    @Test public void largeSizesKeepTheirOnlyFormat() {
        String raw = "{\"PHOTO_RESOLUTION\":\"maxraw:16320x12256\",\"SAVE_RAW\":\"2\"}";
        assertEquals(raw, SaveBothDefault.upgrade(raw));
    }

    @Test public void theLiveChoiceStaysForARawOnlySize() {
        assertEquals(0, liveWrites("maxraw:16320x12256"));
        assertEquals(1, liveWrites("native"));
    }

    private static int liveWrites(String resolution) {
        android.content.SharedPreferences settings = mock(android.content.SharedPreferences.class);
        android.content.SharedPreferences remembered = mock(android.content.SharedPreferences.class);
        android.content.SharedPreferences.Editor editor =
                mock(android.content.SharedPreferences.Editor.class, RETURNS_SELF);
        when(settings.edit()).thenReturn(editor);
        when(remembered.edit()).thenReturn(editor);
        when(settings.contains("pref_save_raw_key")).thenReturn(true);
        when(settings.getString("pref_photo_resolution_key", "")).thenReturn(resolution);
        SaveBothDefault.migrate(settings, remembered);
        return (int) mockingDetails(editor).getInvocations().stream()
                .filter(call -> call.getMethod().getName().equals("putString")).count();
    }
}
