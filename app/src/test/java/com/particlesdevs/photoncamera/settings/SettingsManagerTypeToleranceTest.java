package com.particlesdevs.photoncamera.settings;

import static org.junit.Assert.assertEquals;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.test.core.app.ApplicationProvider;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;

@RunWith(RobolectricTestRunner.class)
public class SettingsManagerTypeToleranceTest {
    @Test
    public void booleanStoredUnderStringKeyIsMigratedNotCrashed() {
        SharedPreferences prefs = ApplicationProvider.getApplicationContext()
                .getSharedPreferences("t", Context.MODE_PRIVATE);
        prefs.edit().putBoolean("k", true).apply();
        assertEquals("1", SettingsManager.readString(prefs, "k", "0"));
        assertEquals("1", prefs.getString("k", "0"));
        assertEquals("0", SettingsManager.readString(prefs, "missing", "0"));
    }
}
