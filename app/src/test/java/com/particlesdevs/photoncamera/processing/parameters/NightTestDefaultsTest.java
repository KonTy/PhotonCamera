package com.particlesdevs.photoncamera.processing.parameters;

import static org.junit.Assert.*;

import android.content.SharedPreferences;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;
import org.mockito.Mockito;

public class NightTestDefaultsTest {
    @Test
    public void runsOnceAndRespectsLaterChoices() {
        Map<String, Object> m = new HashMap<>();
        SharedPreferences p = Mockito.mock(SharedPreferences.class);
        SharedPreferences.Editor e = Mockito.mock(SharedPreferences.Editor.class);
        Mockito.when(p.edit()).thenReturn(e);
        Mockito.when(p.getBoolean(Mockito.anyString(), Mockito.anyBoolean()))
                .thenAnswer(i -> m.containsKey(i.getArgument(0)) ? m.get(i.getArgument(0)) : i.getArgument(1));
        Mockito.when(e.putBoolean(Mockito.anyString(), Mockito.anyBoolean())).thenAnswer(i -> {
            m.put(i.getArgument(0), i.getArgument(1));
            return e;
        });
        assertTrue(NightTestDefaults.migrate(p));
        assertEquals(Boolean.TRUE, m.get("pref_night_3mp"));
        m.put("pref_night_3mp", false);
        assertFalse(NightTestDefaults.migrate(p));
        assertEquals(Boolean.FALSE, m.get("pref_night_3mp"));
        assertEquals(Boolean.TRUE, m.get("night_test_defaults_v2"));
        assertEquals(Boolean.TRUE, m.get("night_test_defaults_v3"));
        assertEquals(Boolean.TRUE, m.get("pref_night_sigma_clip"));
    }
}
