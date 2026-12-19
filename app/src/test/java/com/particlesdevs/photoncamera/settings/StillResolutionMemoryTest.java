package com.particlesdevs.photoncamera.settings;

import android.app.Application;
import android.content.Context;

import com.particlesdevs.photoncamera.api.CameraMode;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class StillResolutionMemoryTest {
    @Test public void choicesSurviveSwitchingLensesAndModesAndReopeningStorage() {
        var prefs = RuntimeEnvironment.getApplication().getSharedPreferences("still-resolution-test",
                Context.MODE_PRIVATE);
        var memory = new StillResolutionMemory(prefs);
        memory.migrateActiveChoice(CameraMode.PHOTO, "2", "max:16320x12256", false);
        memory.remember(CameraMode.PHOTO, "1", "max:8192x6144", false);
        memory.remember(CameraMode.NIGHT, "2", "native", true);
        memory.remember(CameraMode.VIDEO, "2", "7680x4320", false);

        var reopened = new StillResolutionMemory(prefs);
        reopened.migrateActiveChoice(CameraMode.PHOTO, "2", "native", false);
        assertEquals("max:16320x12256", reopened.get(CameraMode.PHOTO, "2", "native"));
        assertEquals("max:8192x6144", reopened.get(CameraMode.PHOTO, "1", "native"));
        assertEquals("native@16:9", reopened.get(CameraMode.NIGHT, "2", "native"));
        assertEquals("native", reopened.get(CameraMode.NIGHT, "1", "native"));
        assertEquals("1920x1080", reopened.get(CameraMode.VIDEO, "2", "1920x1080"));
    }
}
